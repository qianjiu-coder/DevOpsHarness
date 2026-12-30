package com.xfg.harness.entity;

import java.time.LocalDateTime;

/**
 * 对应数据库表: t_pipeline_step (流水线步骤执行明细表 · Week 2 扩展步前卡点与容器隔离审计)
 */
public class PipelineStep {

    private Long id;
    private Long runId;
    private Integer stepOrder;
    private String stepName;
    private String command;
    /** 执行该步骤前是否需要人工审批挂起 */
    private Boolean requireApproval;
    /** 实际生效隔离模式: HOST / DOCKER / DOCKER_FALLBACK */
    private String sandboxMode;
    /** 容器模式下使用的镜像 */
    private String dockerImage;
    /** 受控容器编排命令摘要 */
    private String containerCmd;
    /** 状态: PENDING / RUNNING / WAITING_APPROVAL / SUCCESS / FAILED / SKIPPED */
    private String status;
    private Integer exitCode;
    private String logContent;
    private Long durationMs;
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

    public String getStepName() {
        return stepName;
    }

    public void setStepName(String stepName) {
        this.stepName = stepName;
    }

    public String getCommand() {
        return command;
    }

    public void setCommand(String command) {
        this.command = command;
    }

    public Boolean getRequireApproval() {
        return requireApproval;
    }

    public void setRequireApproval(Boolean requireApproval) {
        this.requireApproval = requireApproval;
    }

    public String getSandboxMode() {
        return sandboxMode;
    }

    public void setSandboxMode(String sandboxMode) {
        this.sandboxMode = sandboxMode;
    }

    public String getDockerImage() {
        return dockerImage;
    }

    public void setDockerImage(String dockerImage) {
        this.dockerImage = dockerImage;
    }

    public String getContainerCmd() {
        return containerCmd;
    }

    public void setContainerCmd(String containerCmd) {
        this.containerCmd = containerCmd;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Integer getExitCode() {
        return exitCode;
    }

    public void setExitCode(Integer exitCode) {
        this.exitCode = exitCode;
    }

    public String getLogContent() {
        return logContent;
    }

    public void setLogContent(String logContent) {
        this.logContent = logContent;
    }

    public Long getDurationMs() {
        return durationMs;
    }

    public void setDurationMs(Long durationMs) {
        this.durationMs = durationMs;
    }

    public LocalDateTime getCreateTime() {
        return createTime;
    }

    public void setCreateTime(LocalDateTime createTime) {
        this.createTime = createTime;
    }
}
