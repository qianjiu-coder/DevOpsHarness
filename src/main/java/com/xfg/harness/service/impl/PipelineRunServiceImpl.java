package com.xfg.harness.service.impl;

import com.xfg.harness.common.ApprovalStatus;
import com.xfg.harness.common.PipelineStatus;
import com.xfg.harness.common.SandboxMode;
import com.xfg.harness.dto.ApprovalDecisionReq;
import com.xfg.harness.entity.CanaryRelease;
import com.xfg.harness.entity.PipelineApproval;
import com.xfg.harness.entity.PipelineRun;
import com.xfg.harness.entity.PipelineStep;
import com.xfg.harness.entity.Project;
import com.xfg.harness.manager.PipelineAsyncExecutor;
import com.xfg.harness.manager.PipelineHistoryLogFormatter;
import com.xfg.harness.manager.SseLogBroadcaster;
import com.xfg.harness.mapper.CanaryReleaseMapper;
import com.xfg.harness.mapper.PipelineApprovalMapper;
import com.xfg.harness.mapper.PipelineRunMapper;
import com.xfg.harness.mapper.PipelineStepMapper;
import com.xfg.harness.policy.PolicyDecision;
import com.xfg.harness.service.AiDiagnosisService;
import com.xfg.harness.service.PipelineRunService;
import com.xfg.harness.service.ProjectService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.File;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 流水线运行编排与人工审批核心业务实现类 (Week 3 扩展灰度回滚记录回放与重诊断支持)
 */
@Service
public class PipelineRunServiceImpl implements PipelineRunService {

    private static final Logger log = LoggerFactory.getLogger(PipelineRunServiceImpl.class);

    private final ProjectService projectService;
    private final PipelineRunMapper pipelineRunMapper;
    private final PipelineStepMapper pipelineStepMapper;
    private final PipelineApprovalMapper pipelineApprovalMapper;
    private final PipelineAsyncExecutor pipelineAsyncExecutor;
    private final SseLogBroadcaster sseLogBroadcaster;
    private final PipelineHistoryLogFormatter historyLogFormatter;
    private final AiDiagnosisService aiDiagnosisService;

    private CanaryReleaseMapper canaryReleaseMapper;

    public PipelineRunServiceImpl(ProjectService projectService,
                                  PipelineRunMapper pipelineRunMapper,
                                  PipelineStepMapper pipelineStepMapper,
                                  PipelineApprovalMapper pipelineApprovalMapper,
                                  PipelineAsyncExecutor pipelineAsyncExecutor,
                                  SseLogBroadcaster sseLogBroadcaster,
                                  PipelineHistoryLogFormatter historyLogFormatter,
                                  AiDiagnosisService aiDiagnosisService) {
        this.projectService = projectService;
        this.pipelineRunMapper = pipelineRunMapper;
        this.pipelineStepMapper = pipelineStepMapper;
        this.pipelineApprovalMapper = pipelineApprovalMapper;
        this.pipelineAsyncExecutor = pipelineAsyncExecutor;
        this.sseLogBroadcaster = sseLogBroadcaster;
        this.historyLogFormatter = historyLogFormatter;
        this.aiDiagnosisService = aiDiagnosisService;
    }

    @Autowired(required = false)
    public void setCanaryReleaseMapper(CanaryReleaseMapper canaryReleaseMapper) {
        this.canaryReleaseMapper = canaryReleaseMapper;
    }

    @Override
    public Long triggerRun(Long projectId) {
        return triggerRun(projectId, null, "MANUAL");
    }

    @Override
    public Long triggerRun(Long projectId, String overrideEnvType, String triggerBy) {
        return createAndDispatchRun(projectId, overrideEnvType, triggerBy, null, null, null);
    }

    @Override
    public Long triggerWebhookRun(Long projectId,
                                  String gitBranch,
                                  String gitCommitSha,
                                  String gitCommitMsg,
                                  String triggerBy) {
        return createAndDispatchRun(projectId, null, triggerBy, gitBranch, gitCommitSha, gitCommitMsg);
    }

    private Long createAndDispatchRun(Long projectId,
                                      String overrideEnvType,
                                      String triggerBy,
                                      String gitBranch,
                                      String gitCommitSha,
                                      String gitCommitMsg) {
        Project project = projectService.getProjectById(projectId);

        String effectiveEnv = (overrideEnvType != null && !overrideEnvType.isBlank())
                ? overrideEnvType.trim().toUpperCase()
                : (project.getEnvType() != null ? project.getEnvType() : "DEV");
        String effectiveSandbox = SandboxMode.normalize(project.getSandboxMode());
        String effectiveTrigger = (triggerBy != null && !triggerBy.isBlank())
                ? triggerBy.trim() : "MANUAL";

        PipelineRun run = new PipelineRun();
        run.setProjectId(projectId);
        run.setStatus(PipelineStatus.PENDING);
        run.setTriggerBy(effectiveTrigger);
        run.setGitBranch(gitBranch != null ? gitBranch : project.getGitBranch());
        run.setGitCommitSha(gitCommitSha);
        run.setGitCommitMsg(gitCommitMsg);
        run.setEnvType(effectiveEnv);
        run.setSandboxMode(effectiveSandbox);
        run.setCurrentStepOrder(0);
        run.setPolicyDecision(PolicyDecision.PASS.name());
        pipelineRunMapper.insert(run);

        sseLogBroadcaster.initRun(run.getId());

        log.info("[接收构建触发请求] runId={}, projectId={}, triggerBy={}, branch={}, sha={}, env={}, sandbox={}",
                run.getId(), projectId, effectiveTrigger, run.getGitBranch(),
                gitCommitSha, effectiveEnv, effectiveSandbox);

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
    public List<PipelineApproval> listApprovalsByRun(Long runId) {
        getRunById(runId);
        return pipelineApprovalMapper.selectByRunId(runId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public PipelineRun approveRun(Long runId, ApprovalDecisionReq req) {
        PipelineRun run = getRunById(runId);
        if (!PipelineStatus.WAITING_APPROVAL.equals(run.getStatus())) {
            throw new IllegalArgumentException("当前流水线未处于待审批挂起状态 (当前状态: " + run.getStatus() + ")");
        }

        PipelineApproval pending = pipelineApprovalMapper.selectPendingByRunId(runId);
        if (pending == null) {
            throw new IllegalArgumentException("未找到 runId=" + runId + " 关联的待处理审批单");
        }

        LocalDateTime now = LocalDateTime.now();
        if (pending.getExpireTime() != null && pending.getExpireTime().isBefore(now)) {
            throw new IllegalArgumentException("该审批单已于 " + pending.getExpireTime() + " 超时失效，请重新触发构建");
        }

        String approver = req.getApprover().trim();
        String comment = (req.getComment() == null || req.getComment().isBlank())
                ? "人工核验通过，准予继续执行" : req.getComment().trim();

        int ticketUpdated = pipelineApprovalMapper.casDecide(
                pending.getId(), ApprovalStatus.APPROVED, approver, comment, now);
        if (ticketUpdated == 0) {
            throw new IllegalArgumentException("审批单状态已变更，请勿并发重复提交审批");
        }

        int runUpdated = pipelineRunMapper.casTransitionStatus(
                runId, PipelineStatus.WAITING_APPROVAL, PipelineStatus.RUNNING, null, null);
        if (runUpdated == 0) {
            throw new IllegalArgumentException("流水线状态已被其他请求更新，唤醒终止");
        }

        Project project = projectService.getProjectById(run.getProjectId());
        PipelineApproval approvedTicket = pipelineApprovalMapper.selectById(pending.getId());

        runAfterCommit(() -> pipelineAsyncExecutor.resumePipelineAsync(runId, project, approvedTicket));

        return pipelineRunMapper.selectById(runId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public PipelineRun rejectRun(Long runId, ApprovalDecisionReq req) {
        PipelineRun run = getRunById(runId);
        if (!PipelineStatus.WAITING_APPROVAL.equals(run.getStatus())) {
            throw new IllegalArgumentException("当前流水线未处于待审批挂起状态 (当前状态: " + run.getStatus() + ")");
        }

        PipelineApproval pending = pipelineApprovalMapper.selectPendingByRunId(runId);
        if (pending == null) {
            throw new IllegalArgumentException("未找到 runId=" + runId + " 关联的待处理审批单");
        }

        LocalDateTime now = LocalDateTime.now();
        String approver = req.getApprover().trim();
        String comment = (req.getComment() == null || req.getComment().isBlank())
                ? "审批人驳回本次发布请求" : req.getComment().trim();

        int ticketUpdated = pipelineApprovalMapper.casDecide(
                pending.getId(), ApprovalStatus.REJECTED, approver, comment, now);
        if (ticketUpdated == 0) {
            throw new IllegalArgumentException("审批单状态已变更，请勿并发重复操作");
        }

        String rejectSummary = String.format("人工审批驳回：[%s] 在步骤 #%d 卡点驳回执行，理由：%s",
                approver, pending.getStepOrder(), comment);

        int runUpdated = pipelineRunMapper.casTransitionStatus(
                runId, PipelineStatus.WAITING_APPROVAL, PipelineStatus.REJECTED, rejectSummary, now);
        if (runUpdated == 0) {
            throw new IllegalArgumentException("流水线状态已被其他请求更新");
        }

        pipelineStepMapper.skipPendingStepsFromOrder(runId, pending.getStepOrder());

        log.info("[人工审批驳回] runId={}, approvalId={}, approver={}, reason={}",
                runId, pending.getId(), approver, comment);
        return pipelineRunMapper.selectById(runId);
    }

    @Override
    public SseEmitter subscribeRunLogs(Long runId) {
        PipelineRun run = getRunById(runId);

        if (sseLogBroadcaster.isRunActive(runId)) {
            return sseLogBroadcaster.subscribe(runId);
        }

        Project project = null;
        try {
            project = projectService.getProjectById(run.getProjectId());
        } catch (Exception ignored) {
        }
        List<PipelineStep> steps = pipelineStepMapper.selectByRunId(runId);
        List<PipelineApproval> approvals = pipelineApprovalMapper.selectByRunId(runId);
        CanaryRelease canary = canaryReleaseMapper != null ? canaryReleaseMapper.selectByRunId(runId) : null;
        List<String> lines = historyLogFormatter.buildHistoryLines(run, project, steps, approvals, canary, false);

        if (PipelineStatus.WAITING_APPROVAL.equals(run.getStatus())) {
            return sseLogBroadcaster.replayPausedLines(lines, PipelineStatus.WAITING_APPROVAL);
        }
        return sseLogBroadcaster.replayHistoryLines(lines, run.getStatus());
    }

    @Override
    public String reDiagnoseFailedRun(Long runId) {
        PipelineRun run = getRunById(runId);
        if (!PipelineStatus.FAILED.equals(run.getStatus())
                && !PipelineStatus.BLOCKED.equals(run.getStatus())
                && !PipelineStatus.ROLLED_BACK.equals(run.getStatus())) {
            throw new IllegalArgumentException(
                    "仅失败 (FAILED)、门禁阻断 (BLOCKED) 或灰度回滚 (ROLLED_BACK) 的记录支持触发 AI 诊断，当前状态: " + run.getStatus());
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

    private void runAfterCommit(Runnable task) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    task.run();
                }
            });
        } else {
            task.run();
        }
    }
}
