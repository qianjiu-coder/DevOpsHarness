package com.xfg.harness.manager;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xfg.harness.common.ApprovalStatus;
import com.xfg.harness.common.PipelineStatus;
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
 * 流水线持久化历史日志拼装器
 *
 * 用于在两个场景下从 MySQL 完整还原控制台轨迹：
 * 1. 用户查看已结束或正处于 WAITING_APPROVAL 挂起态的运行记录；
 * 2. 审批通过唤醒断点续跑时，将挂起前的责任链门禁审计、已完成步骤日志及审批记录衔接至新实时流。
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
        List<String> lines = new ArrayList<>();
        String projName = project != null ? project.getName() : ("Project-" + run.getProjectId());
        String env = run.getEnvType() != null ? run.getEnvType() : "DEV";
        String sandbox = run.getSandboxMode() != null ? run.getSandboxMode() : "HOST";

        if (forResumeSeed) {
            lines.add(String.format("=== [MiniHarness] 流水线 #%d 历史上下文还原 | 项目: %s | 环境: %s | 隔离: %s ===",
                    run.getId(), projName, env, sandbox));
        } else {
            lines.add(String.format("=== [MiniHarness] 构建记录 #%d | 项目: %s | 环境: %s | 隔离: %s | 状态: %s | 耗时: %dms ===",
                    run.getId(), projName, env, sandbox, run.getStatus(),
                    run.getDurationMs() != null ? run.getDurationMs() : 0L));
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

        // 2. 还原前置策略门禁审批记录 (POLICY_GATE)
        appendApprovalsForGate(lines, approvals, ApprovalStatus.GATE_POLICY, null);

        // 3. 还原已执行/进行中步骤日志及步骤级审批卡点记录 (STEP_GATE)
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

        if (!forResumeSeed) {
            if (run.getErrorSummary() != null && !run.getErrorSummary().isBlank()
                    && (PipelineStatus.BLOCKED.equals(run.getStatus())
                    || PipelineStatus.REJECTED.equals(run.getStatus())
                    || (steps == null || steps.isEmpty()))) {
                lines.add("[ERROR] " + run.getErrorSummary());
            }
            if (run.getAiDiagnosis() != null && !run.getAiDiagnosis().isBlank()) {
                lines.add("");
                lines.add("--- [AI 智能排障与治理报告] ---");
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
