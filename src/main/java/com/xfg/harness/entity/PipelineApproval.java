package com.xfg.harness.entity;

import java.time.LocalDateTime;

/**
 * 对应数据库表: t_pipeline_approval (流水线人工审批挂起与审计留痕表 · Week 2 核心实体)
 */
public class PipelineApproval {

    private Long id;
    private Long runId;
    /** 挂起恢复点对应的步骤序号 */
    private Integer stepOrder;
    /** 卡点类型: POLICY_GATE (策略门禁升级) / STEP_GATE (步骤级卡点) */
    private String gateType;
    /** 状态: PENDING / APPROVED / REJECTED / EXPIRED */
    private String status;
    private String suspendReason;
    private String approver;
    private String approvalComment;
    private LocalDateTime expireTime;
    private LocalDateTime decideTime;
    private LocalDateTime createTime;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getRunId() {
        return runId;
    }

    public void setRunId(Long runId) {
        this.runId = runId;
    }

    public Integer getStepOrder() {
        return stepOrder;
    }

    public void setStepOrder(Integer stepOrder) {
        this.stepOrder = stepOrder;
    }

    public String getGateType() {
        return gateType;
    }

    public void setGateType(String gateType) {
        this.gateType = gateType;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getSuspendReason() {
        return suspendReason;
    }

    public void setSuspendReason(String suspendReason) {
        this.suspendReason = suspendReason;
    }

    public String getApprover() {
        return approver;
    }

    public void setApprover(String approver) {
        this.approver = approver;
    }

    public String getApprovalComment() {
        return approvalComment;
    }

    public void setApprovalComment(String approvalComment) {
        this.approvalComment = approvalComment;
    }

    public LocalDateTime getExpireTime() {
        return expireTime;
    }

    public void setExpireTime(LocalDateTime expireTime) {
        this.expireTime = expireTime;
    }

    public LocalDateTime getDecideTime() {
        return decideTime;
    }

    public void setDecideTime(LocalDateTime decideTime) {
        this.decideTime = decideTime;
    }

    public LocalDateTime getCreateTime() {
        return createTime;
    }

    public void setCreateTime(LocalDateTime createTime) {
        this.createTime = createTime;
    }
}
