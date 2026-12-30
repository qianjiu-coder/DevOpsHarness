package com.xfg.harness.service.impl;

import com.xfg.harness.common.PipelineStatus;
import com.xfg.harness.entity.PipelineRun;
import com.xfg.harness.entity.PipelineStep;
import com.xfg.harness.entity.Project;
import com.xfg.harness.manager.PipelineAsyncExecutor;
import com.xfg.harness.manager.SseLogBroadcaster;
import com.xfg.harness.mapper.PipelineRunMapper;
import com.xfg.harness.mapper.PipelineStepMapper;
import com.xfg.harness.service.AiDiagnosisService;
import com.xfg.harness.service.PipelineRunService;
import com.xfg.harness.service.ProjectService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 流水线运行编排业务实现类 (Day 5 已集成 AI 故障诊断与重新诊断能力)
 */
@Service
public class PipelineRunServiceImpl implements PipelineRunService {

    private static final Logger log = LoggerFactory.getLogger(PipelineRunServiceImpl.class);

    private final ProjectService projectService;
    private final PipelineRunMapper pipelineRunMapper;
    private final PipelineStepMapper pipelineStepMapper;
    private final PipelineAsyncExecutor pipelineAsyncExecutor;
    private final SseLogBroadcaster sseLogBroadcaster;
    private final AiDiagnosisService aiDiagnosisService;

    public PipelineRunServiceImpl(ProjectService projectService,
                                  PipelineRunMapper pipelineRunMapper,
                                  PipelineStepMapper pipelineStepMapper,
                                  PipelineAsyncExecutor pipelineAsyncExecutor,
                                  SseLogBroadcaster sseLogBroadcaster,
                                  AiDiagnosisService aiDiagnosisService) {
        this.projectService = projectService;
        this.pipelineRunMapper = pipelineRunMapper;
        this.pipelineStepMapper = pipelineStepMapper;
        this.pipelineAsyncExecutor = pipelineAsyncExecutor;
        this.sseLogBroadcaster = sseLogBroadcaster;
        this.aiDiagnosisService = aiDiagnosisService;
    }

    @Override
    public Long triggerRun(Long projectId) {
        Project project = projectService.getProjectById(projectId);

        PipelineRun run = new PipelineRun();
        run.setProjectId(projectId);
        run.setStatus(PipelineStatus.PENDING);
        run.setTriggerBy("MANUAL");
        pipelineRunMapper.insert(run);

        sseLogBroadcaster.initRun(run.getId());

        log.info("[接收构建触发请求] runId={}, projectId={}, 请求线程={}",
                run.getId(), projectId, Thread.currentThread().getName());

        pipelineAsyncExecutor.executePipelineAsync(run.getId(), project);
        return run.getId();
    }

    @Override
    public PipelineRun getRunById(Long runId) {
        PipelineRun run = pipelineRunMapper.selectById(runId);
        if (run == null) {
            throw new IllegalArgumentException("未找到 runId=" + runId + " 的流水线记录");
        }
        return run;
    }

    @Override
    public List<PipelineRun> listRunsByProject(Long projectId) {
        return pipelineRunMapper.selectByProjectId(projectId);
    }

    @Override
    public List<PipelineStep> listStepsByRun(Long runId) {
        getRunById(runId);
        return pipelineStepMapper.selectByRunId(runId);
    }

    @Override
    public SseEmitter subscribeRunLogs(Long runId) {
        PipelineRun run = getRunById(runId);

        if (sseLogBroadcaster.isRunActive(runId)) {
            return sseLogBroadcaster.subscribe(runId);
        }

        List<PipelineStep> steps = pipelineStepMapper.selectByRunId(runId);
        List<String> lines = new ArrayList<>();
        lines.add(String.format("=== [MiniHarness] 历史构建回放 #%d | 状态: %s | 总耗时: %dms ===",
                run.getId(), run.getStatus(), run.getDurationMs() != null ? run.getDurationMs() : 0L));

        for (PipelineStep step : steps) {
            lines.add(String.format(">>> [步骤 %d] %s | cmd: %s | 状态: %s (exitCode=%s)",
                    step.getStepOrder(), step.getStepName(), step.getCommand(),
                    step.getStatus(), step.getExitCode()));
            if (step.getLogContent() != null && !step.getLogContent().isBlank()) {
                Collections.addAll(lines, step.getLogContent().split("\r?\n"));
            }
        }
        if (run.getErrorSummary() != null && !run.getErrorSummary().isBlank() && steps.isEmpty()) {
            Collections.addAll(lines, run.getErrorSummary().split("\r?\n"));
        }
        if (run.getAiDiagnosis() != null && !run.getAiDiagnosis().isBlank()) {
            lines.add("");
            lines.add("--- [AI 智能排障报告] ---");
            for (String diagLine : run.getAiDiagnosis().split("\r?\n")) {
                lines.add("[AI诊断] " + diagLine);
            }
        }
        lines.add(String.format("=== [MiniHarness] 构建 #%d 回放完毕 ===", run.getId()));

        return sseLogBroadcaster.replayHistoryLines(lines, run.getStatus());
    }

    @Override
    public String reDiagnoseFailedRun(Long runId) {
        PipelineRun run = getRunById(runId);
        if (!PipelineStatus.FAILED.equals(run.getStatus())) {
            throw new IllegalArgumentException("仅失败状态 (FAILED) 的流水线支持触发 AI 故障诊断，当前状态: " + run.getStatus());
        }

        Project project = projectService.getProjectById(run.getProjectId());
        List<PipelineStep> steps = pipelineStepMapper.selectByRunId(runId);
        PipelineStep failedStep = null;
        for (PipelineStep step : steps) {
            if (PipelineStatus.FAILED.equals(step.getStatus())) {
                failedStep = step;
                break;
            }
        }

        String diagnosis = aiDiagnosisService.diagnoseFailure(
                project, failedStep, run.getErrorSummary(), new File(project.getWorkDir()));

        PipelineRun update = new PipelineRun();
        update.setId(runId);
        update.setAiDiagnosis(diagnosis);
        pipelineRunMapper.updateById(update);

        return diagnosis;
    }
}
