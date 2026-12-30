package com.xfg.harness.policy;

import com.xfg.harness.dto.StepConfigItem;
import com.xfg.harness.entity.Project;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 责任链发布门禁执行上下文（贯穿全部策略节点，收集逐站裁决与升级原因）
 */
public class PolicyContext {

    private final Long runId;
    private final Project project;
    private final String envType;
    private final String sandboxMode;
    private final String triggerBy;
    private final LocalDateTime triggerTime;
    private final List<StepConfigItem> steps;

    private PolicyDecision finalDecision = PolicyDecision.PASS;
    private final List<PolicyCheckItem> checkItems = new ArrayList<>();
    private final List<String> approvalReasons = new ArrayList<>();
    private String blockReason;

    public PolicyContext(Long runId,
                         Project project,
                         String envType,
                         String sandboxMode,
                         String triggerBy,
                         LocalDateTime triggerTime,
                         List<StepConfigItem> steps) {
        this.runId = runId;
        this.project = project;
        this.envType = (envType == null || envType.isBlank()) ? "DEV" : envType.trim().toUpperCase();
        this.sandboxMode = (sandboxMode == null || sandboxMode.isBlank()) ? "HOST" : sandboxMode.trim().toUpperCase();
        this.triggerBy = triggerBy;
        this.triggerTime = triggerTime != null ? triggerTime : LocalDateTime.now();
        this.steps = steps != null ? List.copyOf(steps) : Collections.emptyList();
    }

    public void recordPass(ReleasePolicyHandler handler, String reason, long costMs) {
        checkItems.add(new PolicyCheckItem(
                handler.getOrder(),
                handler.getPolicyCode(),
                handler.getPolicyName(),
                PolicyDecision.PASS.name(),
                reason,
                costMs
        ));
    }

    public void recordRequireApproval(ReleasePolicyHandler handler, String reason, long costMs) {
        finalDecision = finalDecision.escalate(PolicyDecision.REQUIRE_APPROVAL);
        approvalReasons.add("[" + handler.getPolicyName() + "] " + reason);
        checkItems.add(new PolicyCheckItem(
                handler.getOrder(),
                handler.getPolicyCode(),
                handler.getPolicyName(),
                PolicyDecision.REQUIRE_APPROVAL.name(),
                reason,
                costMs
        ));
    }

    public void recordBlock(ReleasePolicyHandler handler, String reason, long costMs) {
        finalDecision = PolicyDecision.BLOCK;
        blockReason = "[" + handler.getPolicyName() + "] " + reason;
        checkItems.add(new PolicyCheckItem(
                handler.getOrder(),
                handler.getPolicyCode(),
                handler.getPolicyName(),
                PolicyDecision.BLOCK.name(),
                reason,
                costMs
        ));
    }

    public Long getRunId() {
        return runId;
    }

    public Project getProject() {
        return project;
    }

    public String getEnvType() {
        return envType;
    }

    public String getSandboxMode() {
        return sandboxMode;
    }

    public String getTriggerBy() {
        return triggerBy;
    }

    public LocalDateTime getTriggerTime() {
        return triggerTime;
    }

    public List<StepConfigItem> getSteps() {
        return steps;
    }

    public PolicyDecision getFinalDecision() {
        return finalDecision;
    }

    public List<PolicyCheckItem> getCheckItems() {
        return Collections.unmodifiableList(checkItems);
    }

    public List<String> getApprovalReasons() {
        return Collections.unmodifiableList(approvalReasons);
    }

    public String getMergedApprovalReason() {
        return String.join("；", approvalReasons);
    }

    public String getBlockReason() {
        return blockReason;
    }
}
