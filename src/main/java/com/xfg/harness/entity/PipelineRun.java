package com.xfg.harness.entity;

import java.time.LocalDateTime;

/**
 * 对应数据库表: t_pipeline_run (流水线运行记录主表 · Week 2 增加门禁审计与挂起断点)
 */
public class PipelineRun {

    private Long id;
    private Long projectId;
    /** 状态: PENDING / RUNNING / WAITING_APPROVAL / BLOCKED / REJECTED / SUCCESS / FAILED */
    private String status;
    /** 触发方式: MANUAL / WEBHOOK */
    private String triggerBy;
    /** 目标发布环境快照: DEV / STAGING / PROD */
    private String envType;
    /** 沙箱模式快照: HOST / DOCKER_AUTO / DOCKER */
    private String sandboxMode;
    /** 当前推进或挂起所在的步骤序号 */
    private Integer currentStepOrder;
    /** 责任链策略门禁裁决: PASS / REQUIRE_APPROVAL / BLOCK */
    private String policyDecision;
    /** 责任链策略门禁审计明细 JSON 数组 */
    private String policyReport;
    private Long durationMs;
    private String errorSummary;
    private String aiDiagnosis;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private LocalDateTime createTime;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getProjectId() {
        return projectId;
    }

    public void setProjectId(Long projectId) {
        this.projectId = projectId;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getTriggerBy() {
        return triggerBy;
    }

    public void setTriggerBy(String triggerBy) {
        this.triggerBy = triggerBy;
    }

    public String getEnvType() {
        return envType;
    }

    public void setEnvType(String envType) {
        this.envType = envType;
    }

    public String getSandboxMode() {
        return sandboxMode;
    }

    public void setSandboxMode(String sandboxMode) {
        this.sandboxMode = sandboxMode;
    }

    public Integer getCurrentStepOrder() {
        return currentStepOrder;
    }

    public void setCurrentStepOrder(Integer currentStepOrder) {
        this.currentStepOrder = currentStepOrder;
    }

    public String getPolicyDecision() {
        return policyDecision;
    }

    public void setPolicyDecision(String policyDecision) {
        this.policyDecision = policyDecision;
    }

    public String getPolicyReport() {
        return policyReport;
    }

    public void setPolicyReport(String policyReport) {
        this.policyReport = policyReport;
    }

    public Long getDurationMs() {
        return durationMs;
    }

    public void setDurationMs(Long durationMs) {
        this.durationMs = durationMs;
    }

    public String getErrorSummary() {
        return errorSummary;
    }

    public void setErrorSummary(String errorSummary) {
        this.errorSummary = errorSummary;
    }

    public String getAiDiagnosis() {
        return aiDiagnosis;
    }

    public void setAiDiagnosis(String aiDiagnosis) {
        this.aiDiagnosis = aiDiagnosis;
    }

    public LocalDateTime getStartTime() {
        return startTime;
    }

    public void setStartTime(LocalDateTime startTime) {
        this.startTime = startTime;
    }

    public LocalDateTime getEndTime() {
        return endTime;
    }

    public void setEndTime(LocalDateTime endTime) {
        this.endTime = endTime;
    }

    public LocalDateTime getCreateTime() {
        return createTime;
    }

    public void setCreateTime(LocalDateTime createTime) {
        this.createTime = createTime;
    }
}
