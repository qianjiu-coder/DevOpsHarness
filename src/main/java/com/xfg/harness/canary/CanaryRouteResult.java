package com.xfg.harness.canary;

/**
 * 真实七层 HTTP 反向代理单次路由与上游响应结果 DTO
 */
public class CanaryRouteResult {

    private Long projectId;
    private Long releaseId;
    private String userId;
    /** 命中策略: HEADER_FORCE_CANARY / CONSISTENT_HASH_BUCKET / ATOMIC_ROUND_ROBIN / WEIGHT_ZERO_STABLE */
    private String routeStrategy;
    /** 0 ~ 99 CRC32 哈希分桶号 */
    private int hashBucket;
    /** 转发时刻生效的灰度权重 (0 ~ 100) */
    private int activeCanaryWeight;
    /** STABLE 或 CANARY */
    private String targetGroup;
    /** 实际转发的完整上游 HTTP URL */
    private String upstreamUrl;
    private String servedVersion;
    private Long servedPid;
    /** 真实上游返回的 HTTP 状态码 (如 200 / 400 / 500 / 502 / 504) */
    private int httpStatus;
    /** 真实网络往返耗时 (ms) */
    private long latencyMs;
    /** 真实上游返回的响应体原文 */
    private String responseBody;
    private String contentType;
    private String errorMessage;
    /** 是否因本次真实上游 5xx/连接错误突破 SLO 红线而当场触发了自动切流与杀进程回滚 */
    private boolean autoRollbackTriggered;

    public Long getProjectId() { return projectId; }
    public void setProjectId(Long projectId) { this.projectId = projectId; }

    public Long getReleaseId() { return releaseId; }
    public void setReleaseId(Long releaseId) { this.releaseId = releaseId; }

    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }

    public String getRouteStrategy() { return routeStrategy; }
    public void setRouteStrategy(String routeStrategy) { this.routeStrategy = routeStrategy; }

    public int getHashBucket() { return hashBucket; }
    public void setHashBucket(int hashBucket) { this.hashBucket = hashBucket; }

    public int getActiveCanaryWeight() { return activeCanaryWeight; }
    public void setActiveCanaryWeight(int activeCanaryWeight) { this.activeCanaryWeight = activeCanaryWeight; }

    public String getTargetGroup() { return targetGroup; }
    public void setTargetGroup(String targetGroup) { this.targetGroup = targetGroup; }

    public String getUpstreamUrl() { return upstreamUrl; }
    public void setUpstreamUrl(String upstreamUrl) { this.upstreamUrl = upstreamUrl; }

    public String getServedVersion() { return servedVersion; }
    public void setServedVersion(String servedVersion) { this.servedVersion = servedVersion; }

    public Long getServedPid() { return servedPid; }
    public void setServedPid(Long servedPid) { this.servedPid = servedPid; }

    public int getHttpStatus() { return httpStatus; }
    public void setHttpStatus(int httpStatus) { this.httpStatus = httpStatus; }

    public long getLatencyMs() { return latencyMs; }
    public void setLatencyMs(long latencyMs) { this.latencyMs = latencyMs; }

    public String getResponseBody() { return responseBody; }
    public void setResponseBody(String responseBody) { this.responseBody = responseBody; }

    public String getContentType() { return contentType; }
    public void setContentType(String contentType) { this.contentType = contentType; }

    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }

    public boolean isAutoRollbackTriggered() { return autoRollbackTriggered; }
    public void setAutoRollbackTriggered(boolean autoRollbackTriggered) { this.autoRollbackTriggered = autoRollbackTriggered; }
}
