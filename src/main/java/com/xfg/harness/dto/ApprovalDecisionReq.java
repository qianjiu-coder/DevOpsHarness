package com.xfg.harness.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 人工审批批准/驳回请求参数 DTO (Week 2)
 */
public class ApprovalDecisionReq {

    @NotBlank(message = "审批操作人 approver 不能为空")
    private String approver;

    private String comment;

    public ApprovalDecisionReq() {
    }

    public ApprovalDecisionReq(String approver, String comment) {
        this.approver = approver;
        this.comment = comment;
    }

    public String getApprover() {
        return approver;
    }

    public void setApprover(String approver) {
        this.approver = approver;
    }

    public String getComment() {
        return comment;
    }

    public void setComment(String comment) {
        this.comment = comment;
    }
}
