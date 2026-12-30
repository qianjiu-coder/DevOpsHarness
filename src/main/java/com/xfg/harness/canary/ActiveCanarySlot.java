package com.xfg.harness.canary;

import com.xfg.harness.common.CanaryStatus;
import com.xfg.harness.entity.CanaryRelease;
import com.xfg.harness.entity.Project;

import java.time.LocalDateTime;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.LongAdder;

/**
 * 内存态活跃金丝雀发布路由槽位 (零假模拟桩 · 100% 统计真实反向代理 HTTP 响应指标)
 */
public class ActiveCanarySlot {

    private final Long releaseId;
    private final Long runId;
    private final Long projectId;
    private final String projectName;
    private final Project project;
    private final String stableVersion;
    private final String canaryVersion;
    private final String stableUrl;
    private final String canaryUrl;
    private final Long stablePid;
    private final Long canaryPid;
    private final int initialWeight;
    private final double errorThresholdPct;
    private final int minSampleSize;
    private final LocalDateTime startTime;

    private final AtomicInteger canaryWeight;
    private final AtomicReference<String> status;

    private final LongAdder totalRequests = new LongAdder();
    private final LongAdder stableRequests = new LongAdder();
    private final LongAdder stableErrors = new LongAdder();
    private final LongAdder canaryRequests = new LongAdder();
    private final LongAdder canaryErrors = new LongAdder();
    private final LongAdder canaryLatencySumMs = new LongAdder();

    private final AtomicReference<String> sampleErrorLog = new AtomicReference<>();
    private final AtomicReference<String> rollbackReason = new AtomicReference<>();
    private final AtomicReference<LocalDateTime> endTime = new AtomicReference<>();
    private final CountDownLatch terminalLatch = new CountDownLatch(1);

    public ActiveCanarySlot(CanaryRelease entity, Project project) {
        this.releaseId = entity.getId();
        this.runId = entity.getRunId();
        this.projectId = entity.getProjectId();
        this.projectName = project.getName();
        this.project = project;
        this.stableVersion = entity.getStableVersion();
        this.canaryVersion = entity.getCanaryVersion();
        this.stableUrl = entity.getStableUrl();
        this.canaryUrl = entity.getCanaryUrl();
        this.stablePid = entity.getStablePid();
        this.canaryPid = entity.getCanaryPid();
        this.initialWeight = entity.getInitialWeight();
        this.errorThresholdPct = entity.getErrorThresholdPct();
        this.minSampleSize = entity.getMinSampleSize();
        this.startTime = entity.getStartTime() != null ? entity.getStartTime() : LocalDateTime.now();

        this.canaryWeight = new AtomicInteger(entity.getCanaryWeight());
        this.status = new AtomicReference<>(CanaryStatus.CANARY_RUNNING);
    }

    /**
     * 记录一次真实上游 HTTP 转发结果（仅 HTTP >= 500、连接拒绝 502、网关超时 504 计入服务端错误率）
     */
    public void recordRealUpstreamCall(String targetGroup,
                                       boolean isServerError,
                                       long latencyMs,
                                       String errorDetail) {
        totalRequests.increment();
        if (CanaryStatus.TARGET_CANARY.equals(targetGroup)) {
            canaryRequests.increment();
            canaryLatencySumMs.add(Math.max(1L, latencyMs));
            if (isServerError) {
                canaryErrors.increment();
                if (errorDetail != null && !errorDetail.isBlank()) {
                    String clipped = errorDetail.length() > 460
                            ? errorDetail.substring(0, 460) + "..." : errorDetail;
                    sampleErrorLog.compareAndSet(null, clipped);
                }
            }
        } else {
            stableRequests.increment();
            if (isServerError) {
                stableErrors.increment();
            }
        }
    }

    public double currentCanaryErrorRatePct() {
        long cReq = canaryRequests.sum();
        if (cReq <= 0) {
            return 0.0;
        }
        return Math.round((canaryErrors.sum() * 10000.0) / cReq) / 100.0;
    }

    public long currentCanaryAvgLatencyMs() {
        long cReq = canaryRequests.sum();
        if (cReq <= 0) {
            return 0L;
        }
        return canaryLatencySumMs.sum() / cReq;
    }

    public CanaryRelease toSnapshotEntity() {
        CanaryRelease snap = new CanaryRelease();
        snap.setId(releaseId);
        snap.setRunId(runId);
        snap.setProjectId(projectId);
        snap.setStableVersion(stableVersion);
        snap.setCanaryVersion(canaryVersion);
        snap.setStableUrl(stableUrl);
        snap.setCanaryUrl(canaryUrl);
        snap.setStablePid(stablePid);
        snap.setCanaryPid(canaryPid);
        snap.setInitialWeight(initialWeight);
        snap.setCanaryWeight(canaryWeight.get());
        snap.setErrorThresholdPct(errorThresholdPct);
        snap.setMinSampleSize(minSampleSize);
        snap.setStatus(status.get());
        snap.setTotalRequests(totalRequests.sum());
        snap.setStableRequests(stableRequests.sum());
        snap.setStableErrors(stableErrors.sum());
        snap.setCanaryRequests(canaryRequests.sum());
        snap.setCanaryErrors(canaryErrors.sum());
        snap.setCanaryErrorRate(currentCanaryErrorRatePct());
        snap.setCanaryAvgLatencyMs(currentCanaryAvgLatencyMs());
        snap.setRollbackReason(rollbackReason.get());
        snap.setSampleErrorLog(sampleErrorLog.get());
        snap.setStartTime(startTime);
        snap.setEndTime(endTime.get());
        return snap;
    }

    public Long getReleaseId() { return releaseId; }
    public Long getRunId() { return runId; }
    public Long getProjectId() { return projectId; }
    public String getProjectName() { return projectName; }
    public Project getProject() { return project; }
    public String getStableVersion() { return stableVersion; }
    public String getCanaryVersion() { return canaryVersion; }
    public String getStableUrl() { return stableUrl; }
    public String getCanaryUrl() { return canaryUrl; }
    public Long getStablePid() { return stablePid; }
    public Long getCanaryPid() { return canaryPid; }
    public int getInitialWeight() { return initialWeight; }
    public double getErrorThresholdPct() { return errorThresholdPct; }
    public int getMinSampleSize() { return minSampleSize; }

    public int getCanaryWeight() { return canaryWeight.get(); }
    public void setCanaryWeight(int weight) { this.canaryWeight.set(weight); }

    public String getStatus() { return status.get(); }
    public boolean casStatus(String expected, String target) { return status.compareAndSet(expected, target); }

    public long getCanaryRequestsCount() { return canaryRequests.sum(); }
    public long getCanaryErrorsCount() { return canaryErrors.sum(); }
    public long getTotalRequestsCount() { return totalRequests.sum(); }
    public long getStableRequestsCount() { return stableRequests.sum(); }
    public long getStableErrorsCount() { return stableErrors.sum(); }
    public String getSampleErrorLog() { return sampleErrorLog.get(); }

    public void markTerminated(String reason) {
        if (reason != null) {
            rollbackReason.compareAndSet(null, reason);
        }
        endTime.compareAndSet(null, LocalDateTime.now());
        terminalLatch.countDown();
    }

    public CountDownLatch getTerminalLatch() { return terminalLatch; }
}
