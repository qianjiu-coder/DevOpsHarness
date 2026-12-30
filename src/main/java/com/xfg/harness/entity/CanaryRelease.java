package com.xfg.harness.entity;

import java.time.LocalDateTime;

/**
 * 对应数据库表: t_canary_release (真实 HTTP 反代灰度分流与双进程 PID 审计表)
 */
public class CanaryRelease {

    private Long id;
    private Long runId;
    private Long projectId;
    private String stableVersion;
    private String canaryVersion;
    private String stableUrl;
    private String canaryUrl;
    private Long stablePid;
    private Long canaryPid;
    private Integer initialWeight;
    private Integer canaryWeight;
    private Double errorThresholdPct;
    private Integer minSampleSize;
    private String status;
    private Long totalRequests;
    private Long stableRequests;
    private Long stableErrors;
    private Long canaryRequests;
    private Long canaryErrors;
    private Double canaryErrorRate;
    private Long canaryAvgLatencyMs;
    private String rollbackReason;
    private String sampleErrorLog;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private LocalDateTime updateTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getRunId() { return runId; }
    public void setRunId(Long runId) { this.runId = runId; }

    public Long getProjectId() { return projectId; }
    public void setProjectId(Long projectId) { this.projectId = projectId; }

    public String getStableVersion() { return stableVersion; }
    public void setStableVersion(String stableVersion) { this.stableVersion = stableVersion; }

    public String getCanaryVersion() { return canaryVersion; }
    public void setCanaryVersion(String canaryVersion) { this.canaryVersion = canaryVersion; }

    public String getStableUrl() { return stableUrl; }
    public void setStableUrl(String stableUrl) { this.stableUrl = stableUrl; }

    public String getCanaryUrl() { return canaryUrl; }
    public void setCanaryUrl(String canaryUrl) { this.canaryUrl = canaryUrl; }

    public Long getStablePid() { return stablePid; }
    public void setStablePid(Long stablePid) { this.stablePid = stablePid; }

    public Long getCanaryPid() { return canaryPid; }
    public void setCanaryPid(Long canaryPid) { this.canaryPid = canaryPid; }

    public Integer getInitialWeight() { return initialWeight; }
    public void setInitialWeight(Integer initialWeight) { this.initialWeight = initialWeight; }

    public Integer getCanaryWeight() { return canaryWeight; }
    public void setCanaryWeight(Integer canaryWeight) { this.canaryWeight = canaryWeight; }

    public Double getErrorThresholdPct() { return errorThresholdPct; }
    public void setErrorThresholdPct(Double errorThresholdPct) { this.errorThresholdPct = errorThresholdPct; }

    public Integer getMinSampleSize() { return minSampleSize; }
    public void setMinSampleSize(Integer minSampleSize) { this.minSampleSize = minSampleSize; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public Long getTotalRequests() { return totalRequests; }
    public void setTotalRequests(Long totalRequests) { this.totalRequests = totalRequests; }

    public Long getStableRequests() { return stableRequests; }
    public void setStableRequests(Long stableRequests) { this.stableRequests = stableRequests; }

    public Long getStableErrors() { return stableErrors; }
    public void setStableErrors(Long stableErrors) { this.stableErrors = stableErrors; }

    public Long getCanaryRequests() { return canaryRequests; }
    public void setCanaryRequests(Long canaryRequests) { this.canaryRequests = canaryRequests; }

    public Long getCanaryErrors() { return canaryErrors; }
    public void setCanaryErrors(Long canaryErrors) { this.canaryErrors = canaryErrors; }

    public Double getCanaryErrorRate() { return canaryErrorRate; }
    public void setCanaryErrorRate(Double canaryErrorRate) { this.canaryErrorRate = canaryErrorRate; }

    public Long getCanaryAvgLatencyMs() { return canaryAvgLatencyMs; }
    public void setCanaryAvgLatencyMs(Long canaryAvgLatencyMs) { this.canaryAvgLatencyMs = canaryAvgLatencyMs; }

    public String getRollbackReason() { return rollbackReason; }
    public void setRollbackReason(String rollbackReason) { this.rollbackReason = rollbackReason; }

    public String getSampleErrorLog() { return sampleErrorLog; }
    public void setSampleErrorLog(String sampleErrorLog) { this.sampleErrorLog = sampleErrorLog; }

    public LocalDateTime getStartTime() { return startTime; }
    public void setStartTime(LocalDateTime startTime) { this.startTime = startTime; }

    public LocalDateTime getEndTime() { return endTime; }
    public void setEndTime(LocalDateTime endTime) { this.endTime = endTime; }

    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
}
