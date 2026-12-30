package com.xfg.harness.manager;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xfg.harness.common.ApprovalStatus;
import com.xfg.harness.common.PipelineStatus;
import com.xfg.harness.common.SandboxMode;
import com.xfg.harness.dto.StepConfigItem;
import com.xfg.harness.entity.PipelineApproval;
import com.xfg.harness.entity.PipelineRun;
import com.xfg.harness.entity.PipelineStep;
import com.xfg.harness.entity.Project;
import com.xfg.harness.mapper.PipelineApprovalMapper;
import com.xfg.harness.mapper.PipelineRunMapper;
import com.xfg.harness.mapper.PipelineStepMapper;
import com.xfg.harness.policy.PolicyCheckItem;
import com.xfg.harness.policy.PolicyContext;
import com.xfg.harness.policy.PolicyDecision;
import com.xfg.harness.policy.ReleasePolicyChainEngine;
import com.xfg.harness.sandbox.SandboxExecutionRouter;
import com.xfg.harness.sandbox.StepExecutionContext;
import com.xfg.harness.sandbox.StepExecutionOutcome;
import com.xfg.harness.service.AiDiagnosisService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.io.File;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 流水线后台异步编排执行引擎 (Week 2 核心升级版)
 *
 * 完整串联三大高阶交付治理能力：
 * 1. 前置责任链发布策略门禁 (ReleasePolicyChainEngine)：短路拦截高危指令/非法挂载，自动识别生产发布风险并升级审批；
 * 2. 无阻塞人工审批挂起与断点唤醒 (WAITING_APPROVAL)：落库检查点后立即归还工作线程，零线程阻塞死等；批准后精准从挂起 stepOrder 续跑；
 * 3. Docker 容器沙箱隔离执行 (SandboxExecutionRouter)：支持 HOST / DOCKER_AUTO / DOCKER 三态隔离与超时孤儿容器强杀。
 */
@Component
public class PipelineAsyncExecutor {

    private static final Logger log = LoggerFactory.getLogger(PipelineAsyncExecutor.class);

    @Value("${harness.approval.expire-minutes:120}")
    private long approvalExpireMinutes;

    private final PipelineRunMapper pipelineRunMapper;
    private final PipelineStepMapper pipelineStepMapper;
    private final PipelineApprovalMapper pipelineApprovalMapper;
    private final ReleasePolicyChainEngine policyChainEngine;
    private final SandboxExecutionRouter sandboxExecutionRouter;
    private final SseLogBroadcaster sseLogBroadcaster;
    private final PipelineHistoryLogFormatter historyLogFormatter;
    private final AiDiagnosisService aiDiagnosisService;
    private final ObjectMapper objectMapper;

    public PipelineAsyncExecutor(PipelineRunMapper pipelineRunMapper,
                                 PipelineStepMapper pipelineStepMapper,
                                 PipelineApprovalMapper pipelineApprovalMapper,
                                 ReleasePolicyChainEngine policyChainEngine,
                                 SandboxExecutionRouter sandboxExecutionRouter,
                                 SseLogBroadcaster sseLogBroadcaster,
                                 PipelineHistoryLogFormatter historyLogFormatter,
                                 AiDiagnosisService aiDiagnosisService,
                                 ObjectMapper objectMapper) {
        this.pipelineRunMapper = pipelineRunMapper;
        this.pipelineStepMapper = pipelineStepMapper;
        this.pipelineApprovalMapper = pipelineApprovalMapper;
        this.policyChainEngine = policyChainEngine;
        this.sandboxExecutionRouter = sandboxExecutionRouter;
        this.sseLogBroadcaster = sseLogBroadcaster;
        this.historyLogFormatter = historyLogFormatter;
        this.aiDiagnosisService = aiDiagnosisService;
        this.objectMapper = objectMapper;
    }

    /**
     * 入口一：新触发流水线的异步启动（责任链门禁校验 -> 放行/拦截/挂起 -> 步骤执行）
     */
    @Async("pipelineExecutor")
    public void executePipelineAsync(Long runId, Project project) {
        LocalDateTime phaseStartTime = LocalDateTime.now();
        String terminalOrPauseState = PipelineStatus.FAILED;

        PipelineRun runSnapshot = pipelineRunMapper.selectById(runId);
        String envType = (runSnapshot != null && runSnapshot.getEnvType() != null)
                ? runSnapshot.getEnvType()
                : (project.getEnvType() != null ? project.getEnvType() : "DEV");
        String sandboxMode = (runSnapshot != null && runSnapshot.getSandboxMode() != null)
                ? runSnapshot.getSandboxMode()
                : SandboxMode.normalize(project.getSandboxMode());
        String triggerBy = runSnapshot != null ? runSnapshot.getTriggerBy() : "MANUAL";

        sseLogBroadcaster.initRun(runId);
        sseLogBroadcaster.broadcast(runId,
                String.format("=== [MiniHarness] 流水线 #%d 启动 | 项目: %s | 环境: %s | 沙箱策略: %s ===",
                        runId, project.getName(), envType, sandboxMode));

        log.info("[流水线启动] runId={}, project={}, env={}, sandbox={}, 线程={}",
                runId, project.getName(), envType, sandboxMode, Thread.currentThread().getName());

        PipelineRun runningUpdate = new PipelineRun();
        runningUpdate.setId(runId);
        runningUpdate.setStatus(PipelineStatus.RUNNING);
        runningUpdate.setStartTime(phaseStartTime);
        runningUpdate.setCurrentStepOrder(1);
        pipelineRunMapper.updateById(runningUpdate);

        File workDir = new File(project.getWorkDir());

        try {
            // 1. 解析 steps_config 并预先初始化全部 PENDING 步骤记录，便于前端实时展示完整拓扑
            List<StepConfigItem> stepConfigs = parseStepsConfig(project.getStepsConfig());
            List<PipelineStep> persistedSteps = initPendingSteps(runId, project, sandboxMode, stepConfigs);

            // 2. 执行 Stage 0 责任链发布策略门禁
            sseLogBroadcaster.broadcast(runId,
                    String.format("--- [Stage 0] 执行责任链发布策略门禁 (%d 道治理关卡) ---",
                            policyChainEngine.getOrderedHandlers().size()));

            PolicyContext policyCtx = new PolicyContext(
                    runId, project, envType, sandboxMode, triggerBy, phaseStartTime, stepConfigs);
            policyChainEngine.evaluate(policyCtx);

            String policyReportJson = objectMapper.writeValueAsString(policyCtx.getCheckItems());
            PipelineRun policyUpdate = new PipelineRun();
            policyUpdate.setId(runId);
            policyUpdate.setPolicyDecision(policyCtx.getFinalDecision().name());
            policyUpdate.setPolicyReport(policyReportJson);
            pipelineRunMapper.updateById(policyUpdate);

            for (PolicyCheckItem item : policyCtx.getCheckItems()) {
                sseLogBroadcaster.broadcast(runId,
                        String.format("  [门禁 %d] %s (%s) -> %s (%dms) | %s",
                                item.getOrder(), item.getPolicyName(), item.getPolicyCode(),
                                item.getDecision(), item.getCostMs(), item.getReason()));
            }

            // 分支 A：责任链一票否决硬阻断 (BLOCK)
            if (policyCtx.getFinalDecision() == PolicyDecision.BLOCK) {
                pipelineStepMapper.skipPendingStepsFromOrder(runId, 1);
                String blockMsg = "责任链发布策略门禁阻断: " + policyCtx.getBlockReason();
                markRunBlocked(runId, phaseStartTime, blockMsg);

                sseLogBroadcaster.broadcast(runId, "[ERROR] [门禁拦截] " + blockMsg);
                runAndSaveAiDiagnosis(runId, project, null, blockMsg, workDir);
                sseLogBroadcaster.broadcast(runId,
                        String.format("=== [MiniHarness] 流水线 #%d 已被安全门禁拦截: BLOCKED ===", runId));
                terminalOrPauseState = PipelineStatus.BLOCKED;
                return;
            }

            // 分支 B：责任链升级要求前置人工审批 (REQUIRE_APPROVAL) —— 无阻塞挂起，立即归还工作线程！
            if (policyCtx.getFinalDecision() == PolicyDecision.REQUIRE_APPROVAL) {
                suspendForApproval(
                        runId,
                        persistedSteps.get(0),
                        1,
                        ApprovalStatus.GATE_POLICY,
                        policyCtx.getMergedApprovalReason(),
                        phaseStartTime,
                        0L
                );
                terminalOrPauseState = PipelineStatus.WAITING_APPROVAL;
                return;
            }

            // 分支 C：门禁全绿放行，进入步骤顺序执行
            terminalOrPauseState = runStepsFromOrder(
                    runId, project, envType, sandboxMode, workDir,
                    persistedSteps, stepConfigs, 1, false, phaseStartTime, 0L);

        } catch (Exception e) {
            log.error("[流水线异常中断] runId={}", runId, e);
            String errMsg = "流水线调度异常: " + e.getMessage();
            markRunFailed(runId, phaseStartTime, 0L, errMsg);
            sseLogBroadcaster.broadcast(runId, "[ERROR] " + errMsg);
            runAndSaveAiDiagnosis(runId, project, null, errMsg, workDir);
            terminalOrPauseState = PipelineStatus.FAILED;
        } finally {
            finishSseLifecycle(runId, terminalOrPauseState);
        }
    }

    /**
     * 入口二：人工审批批准后，从持久化断点 stepOrder 唤醒并在后台线程池续跑剩余步骤
     */
    @Async("pipelineExecutor")
    public void resumePipelineAsync(Long runId, Project project, PipelineApproval approvedTicket) {
        LocalDateTime resumeStartTime = LocalDateTime.now();
        String terminalOrPauseState = PipelineStatus.FAILED;

        PipelineRun run = pipelineRunMapper.selectById(runId);
        List<PipelineStep> steps = pipelineStepMapper.selectByRunId(runId);
        List<PipelineApproval> approvals = pipelineApprovalMapper.selectByRunId(runId);

        long priorDurationMs = (run != null && run.getDurationMs() != null) ? run.getDurationMs() : 0L;
        String envType = (run != null && run.getEnvType() != null) ? run.getEnvType() : "DEV";
        String sandboxMode = (run != null && run.getSandboxMode() != null)
                ? run.getSandboxMode() : SandboxMode.normalize(project.getSandboxMode());

        // 预先将挂起前的门禁审计、已跑完步骤与本次审批记录装入 SSE 缓冲，保证前端重连后上下文不断裂
        List<String> historySeed = historyLogFormatter.buildHistoryLines(run, project, steps, approvals, true);
        sseLogBroadcaster.initRunWithHistory(runId, historySeed);

        int resumeOrder = approvedTicket.getStepOrder() != null ? approvedTicket.getStepOrder() : 1;
        sseLogBroadcaster.broadcast(runId,
                String.format("=== [断点唤醒续跑] 审批人 [%s] 已批准放行（意见: %s），从步骤 #%d 恢复执行 ===",
                        approvedTicket.getApprover(),
                        approvedTicket.getApprovalComment() != null ? approvedTicket.getApprovalComment() : "同意发布",
                        resumeOrder));

        log.info("[流水线断点续跑] runId={}, resumeStepOrder={}, approver={}, 线程={}",
                runId, resumeOrder, approvedTicket.getApprover(), Thread.currentThread().getName());

        File workDir = new File(project.getWorkDir());

        try {
            List<StepConfigItem> stepConfigs = parseStepsConfig(project.getStepsConfig());
            terminalOrPauseState = runStepsFromOrder(
                    runId, project, envType, sandboxMode, workDir,
                    steps, stepConfigs, resumeOrder, true, resumeStartTime, priorDurationMs);
        } catch (Exception e) {
            log.error("[流水线断点续跑异常] runId={}", runId, e);
            String errMsg = "断点续跑调度异常: " + e.getMessage();
            markRunFailed(runId, resumeStartTime, priorDurationMs, errMsg);
            sseLogBroadcaster.broadcast(runId, "[ERROR] " + errMsg);
            runAndSaveAiDiagnosis(runId, project, null, errMsg, workDir);
            terminalOrPauseState = PipelineStatus.FAILED;
        } finally {
            finishSseLifecycle(runId, terminalOrPauseState);
        }
    }

    /**
     * 从指定 fromStepOrder 开始顺序执行构建步骤（支持中途遇到步骤级 requireApproval=true 再次无阻塞挂起）
     */
    private String runStepsFromOrder(Long runId,
                                     Project project,
                                     String envType,
                                     String defaultSandboxMode,
                                     File workDir,
                                     List<PipelineStep> persistedSteps,
                                     List<StepConfigItem> stepConfigs,
                                     int fromStepOrder,
                                     boolean currentOrderAlreadyApproved,
                                     LocalDateTime phaseStartTime,
                                     long priorDurationMs) throws Exception {
        if (!workDir.exists() || !workDir.isDirectory()) {
            throw new IllegalArgumentException("项目工作目录不存在或不是有效目录: " + project.getWorkDir());
        }

        int totalSteps = persistedSteps.size();
        for (int idx = Math.max(0, fromStepOrder - 1); idx < totalSteps; idx++) {
            PipelineStep step = persistedSteps.get(idx);
            StepConfigItem stepCfg = idx < stepConfigs.size() ? stepConfigs.get(idx) : null;
            int stepOrder = step.getStepOrder();

            PipelineRun progressUpdate = new PipelineRun();
            progressUpdate.setId(runId);
            progressUpdate.setCurrentStepOrder(stepOrder);
            pipelineRunMapper.updateById(progressUpdate);

            // 判断当前步骤是否触发步骤级人工审批挂起（若刚在该步骤完成审批唤醒则跳过重复挂起）
            boolean needStepApproval = Boolean.TRUE.equals(step.getRequireApproval())
                    && !(stepOrder == fromStepOrder && currentOrderAlreadyApproved);
            if (needStepApproval) {
                String reason = String.format("步骤 #%d [%s] 配置了关键动作人工审批卡点 (STEP_GATE)",
                        stepOrder, step.getStepName());
                suspendForApproval(runId, step, stepOrder, ApprovalStatus.GATE_STEP,
                        reason, phaseStartTime, priorDurationMs);
                return PipelineStatus.WAITING_APPROVAL;
            }

            boolean stepPassed = executeSingleStepInSandbox(
                    runId, project, envType, defaultSandboxMode, workDir, step, stepCfg, totalSteps);

            if (!stepPassed) {
                pipelineStepMapper.skipPendingStepsFromOrder(runId, stepOrder + 1);

                String tailLog = extractLastLines(step.getLogContent(), 60);
                String summary = String.format("步骤 [%d. %s] (沙箱模式=%s) 执行失败 (exitCode=%s):\n%s",
                        step.getStepOrder(), step.getStepName(), step.getSandboxMode(),
                        step.getExitCode(), tailLog);

                markRunFailed(runId, phaseStartTime, priorDurationMs, summary);
                runAndSaveAiDiagnosis(runId, project, step, summary, workDir);

                sseLogBroadcaster.broadcast(runId,
                        String.format("=== [MiniHarness] 流水线 #%d 执行结束: FAILED ===", runId));
                return PipelineStatus.FAILED;
            }
        }

        LocalDateTime runEndTime = LocalDateTime.now();
        long phaseMs = Math.max(0L, Duration.between(phaseStartTime, runEndTime).toMillis());
        long totalDurationMs = priorDurationMs + phaseMs;

        PipelineRun successUpdate = new PipelineRun();
        successUpdate.setId(runId);
        successUpdate.setStatus(PipelineStatus.SUCCESS);
        successUpdate.setEndTime(runEndTime);
        successUpdate.setDurationMs(totalDurationMs);
        pipelineRunMapper.updateById(successUpdate);

        sseLogBroadcaster.broadcast(runId,
                String.format("=== [MiniHarness] 流水线 #%d 全部完成: SUCCESS (累计执行耗时 %dms) ===",
                        runId, totalDurationMs));
        log.info("[流水线成功] runId={}, 共完成 {} 个步骤, 累计执行耗时={}ms",
                runId, totalSteps, totalDurationMs);
        return PipelineStatus.SUCCESS;
    }

    /**
     * 无阻塞持久化人工审批挂起：落库审批单 + 更新主表与当前步骤为 WAITING_APPROVAL，随后工作线程立即返回线程池
     */
    private void suspendForApproval(Long runId,
                                    PipelineStep targetStep,
                                    int stepOrder,
                                    String gateType,
                                    String reason,
                                    LocalDateTime phaseStartTime,
                                    long priorDurationMs) {
        LocalDateTime now = LocalDateTime.now();
        long effectiveExpireMin = approvalExpireMinutes > 0 ? approvalExpireMinutes : 120L;

        PipelineApproval ticket = new PipelineApproval();
        ticket.setRunId(runId);
        ticket.setStepOrder(stepOrder);
        ticket.setGateType(gateType);
        ticket.setStatus(ApprovalStatus.PENDING);
        ticket.setSuspendReason(reason);
        ticket.setExpireTime(now.plusMinutes(effectiveExpireMin));
        pipelineApprovalMapper.insert(ticket);

        if (targetStep != null) {
            PipelineStep waitingStep = new PipelineStep();
            waitingStep.setId(targetStep.getId());
            waitingStep.setStatus(PipelineStatus.WAITING_APPROVAL);
            pipelineStepMapper.updateById(waitingStep);
        }

        long elapsedSoFar = priorDurationMs + Math.max(0L, Duration.between(phaseStartTime, now).toMillis());
        PipelineRun suspendRun = new PipelineRun();
        suspendRun.setId(runId);
        suspendRun.setStatus(PipelineStatus.WAITING_APPROVAL);
        suspendRun.setCurrentStepOrder(stepOrder);
        suspendRun.setDurationMs(elapsedSoFar);
        pipelineRunMapper.updateById(suspendRun);

        sseLogBroadcaster.broadcast(runId, "");
        sseLogBroadcaster.broadcast(runId,
                String.format("⏸ [人工审批挂起 · %s] 审批单 #%d 已创建 | 挂起断点: 步骤 #%d | 原因: %s",
                        gateType, ticket.getId(), stepOrder, reason));
        sseLogBroadcaster.broadcast(runId,
                "⏸ [零线程阻塞] 当前异步执行线程已归还线程池，请在控制台审批卡片提交「批准放行」或「驳回终止」！");

        log.info("[流水线进入审批挂起] runId={}, approvalId={}, gateType={}, stepOrder={}, 工作线程即将释放",
                runId, ticket.getId(), gateType, stepOrder);
    }

    private boolean executeSingleStepInSandbox(Long runId,
                                               Project project,
                                               String envType,
                                               String defaultSandboxMode,
                                               File workDir,
                                               PipelineStep step,
                                               StepConfigItem stepCfg,
                                               int totalSteps) throws Exception {
        long stepStartMs = System.currentTimeMillis();
        String requestedMode = (stepCfg != null && stepCfg.getSandboxMode() != null && !stepCfg.getSandboxMode().isBlank())
                ? SandboxMode.normalize(stepCfg.getSandboxMode())
                : defaultSandboxMode;
        String dockerImage = (stepCfg != null && stepCfg.getDockerImage() != null && !stepCfg.getDockerImage().isBlank())
                ? stepCfg.getDockerImage().trim()
                : project.getDockerImage();
        String networkMode = (stepCfg != null && stepCfg.getNetworkMode() != null && !stepCfg.getNetworkMode().isBlank())
                ? stepCfg.getNetworkMode().trim()
                : project.getDockerNetwork();

        log.info("[步骤开始] runId={}, step={}/{} {} | sandbox={} -> cmd: {}",
                runId, step.getStepOrder(), totalSteps, step.getStepName(), requestedMode, step.getCommand());

        sseLogBroadcaster.broadcast(runId,
                String.format(">>> [步骤 %d/%d] %s | 隔离策略: %s | 执行命令: %s",
                        step.getStepOrder(), totalSteps, step.getStepName(), requestedMode, step.getCommand()));

        PipelineStep runningStep = new PipelineStep();
        runningStep.setId(step.getId());
        runningStep.setStatus(PipelineStatus.RUNNING);
        runningStep.setSandboxMode(requestedMode);
        pipelineStepMapper.updateById(runningStep);

        StepExecutionContext execCtx = new StepExecutionContext(
                runId,
                step.getStepOrder(),
                step.getStepName(),
                step.getCommand(),
                workDir,
                envType,
                requestedMode,
                dockerImage,
                project.getDockerCpuLimit(),
                project.getDockerMemLimit(),
                networkMode
        );

        StepExecutionOutcome outcome = sandboxExecutionRouter.execute(execCtx, line -> {
            log.info("  [runId={} | {}] {}", runId, step.getStepName(), line);
            sseLogBroadcaster.broadcast(runId, line);
        });

        CommandRunner.CommandResult result = outcome.getCommandResult();
        long stepDurationMs = Math.max(0L, System.currentTimeMillis() - stepStartMs);
        boolean passed = !result.isTimedOut() && result.getExitCode() == 0;
        String stepStatus = passed ? PipelineStatus.SUCCESS : PipelineStatus.FAILED;

        PipelineStep finishStep = new PipelineStep();
        finishStep.setId(step.getId());
        finishStep.setStatus(stepStatus);
        finishStep.setSandboxMode(outcome.getActualSandboxMode());
        finishStep.setDockerImage(outcome.getEffectiveImage());
        finishStep.setContainerCmd(truncateStr(outcome.getContainerCmdSummary(), 980));
        finishStep.setExitCode(result.getExitCode());
        finishStep.setLogContent(result.getOutput());
        finishStep.setDurationMs(stepDurationMs);
        pipelineStepMapper.updateById(finishStep);

        step.setExitCode(result.getExitCode());
        step.setLogContent(result.getOutput());
        step.setStatus(stepStatus);
        step.setSandboxMode(outcome.getActualSandboxMode());
        step.setDockerImage(outcome.getEffectiveImage());
        step.setContainerCmd(outcome.getContainerCmdSummary());

        sseLogBroadcaster.broadcast(runId,
                String.format("<<< [步骤 %d/%d] %s 结束: %s (实际隔离=%s, exitCode=%d, 耗时=%dms)",
                        step.getStepOrder(), totalSteps, step.getStepName(),
                        stepStatus, outcome.getActualSandboxMode(), result.getExitCode(), stepDurationMs));
        return passed;
    }

    private List<PipelineStep> initPendingSteps(Long runId,
                                                Project project,
                                                String defaultSandboxMode,
                                                List<StepConfigItem> stepConfigs) {
        List<PipelineStep> list = new ArrayList<>(stepConfigs.size());
        for (int i = 0; i < stepConfigs.size(); i++) {
            StepConfigItem item = stepConfigs.get(i);
            String stepMode = (item.getSandboxMode() != null && !item.getSandboxMode().isBlank())
                    ? SandboxMode.normalize(item.getSandboxMode())
                    : defaultSandboxMode;
            String stepImg = SandboxMode.isDockerRequested(stepMode)
                    ? ((item.getDockerImage() != null && !item.getDockerImage().isBlank())
                    ? item.getDockerImage().trim() : project.getDockerImage())
                    : null;

            PipelineStep step = new PipelineStep();
            step.setRunId(runId);
            step.setStepOrder(i + 1);
            step.setStepName(item.getName());
            step.setCommand(item.getCmd());
            step.setRequireApproval(Boolean.TRUE.equals(item.getRequireApproval()));
            step.setSandboxMode(stepMode);
            step.setDockerImage(stepImg);
            step.setStatus(PipelineStatus.PENDING);
            pipelineStepMapper.insert(step);
            list.add(step);
        }
        return list;
    }

    private void runAndSaveAiDiagnosis(Long runId,
                                       Project project,
                                       PipelineStep failedStep,
                                       String errorSummary,
                                       File workDir) {
        try {
            sseLogBroadcaster.broadcast(runId, "");
            sseLogBroadcaster.broadcast(runId, "--- [AI 智能排障与治理助教] 正在结合门禁上下文与日志生成处置建议... ---");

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

    private void markRunBlocked(Long runId, LocalDateTime startTime, String blockMsg) {
        LocalDateTime endTime = LocalDateTime.now();
        long durationMs = Math.max(0L, Duration.between(startTime, endTime).toMillis());

        PipelineRun blockedUpdate = new PipelineRun();
        blockedUpdate.setId(runId);
        blockedUpdate.setStatus(PipelineStatus.BLOCKED);
        blockedUpdate.setEndTime(endTime);
        blockedUpdate.setDurationMs(durationMs);
        blockedUpdate.setErrorSummary(blockMsg);
        pipelineRunMapper.updateById(blockedUpdate);
        log.warn("[流水线被门禁阻断] runId={}, 原因={}", runId, blockMsg);
    }

    private void markRunFailed(Long runId, LocalDateTime phaseStartTime, long priorDurationMs, String errorMsg) {
        LocalDateTime endTime = LocalDateTime.now();
        long durationMs = priorDurationMs + Math.max(0L, Duration.between(phaseStartTime, endTime).toMillis());

        PipelineRun failedUpdate = new PipelineRun();
        failedUpdate.setId(runId);
        failedUpdate.setStatus(PipelineStatus.FAILED);
        failedUpdate.setEndTime(endTime);
        failedUpdate.setDurationMs(durationMs);
        failedUpdate.setErrorSummary(errorMsg);
        pipelineRunMapper.updateById(failedUpdate);

        log.warn("[流水线失败] runId={}, 累计耗时={}ms, 摘要={}", runId, durationMs, errorMsg);
    }

    private void finishSseLifecycle(Long runId, String state) {
        if (PipelineStatus.WAITING_APPROVAL.equals(state)) {
            sseLogBroadcaster.pauseRun(runId, PipelineStatus.WAITING_APPROVAL);
        } else {
            sseLogBroadcaster.completeRun(runId, state);
        }
    }

    private String truncateStr(String val, int maxLen) {
        if (val == null || val.length() <= maxLen) {
            return val;
        }
        return val.substring(0, maxLen) + "...";
    }
}
