package com.xfg.harness.manager;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xfg.harness.common.PipelineStatus;
import com.xfg.harness.dto.StepConfigItem;
import com.xfg.harness.entity.PipelineRun;
import com.xfg.harness.entity.PipelineStep;
import com.xfg.harness.entity.Project;
import com.xfg.harness.mapper.PipelineRunMapper;
import com.xfg.harness.mapper.PipelineStepMapper;
import com.xfg.harness.service.AiDiagnosisService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.io.File;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 流水线后台异步执行器 (Day 5 已打通构建失败自动触发 AI 故障诊断落库与 SSE 实时推送)
 */
@Component
public class PipelineAsyncExecutor {

    private static final Logger log = LoggerFactory.getLogger(PipelineAsyncExecutor.class);

    private final PipelineRunMapper pipelineRunMapper;
    private final PipelineStepMapper pipelineStepMapper;
    private final CommandRunner commandRunner;
    private final SseLogBroadcaster sseLogBroadcaster;
    private final AiDiagnosisService aiDiagnosisService;
    private final ObjectMapper objectMapper;

    public PipelineAsyncExecutor(PipelineRunMapper pipelineRunMapper,
                                 PipelineStepMapper pipelineStepMapper,
                                 CommandRunner commandRunner,
                                 SseLogBroadcaster sseLogBroadcaster,
                                 AiDiagnosisService aiDiagnosisService,
                                 ObjectMapper objectMapper) {
        this.pipelineRunMapper = pipelineRunMapper;
        this.pipelineStepMapper = pipelineStepMapper;
        this.commandRunner = commandRunner;
        this.sseLogBroadcaster = sseLogBroadcaster;
        this.aiDiagnosisService = aiDiagnosisService;
        this.objectMapper = objectMapper;
    }

    /**
     * 在自定义线程池 "pipelineExecutor" 中异步解析、执行构建步骤、实时推流并在失败时调用 AI 排障
     */
    @Async("pipelineExecutor")
    public void executePipelineAsync(Long runId, Project project) {
        LocalDateTime runStartTime = LocalDateTime.now();
        String finalStatus = PipelineStatus.FAILED;

        sseLogBroadcaster.initRun(runId);
        sseLogBroadcaster.broadcast(runId,
                String.format("=== [MiniHarness] 流水线 #%d 启动 | 项目: %s | 目录: %s ===",
                        runId, project.getName(), project.getWorkDir()));

        log.info("[流水线启动] runId={}, project={}, workDir={}, 执行线程={}",
                runId, project.getName(), project.getWorkDir(), Thread.currentThread().getName());

        // 1. 将主记录状态推进为 RUNNING
        PipelineRun runningUpdate = new PipelineRun();
        runningUpdate.setId(runId);
        runningUpdate.setStatus(PipelineStatus.RUNNING);
        runningUpdate.setStartTime(runStartTime);
        pipelineRunMapper.updateById(runningUpdate);

        List<PipelineStep> persistedSteps = new ArrayList<>();
        File workDir = new File(project.getWorkDir());

        try {
            // 2. 校验本机工作目录是否有效
            if (!workDir.exists() || !workDir.isDirectory()) {
                throw new IllegalArgumentException("项目工作目录不存在或不是有效目录: " + project.getWorkDir());
            }

            // 3. 解析 steps_config JSON 数组并预先初始化全部 PENDING 步骤记录
            List<StepConfigItem> stepConfigs = parseStepsConfig(project.getStepsConfig());
            for (int i = 0; i < stepConfigs.size(); i++) {
                StepConfigItem item = stepConfigs.get(i);
                PipelineStep step = new PipelineStep();
                step.setRunId(runId);
                step.setStepOrder(i + 1);
                step.setStepName(item.getName());
                step.setCommand(item.getCmd());
                step.setStatus(PipelineStatus.PENDING);
                pipelineStepMapper.insert(step);
                persistedSteps.add(step);
            }

            // 4. 按顺序逐个步骤执行本机命令 (Fail-Fast)
            int totalSteps = persistedSteps.size();
            for (int i = 0; i < totalSteps; i++) {
                PipelineStep step = persistedSteps.get(i);
                boolean stepPassed = executeSingleStep(runId, workDir, step, totalSteps);

                if (!stepPassed) {
                    markRemainingStepsSkipped(persistedSteps, i + 1);

                    String tailLog = extractLastLines(step.getLogContent(), 60);
                    String summary = String.format("步骤 [%d. %s] 执行失败 (exitCode=%s):\n%s",
                            step.getStepOrder(), step.getStepName(), step.getExitCode(), tailLog);

                    // 先落盘失败状态与错误摘要
                    markRunFailed(runId, runStartTime, summary);

                    // Day 5 核心：自动调用 AI 诊断服务生成排障建议并写回数据库 + 实时推送到 SSE 流
                    runAndSaveAiDiagnosis(runId, project, step, summary, workDir);

                    sseLogBroadcaster.broadcast(runId,
                            String.format("=== [MiniHarness] 流水线 #%d 执行结束: FAILED ===", runId));
                    return;
                }
            }

            // 5. 所有步骤全部 exitCode == 0，主记录流转为 SUCCESS
            LocalDateTime runEndTime = LocalDateTime.now();
            long totalDurationMs = Math.max(0L, Duration.between(runStartTime, runEndTime).toMillis());

            PipelineRun successUpdate = new PipelineRun();
            successUpdate.setId(runId);
            successUpdate.setStatus(PipelineStatus.SUCCESS);
            successUpdate.setEndTime(runEndTime);
            successUpdate.setDurationMs(totalDurationMs);
            pipelineRunMapper.updateById(successUpdate);

            finalStatus = PipelineStatus.SUCCESS;
            sseLogBroadcaster.broadcast(runId,
                    String.format("=== [MiniHarness] 流水线 #%d 全部完成: SUCCESS (总耗时 %dms) ===",
                            runId, totalDurationMs));
            log.info("[流水线成功] runId={}, 共完成 {} 个步骤, 总耗时={}ms",
                    runId, totalSteps, totalDurationMs);

        } catch (Exception e) {
            log.error("[流水线异常中断] runId={}", runId, e);
            String errMsg = "流水线调度异常: " + e.getMessage();
            markRunFailed(runId, runStartTime, errMsg);
            sseLogBroadcaster.broadcast(runId, "[ERROR] " + errMsg);
            runAndSaveAiDiagnosis(runId, project, null, errMsg, workDir);
        } finally {
            sseLogBroadcaster.completeRun(runId, finalStatus);
        }
    }

    /**
     * 调用 AI 故障诊断并将结果更新至 t_pipeline_run.ai_diagnosis，同时广播到实时控制台
     */
    private void runAndSaveAiDiagnosis(Long runId,
                                       Project project,
                                       PipelineStep failedStep,
                                       String errorSummary,
                                       File workDir) {
        try {
            sseLogBroadcaster.broadcast(runId, "");
            sseLogBroadcaster.broadcast(runId, "--- [AI 智能排障助教] 正在分析报错堆栈与最近代码改动，请稍候... ---");

            String diagnosis = aiDiagnosisService.diagnoseFailure(project, failedStep, errorSummary, workDir);

            PipelineRun aiUpdate = new PipelineRun();
            aiUpdate.setId(runId);
            aiUpdate.setAiDiagnosis(diagnosis);
            pipelineRunMapper.updateById(aiUpdate);

            for (String line : diagnosis.split("\r?\n")) {
                sseLogBroadcaster.broadcast(runId, "[AI诊断] " + line);
            }
            sseLogBroadcaster.broadcast(runId, "------------------------------------------------------------------");
        } catch (Exception ex) {
            log.warn("[AI诊断异常] runId={}", runId, ex);
        }
    }

    private boolean executeSingleStep(Long runId, File workDir, PipelineStep step, int totalSteps) throws Exception {
        long stepStartMs = System.currentTimeMillis();
        log.info("[步骤开始] runId={}, step={}/{} {} -> cmd: {}",
                runId, step.getStepOrder(), totalSteps, step.getStepName(), step.getCommand());

        sseLogBroadcaster.broadcast(runId,
                String.format(">>> [步骤 %d/%d] %s | 执行命令: %s",
                        step.getStepOrder(), totalSteps, step.getStepName(), step.getCommand()));

        PipelineStep runningStep = new PipelineStep();
        runningStep.setId(step.getId());
        runningStep.setStatus(PipelineStatus.RUNNING);
        pipelineStepMapper.updateById(runningStep);

        CommandRunner.CommandResult result = commandRunner.execute(workDir, step.getCommand(), line -> {
            log.info("  [runId={} | {}] {}", runId, step.getStepName(), line);
            sseLogBroadcaster.broadcast(runId, line);
        });

        long stepDurationMs = Math.max(0L, System.currentTimeMillis() - stepStartMs);
        boolean passed = !result.isTimedOut() && result.getExitCode() == 0;
        String stepStatus = passed ? PipelineStatus.SUCCESS : PipelineStatus.FAILED;

        PipelineStep finishStep = new PipelineStep();
        finishStep.setId(step.getId());
        finishStep.setStatus(stepStatus);
        finishStep.setExitCode(result.getExitCode());
        finishStep.setLogContent(result.getOutput());
        finishStep.setDurationMs(stepDurationMs);
        pipelineStepMapper.updateById(finishStep);

        step.setExitCode(result.getExitCode());
        step.setLogContent(result.getOutput());
        step.setStatus(stepStatus);

        sseLogBroadcaster.broadcast(runId,
                String.format("<<< [步骤 %d/%d] %s 结束: %s (exitCode=%d, 耗时=%dms)",
                        step.getStepOrder(), totalSteps, step.getStepName(),
                        stepStatus, result.getExitCode(), stepDurationMs));
        return passed;
    }

    private List<StepConfigItem> parseStepsConfig(String stepsConfigJson) throws Exception {
        List<StepConfigItem> items = objectMapper.readValue(
                stepsConfigJson, new TypeReference<List<StepConfigItem>>() {});
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("项目 stepsConfig 至少需要配置 1 个构建步骤");
        }
        for (int i = 0; i < items.size(); i++) {
            StepConfigItem item = items.get(i);
            if (item.getCmd() == null || item.getCmd().isBlank()) {
                throw new IllegalArgumentException("第 " + (i + 1) + " 个步骤的命令 (cmd) 不能为空");
            }
            if (item.getName() == null || item.getName().isBlank()) {
                item.setName("Step-" + (i + 1));
            }
        }
        return items;
    }

    private void markRemainingStepsSkipped(List<PipelineStep> steps, int fromIndex) {
        for (int j = fromIndex; j < steps.size(); j++) {
            PipelineStep skipped = new PipelineStep();
            skipped.setId(steps.get(j).getId());
            skipped.setStatus(PipelineStatus.SKIPPED);
            pipelineStepMapper.updateById(skipped);
        }
    }

    private String extractLastLines(String text, int maxLines) {
        if (text == null || text.isBlank()) {
            return "(无控制台输出)";
        }
        String[] lines = text.split("\r?\n");
        int start = Math.max(0, lines.length - maxLines);
        StringBuilder sb = new StringBuilder();
        for (int i = start; i < lines.length; i++) {
            sb.append(lines[i]).append("\n");
        }
        return sb.toString().trim();
    }

    private void markRunFailed(Long runId, LocalDateTime startTime, String errorMsg) {
        LocalDateTime endTime = LocalDateTime.now();
        long durationMs = Math.max(0L, Duration.between(startTime, endTime).toMillis());

        PipelineRun failedUpdate = new PipelineRun();
        failedUpdate.setId(runId);
        failedUpdate.setStatus(PipelineStatus.FAILED);
        failedUpdate.setEndTime(endTime);
        failedUpdate.setDurationMs(durationMs);
        failedUpdate.setErrorSummary(errorMsg);
        pipelineRunMapper.updateById(failedUpdate);

        log.warn("[流水线失败] runId={}, 耗时={}ms, 摘要={}", runId, durationMs, errorMsg);
    }
}
