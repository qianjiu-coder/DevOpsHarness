package com.xfg.harness.common;

/**
 * 人工审批单据状态与卡点类型常量 (Week 2)
 */
public final class ApprovalStatus {

    /** 待人工审批 */
    public static final String PENDING = "PENDING";

    /** 审批通过，允许续跑 */
    public static final String APPROVED = "APPROVED";

    /** 审批驳回，终止流水线 */
    public static final String REJECTED = "REJECTED";

    /** 超过审批有效期自动超时关闭 */
    public static final String EXPIRED = "EXPIRED";

    /** 卡点类型：前置责任链发布策略门禁升级触发 */
    public static final String GATE_POLICY = "POLICY_GATE";

    /** 卡点类型：流水线步骤级显式人工卡点触发 */
    public static final String GATE_STEP = "STEP_GATE";

    private ApprovalStatus() {
    }
}
