package com.xfg.harness.policy;

/**
 * 单个责任链策略节点的审计记录（序列化为 JSON 持久化到 t_pipeline_run.policy_report）
 */
public class PolicyCheckItem {

    private int order;
    private String policyCode;
    private String policyName;
    private String decision;
    private String reason;
    private long costMs;

    public PolicyCheckItem() {
    }

    public PolicyCheckItem(int order,
                           String policyCode,
                           String policyName,
                           String decision,
                           String reason,
                           long costMs) {
        this.order = order;
        this.policyCode = policyCode;
        this.policyName = policyName;
        this.decision = decision;
        this.reason = reason;
        this.costMs = costMs;
    }

    public int getOrder() {
        return order;
    }

    public void setOrder(int order) {
        this.order = order;
    }

    public String getPolicyCode() {
        return policyCode;
    }

    public void setPolicyCode(String policyCode) {
        this.policyCode = policyCode;
    }

    public String getPolicyName() {
        return policyName;
    }

    public void setPolicyName(String policyName) {
        this.policyName = policyName;
    }

    public String getDecision() {
        return decision;
    }

    public void setDecision(String decision) {
        this.decision = decision;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public long getCostMs() {
        return costMs;
    }

    public void setCostMs(long costMs) {
        this.costMs = costMs;
    }
}
