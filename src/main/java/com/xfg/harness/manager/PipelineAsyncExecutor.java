package com.xfg.harness.manager;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xfg.harness.common.ApprovalStatus;
import com.xfg.harness.common.CanaryStatus;
import com.xfg.harness.common.PipelineStatus;
import com.xfg.harness.common.SandboxMode;
import com.xfg.harness.deploy.InstanceStatusSnapshot;
import com.xfg.harness.deploy.ServiceInstanceManager;
import com.xfg.harness.dto.StepConfigItem;
import com.xfg.harness.entity.CanaryRelease;
import com.xfg.harness.entity.PipelineApproval;
import com.xfg.harness.entity.PipelineRun;
import com.xfg.harness.entity.PipelineStep;
import com.xfg.harness.entity.Project;
import com.xfg.harness.git.GitRevisionSnapshot;
import com.xfg.harness.git.GitWorkspaceManager;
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
import com.xfg.harness.service.CanaryReleaseService;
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
 * 流水线后台异步编排执行引擎 (Week 1 + Week 2 + Week 3 全链路闭环版)
 *
 * 完整串联软件交付四大阶段：
 * - Stage 0: 责任链发布策略门禁 (ReleasePolicyChainEngine -> PASS / REQUIRE_APPROVAL / BLOCK)
 * - 人工卡点: 无阻塞持久化挂起与双重 CAS 断点续跑 (WAITING_APPROVAL)
 * - Stage 1: 策略模式宿主机 / Docker 容器沙箱隔离构建与单测 (SandboxExecutionRouter)
 * - Stage 2: 5% 一致性哈希金丝雀灰度分流、SLO 健康监控与报错超标秒级自动回滚 + AI 事故复盘 (CanaryReleaseService)
 */
@Component
public class PipelineAsyncExecutor {

    private static final Logger log = LoggerFactory.getLogger(PipelineAsyncExecutor.class);

    @Value("${harness.approval.expire-minutes:120}")
    private long approvalExpireMinutes;

    private final PipelineRunMapper pipelineRunMapper;
    private final PipelineStepMapper pipelineStepMapper;
    private final PipelineApprovalMapper pipelineApprovalMapper;
    private final GitWorkspaceManager gitWorkspaceManager;
    private final ReleasePolicyChainEngine policyChainEngine;
    private final SandboxExecutionRouter sandboxExecutionRouter;
    private final ServiceInstanceManager serviceInstanceManager;
    private final CanaryReleaseService canaryReleaseService;
    private final SseLogBroadcaster sseLogBroadcaster;
    private final PipelineHistoryLogFormatter historyLogFormatter;
    private final AiDiagnosisService aiDiagnosisService;
    private final ObjectMapper objectMapper;

    public PipelineAsyncExecutor(PipelineRunMapper pipelineRunMapper,
                                 PipelineStepMapper pipelineStepMapper,
                                 PipelineApprovalMapper pipelineApprovalMapper,
                                 GitWorkspaceManager gitWorkspaceManager,
                                 ReleasePolicyChainEngine policyChainEngine,
                                 SandboxExecutionRouter sandboxExecutionRouter,
                                 ServiceInstanceManager serviceInstanceManager,
                                 CanaryReleaseService canaryReleaseService,
                                 SseLogBroadcaster sseLogBroadcaster,
                                 PipelineHistoryLogFormatter historyLogFormatter,
                                 AiDiagnosisService aiDiagnosisService,
                                 ObjectMapper objectMapper) {
        this.pipelineRunMapper = pipelineRunMapper;
        this.pipelineStepMapper = pipelineStepMapper;
        this.pipelineApprovalMapper = pipelineApprovalMapper;
        this.gitWorkspaceManager = gitWorkspaceManager;
        this.policyChainEngine = policyChainEngine;
        this.sandboxExecutionRouter = sandboxExecutionRouter;
        this.serviceInstanceManager = serviceInstanceManager;
        this.canaryReleaseService = canaryReleaseService;
        this.sseLogBroadcaster = sseLogBroadcaster;
        this.historyLogFormatter = historyLogFormatter;
        this.aiDiagnosisService = aiDiagnosisService;
        this.objectMapper = objectMapper;
    }

    /**
     * 入口一：新触发流水线的异步启动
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
                String.format("=== [MiniHarness] 流水线 #%d 启动 | 项目: %s | 环境: %s | 沙箱: %s | 金丝雀灰度: %s ===",
                        runId, project.getName(), envType, sandboxMode,
                        Boolean.TRUE.equals(project.getCanaryEnabled()) ? (project.getCanaryWeight() + "% 开启") : "关闭"));

        log.info("[流水线启动] runId={}, project={}, env={}, sandbox={}, canary={}, 线程={}",
                runId, project.getName(), envType, sandboxMode, project.getCanaryEnabled(),
                Thread.currentThread().getName());

        PipelineRun runningUpdate = new PipelineRun();
        runningUpdate.setId(runId);
        runningUpdate.setStatus(PipelineStatus.RUNNING);
        runningUpdate.setStartTime(phaseStartTime);
        runningUpdate.setCurrentStepOrder(1);
        pipelineRunMapper.updateById(runningUpdate);

        File workDir = new File(project.getWorkDir());

        try {
            List<StepConfigItem> stepConfigs = parseStepsConfig(project.getStepsConfig());
            List<PipelineStep> persistedSteps = initPendingSteps(runId, project, sandboxMode, stepConfigs);

            // Pre-Stage: 真实 Git 代码检出 (clone / fetch / pull) 与当前 HEAD Commit SHA 溯源落盘
            GitRevisionSnapshot gitSnap = gitWorkspaceManager.prepareAndInspectWorkspace(
                    project, line -> sseLogBroadcaster.broadcast(runId, line));
            if (gitSnap.isGitRepository()) {
                PipelineRun gitUpdate = new PipelineRun();
                gitUpdate.setId(runId);
                gitUpdate.setGitBranch(gitSnap.getBranch());
                gitUpdate.setGitCommitSha(gitSnap.getCommitSha());
                gitUpdate.setGitCommitMsg(gitSnap.getCommitMessage());
                pipelineRunMapper.updateById(gitUpdate);
            }

            // Stage 0: 责任链发布策略门禁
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

            if (policyCtx.getFinalDecision() == PolicyDecision.BLOCK) {
                pipelineStepMapper.skipPendingStepsFromOrder(runId, 1);
                String blockMsg = "责任链发布策略门禁阻断: " + policyCtx.getBlockReason();
                markRunTerminal(runId, PipelineStatus.BLOCKED, phaseStartTime, 0L, blockMsg);

                sseLogBroadcaster.broadcast(runId, "[ERROR] [门禁拦截] " + blockMsg);
                runAndSaveAiDiagnosis(runId, project, null, blockMsg, workDir);
                sseLogBroadcaster.broadcast(runId,
                        String.format("=== [MiniHarness] 流水线 #%d 已被安全门禁拦截: BLOCKED ===", runId));
                terminalOrPauseState = PipelineStatus.BLOCKED;
                return;
            }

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

            terminalOrPauseState = runStepsAndCanaryFromOrder(
                    runId, project, envType, sandboxMode, workDir,
                    persistedSteps, stepConfigs, 1, false, phaseStartTime, 0L);

        } catch (Exception e) {
            log.error("[流水线异常中断] runId={}", runId, e);
            String errMsg = "流水线调度异常: " + e.getMessage();
            markRunTerminal(runId, PipelineStatus.FAILED, phaseStartTime, 0L, errMsg);
            sseLogBroadcaster.broadcast(runId, "[ERROR] " + errMsg);
            runAndSaveAiDiagnosis(runId, project, null, errMsg, workDir);
            terminalOrPauseState = PipelineStatus.FAILED;
        } finally {
            finishSseLifecycle(runId, terminalOrPauseState);
        }
    }

    /**
     * 入口二：人工审批批准后，从持久化断点 stepOrder 唤醒并在后台线程池续跑剩余步骤及后续金丝雀灰度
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

        List<String> historySeed = historyLogFormatter.buildHistoryLines(run, project, steps, approvals, true);
        sseLogBroadcaster.initRunWithHistory(runId, historySeed);

        int resumeOrder = approvedTicket.getStepOrder() != null ? approvedTicket.getStepOrder() : 1;
        sseLogBroadcaster.broadcast(runId,
                String.format("=== [断点唤醒续跑] 审批人 [%s] 已批准放行（意见: %s），从步骤 #%d 恢复执行 ===",
                        approvedTicket.getApprover(),
                        approvedTicket.getApprovalComment() != null ? approvedTicket.getApprovalComment() : "同意发布",
                        resumeOrder));

        File workDir = new File(project.getWorkDir());

        try {
            List<StepConfigItem> stepConfigs = parseStepsConfig(project.getStepsConfig());
            terminalOrPauseState = runStepsAndCanaryFromOrder(
                    runId, project, envType, sandboxMode, workDir,
                    steps, stepConfigs, resumeOrder, true, resumeStartTime, priorDurationMs);
        } catch (Exception e) {
            log.error("[流水线断点续跑异常] runId={}", runId, e);
            String errMsg = "断点续跑调度异常: " + e.getMessage();
            markRunTerminal(runId, PipelineStatus.FAILED, resumeStartTime, priorDurationMs, errMsg);
            sseLogBroadcaster.broadcast(runId, "[ERROR] " + errMsg);
            runAndSaveAiDiagnosis(runId, project, null, errMsg, workDir);
            terminalOrPauseState = PipelineStatus.FAILED;
        } finally {
            finishSseLifecycle(runId, terminalOrPauseState);
        }
    }

    /**
     * 执行 Stage 1 构建步骤；全部通过后若开启了金丝雀灰度，则自动衔接 Stage 2 (5% 灰度分流 + 报错超标自动回滚)
     */
    private String runStepsAndCanaryFromOrder(Long runId,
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

                markRunTerminal(runId, PipelineStatus.FAILED, phaseStartTime, priorDurationMs, summary);
                runAndSaveAiDiagnosis(runId, project, step, summary, workDir);

                sseLogBroadcaster.broadcast(runId,
                        String.format("=== [MiniHarness] 流水线 #%d 执行结束: FAILED ===", runId));
                return PipelineStatus.FAILED;
            }
        }

        // Stage 2: 真实服务实例部署与七层 HTTP 反代金丝雀灰度发布
        boolean deployEnabled = Boolean.TRUE.equals(project.getDeployEnabled());
        boolean canaryEnabled = Boolean.TRUE.equals(project.getCanaryEnabled());

        if (deployEnabled && !canaryEnabled) {
            sseLogBroadcaster.broadcast(runId, "");
            sseLogBroadcaster.broadcast(runId, "--- [Stage 2] 执行真实服务进程直接滚动部署 ---");
            serviceInstanceManager.deployDirectToBaseline(
                    runId, project, line -> sseLogBroadcaster.broadcast(runId, line));
        } else if (canaryEnabled) {
            InstanceStatusSnapshot baselineSnap;
            InstanceStatusSnapshot canarySnap;

            if (deployEnabled) {
                sseLogBroadcaster.broadcast(runId, "");
                sseLogBroadcaster.broadcast(runId, "--- [Stage 2-A] 双端口真实服务进程部署与 HTTP /health 存活校验 ---");
                baselineSnap = serviceInstanceManager.ensureBaselineRunning(
                        project, line -> sseLogBroadcaster.broadcast(runId, line));
                canarySnap = serviceInstanceManager.deployCanaryInstance(
                        runId, project, line -> sseLogBroadcaster.broadcast(runId, line));
            } else {
                baselineSnap = serviceInstanceManager.probeInstance(project, CanaryStatus.TARGET_STABLE);
                canarySnap = serviceInstanceManager.probeInstance(project, CanaryStatus.TARGET_CANARY);
                if (!baselineSnap.isAlive() || !canarySnap.isAlive()) {
                    throw new IllegalStateException(String.format(
                            "外部上游实例未就绪：Stable(%s)=%s, Canary(%s)=%s（请先启动上游服务或开启平台自动进程部署 deployEnabled=true）",
                            baselineSnap.getBaseUrl(), baselineSnap.getDetail(),
                            canarySnap.getBaseUrl(), canarySnap.getDetail()));
                }
            }

            PipelineRun canaryStageUpdate = new PipelineRun();
            canaryStageUpdate.setId(runId);
            canaryStageUpdate.setStatus(PipelineStatus.CANARY_RUNNING);
            pipelineRunMapper.updateById(canaryStageUpdate);

            CanaryRelease canaryOutcome = canaryReleaseService.runPipelineCanaryStage(
                    runId, project, baselineSnap, canarySnap,
                    line -> sseLogBroadcaster.broadcast(runId, line));

            if (canaryOutcome != null && CanaryStatus.ROLLED_BACK.equals(canaryOutcome.getStatus())) {
                String rollbackSummary = String.format(
                        "金丝雀灰度自动回滚 [%s (%s, PID=%s) -> %s (%s, PID=%s)]：%s\n"
                                + "真实 HTTP 反代统计：总转发=%d | 基线Stable=%d (5xx=%d) | 金丝雀Canary=%d (5xx=%d, 错误率=%.2f%%, 红线=%.2f%%)\n"
                                + "真实上游 5xx 响应采样：%s",
                        canaryOutcome.getCanaryVersion(), canaryOutcome.getCanaryUrl(),
                        canaryOutcome.getCanaryPid() != null ? canaryOutcome.getCanaryPid() : "ext",
                        canaryOutcome.getStableVersion(), canaryOutcome.getStableUrl(),
                        canaryOutcome.getStablePid() != null ? canaryOutcome.getStablePid() : "ext",
                        canaryOutcome.getRollbackReason(),
                        canaryOutcome.getTotalRequests(), canaryOutcome.getStableRequests(), canaryOutcome.getStableErrors(),
                        canaryOutcome.getCanaryRequests(), canaryOutcome.getCanaryErrors(),
                        canaryOutcome.getCanaryErrorRate(), canaryOutcome.getErrorThresholdPct(),
                        canaryOutcome.getSampleErrorLog() != null ? canaryOutcome.getSampleErrorLog() : "(人工触发回滚)");

                markRunTerminal(runId, PipelineStatus.ROLLED_BACK, phaseStartTime, priorDurationMs, rollbackSummary);
                runAndSaveAiDiagnosis(runId, project, null, rollbackSummary, workDir);

                sseLogBroadcaster.broadcast(runId,
                        String.format("=== [MiniHarness] 流水线 #%d 已完成网关切零与故障金丝雀进程终止: ROLLED_BACK ===", runId));
                return PipelineStatus.ROLLED_BACK;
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
                String.format("=== [MiniHarness] 流水线 #%d 全部完成: SUCCESS (累计耗时 %dms) ===",
                        runId, totalDurationMs));
        log.info("[流水线成功] runId={}, 共完成 {} 个步骤, 累计耗时={}ms",
                runId, totalSteps, totalDurationMs);
        return PipelineStatus.SUCCESS;
    }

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
            sseLogBroadcaster.broadcast(runId, "--- [AI 智能排障与灰度复盘助教] 正在生成根因分析与处置报告... ---");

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

    private void markRunTerminal(Long runId,
                                 String terminalStatus,
                                 LocalDateTime phaseStartTime,
                                 long priorDurationMs,
                                 String errorMsg) {
        LocalDateTime endTime = LocalDateTime.now();
        long durationMs = priorDurationMs + Math.max(0L, Duration.between(phaseStartTime, endTime).toMillis());

        PipelineRun update = new PipelineRun();
        update.setId(runId);
        update.setStatus(terminalStatus);
        update.setEndTime(endTime);
        update.setDurationMs(durationMs);
        update.setErrorSummary(errorMsg);
        pipelineRunMapper.updateById(update);

        log.warn("[流水线异常/阻断/回滚收敛] runId={}, status={}, 耗时={}ms, 摘要={}",
                runId, terminalStatus, durationMs, errorMsg);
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
