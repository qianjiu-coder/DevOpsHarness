package com.xfg.harness.manager;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xfg.harness.common.ApprovalStatus;
import com.xfg.harness.common.CanaryStatus;
import com.xfg.harness.common.PipelineStatus;
import com.xfg.harness.entity.CanaryRelease;
import com.xfg.harness.entity.PipelineApproval;
import com.xfg.harness.entity.PipelineRun;
import com.xfg.harness.entity.PipelineStep;
import com.xfg.harness.entity.Project;
import com.xfg.harness.policy.PolicyCheckItem;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 流水线持久化历史日志拼装器 (Week 3 扩展 Stage 2 金丝雀灰度分流与自动回滚审计回放)
 */
@Component
public class PipelineHistoryLogFormatter {

    private final ObjectMapper objectMapper;

    public PipelineHistoryLogFormatter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public List<String> buildHistoryLines(PipelineRun run,
                                          Project project,
                                          List<PipelineStep> steps,
                                          List<PipelineApproval> approvals,
                                          boolean forResumeSeed) {
        return buildHistoryLines(run, project, steps, approvals, null, forResumeSeed);
    }

    public List<String> buildHistoryLines(PipelineRun run,
                                          Project project,
                                          List<PipelineStep> steps,
                                          List<PipelineApproval> approvals,
                                          CanaryRelease canary,
                                          boolean forResumeSeed) {
        List<String> lines = new ArrayList<>();
        String projName = project != null ? project.getName() : ("Project-" + run.getProjectId());
        String env = run.getEnvType() != null ? run.getEnvType() : "DEV";
        String sandbox = run.getSandboxMode() != null ? run.getSandboxMode() : "HOST";
        String gitMeta = (run.getGitCommitSha() != null && !run.getGitCommitSha().isBlank())
                ? String.format(" | Git: %s@%s",
                run.getGitBranch() != null ? run.getGitBranch() : "HEAD", run.getGitCommitSha())
                : "";

        if (forResumeSeed) {
            lines.add(String.format("=== [MiniHarness] 流水线 #%d 历史上下文还原 | 项目: %s%s | 环境: %s | 隔离: %s ===",
                    run.getId(), projName, gitMeta, env, sandbox));
        } else {
            lines.add(String.format("=== [MiniHarness] 构建记录 #%d | 项目: %s%s | 环境: %s | 隔离: %s | 状态: %s | 耗时: %dms ===",
                    run.getId(), projName, gitMeta, env, sandbox, run.getStatus(),
                    run.getDurationMs() != null ? run.getDurationMs() : 0L));
        }
        if (run.getGitCommitSha() != null && !run.getGitCommitSha().isBlank()) {
            lines.add(String.format("[GIT-SCM] 锁定版本: branch=%s | commit=%s | trigger=%s | msg=\"%s\"",
                    run.getGitBranch() != null ? run.getGitBranch() : "-",
                    run.getGitCommitSha(),
                    run.getTriggerBy() != null ? run.getTriggerBy() : "MANUAL",
                    run.getGitCommitMsg() != null ? run.getGitCommitMsg() : ""));
        }

        // 1. 还原责任链发布策略门禁审计明细
        if (run.getPolicyReport() != null && !run.getPolicyReport().isBlank()) {
            try {
                List<PolicyCheckItem> items = objectMapper.readValue(
                        run.getPolicyReport(), new TypeReference<List<PolicyCheckItem>>() {});
                if (!items.isEmpty()) {
                    lines.add(String.format("--- [Stage 0] 责任链发布策略门禁审计 (最终裁决: %s) ---",
                            run.getPolicyDecision()));
                    for (PolicyCheckItem item : items) {
                        lines.add(String.format("  [门禁 %d] %s (%s) -> %s (%dms) | %s",
                                item.getOrder(), item.getPolicyName(), item.getPolicyCode(),
                                item.getDecision(), item.getCostMs(), item.getReason()));
                    }
                }
            } catch (Exception ignored) {
            }
        }

        // 2. 还原前置策略门禁审批记录
        appendApprovalsForGate(lines, approvals, ApprovalStatus.GATE_POLICY, null);

        // 3. 还原构建步骤日志与步骤级卡点记录
        if (steps != null) {
            for (PipelineStep step : steps) {
                appendApprovalsForGate(lines, approvals, ApprovalStatus.GATE_STEP, step.getStepOrder());

                if (forResumeSeed && (PipelineStatus.PENDING.equals(step.getStatus())
                        || PipelineStatus.WAITING_APPROVAL.equals(step.getStatus()))) {
                    continue;
                }

                String modeTag = step.getSandboxMode() != null ? step.getSandboxMode() : "HOST";
                lines.add(String.format(">>> [步骤 %d] %s | 隔离: %s | cmd: %s | 状态: %s (exitCode=%s)",
                        step.getStepOrder(), step.getStepName(), modeTag, step.getCommand(),
                        step.getStatus(), step.getExitCode()));
                if (step.getLogContent() != null && !step.getLogContent().isBlank()) {
                    Collections.addAll(lines, step.getLogContent().split("\r?\n"));
                }
            }
        }

        // 4. 还原 Week 3 Stage 2 金丝雀灰度分流与自动回滚审计摘要
        if (!forResumeSeed && canary != null) {
            lines.add("");
            lines.add(String.format("--- [Stage 2] 真七层 HTTP 反代灰度与双进程守护记录 (灰度单 #%d | 状态: %s) ---",
                    canary.getId(), canary.getStatus()));
            lines.add(String.format("[L7-PROXY] 上游拓扑: Stable=%s (PID=%s, %s) vs Canary=%s (PID=%s, %s) | 权重: %d%% -> %d%%",
                    canary.getStableUrl() != null ? canary.getStableUrl() : "-",
                    canary.getStablePid() != null ? canary.getStablePid() : "-",
                    canary.getStableVersion(),
                    canary.getCanaryUrl() != null ? canary.getCanaryUrl() : "-",
                    canary.getCanaryPid() != null ? canary.getCanaryPid() : "-",
                    canary.getCanaryVersion(),
                    canary.getInitialWeight(), canary.getCanaryWeight()));
            lines.add(String.format("[L7-METRICS] 真实转发总请求=%d | Stable=%d (5xx=%d) | Canary=%d (5xx=%d, 错误率=%.2f%%, 阈值=%.2f%%, 均耗=%dms)",
                    canary.getTotalRequests(), canary.getStableRequests(), canary.getStableErrors(),
                    canary.getCanaryRequests(), canary.getCanaryErrors(),
                    canary.getCanaryErrorRate(), canary.getErrorThresholdPct(), canary.getCanaryAvgLatencyMs()));
            if (CanaryStatus.ROLLED_BACK.equals(canary.getStatus())) {
                lines.add("🚨 [L7-PROXY 熔断原因] " + canary.getRollbackReason());
                if (canary.getSampleErrorLog() != null) {
                    lines.add("📌 [真实上游 5xx 响应采样] " + canary.getSampleErrorLog());
                }
                lines.add("⏪ [进程与流量止血] 网关权重已切回 0%，故障金丝雀进程已终止，100% 流量由基线 [" + canary.getStableUrl() + "] 承接");
            } else if (CanaryStatus.PROMOTED.equals(canary.getStatus())) {
                lines.add("🎉 [零停机滚动转正完成] 灰度期真实 HTTP SLO 达标，基线端口已滚动升级至新版本 [" + canary.getCanaryVersion() + "]");
            }
        }

        if (!forResumeSeed) {
            if (run.getErrorSummary() != null && !run.getErrorSummary().isBlank()
                    && (PipelineStatus.BLOCKED.equals(run.getStatus())
                    || PipelineStatus.REJECTED.equals(run.getStatus())
                    || (steps == null || steps.isEmpty()))) {
                lines.add("[ERROR] " + run.getErrorSummary());
            }
            if (run.getAiDiagnosis() != null && !run.getAiDiagnosis().isBlank()) {
                lines.add("");
                lines.add("--- [AI 智能排障与灰度复盘报告] ---");
                for (String diagLine : run.getAiDiagnosis().split("\r?\n")) {
                    lines.add("[AI诊断] " + diagLine);
                }
            }
            if (PipelineStatus.WAITING_APPROVAL.equals(run.getStatus())) {
                lines.add("⏸ [等待人工审批] 当前流水线已无阻塞挂起，请在下方审批工作台点击「批准放行」或「驳回终止」...");
            } else {
                lines.add(String.format("=== [MiniHarness] 构建 #%d 回放完毕 (%s) ===", run.getId(), run.getStatus()));
            }
        }
        return lines;
    }

    private void appendApprovalsForGate(List<String> lines,
                                        List<PipelineApproval> approvals,
                                        String gateType,
                                        Integer stepOrder) {
        if (approvals == null || approvals.isEmpty()) {
            return;
        }
        for (PipelineApproval ap : approvals) {
            if (!gateType.equals(ap.getGateType())) {
                continue;
            }
            if (stepOrder != null && !stepOrder.equals(ap.getStepOrder())) {
                continue;
            }
            lines.add(String.format("⏸ [审批卡点 #%d | %s] 触发挂起原因: %s",
                    ap.getId(), ap.getGateType(), ap.getSuspendReason()));
            if (ApprovalStatus.APPROVED.equals(ap.getStatus())) {
                lines.add(String.format("✅ [审批通过] 审批人: %s | 意见: %s | 恢复步骤: #%d",
                        ap.getApprover(),
                        ap.getApprovalComment() != null ? ap.getApprovalComment() : "同意放行",
                        ap.getStepOrder()));
            } else if (ApprovalStatus.REJECTED.equals(ap.getStatus())
                    || ApprovalStatus.EXPIRED.equals(ap.getStatus())) {
                lines.add(String.format("✖ [审批终止 - %s] 操作人: %s | 说明: %s",
                        ap.getStatus(),
                        ap.getApprover() != null ? ap.getApprover() : "SYSTEM",
                        ap.getApprovalComment() != null ? ap.getApprovalComment() : ""));
            }
        }
    }
}
