package com.xfg.harness.deploy;

/**
 * 单个真实运行实例（STABLE 基线实例或 CANARY 金丝雀实例）的存活探针与进程状态快照
 */
public class InstanceStatusSnapshot {

    /** STABLE 或 CANARY */
    private String slot;
    private String baseUrl;
    private Integer port;
    private boolean alive;
    private Long pid;
    private String version;
    private int healthHttpStatus;
    private long probeLatencyMs;
    private boolean managedByHarness;
    private String detail;

    public String getSlot() { return slot; }
    public void setSlot(String slot) { this.slot = slot; }

    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }

    public Integer getPort() { return port; }
    public void setPort(Integer port) { this.port = port; }

    public boolean isAlive() { return alive; }
    public void setAlive(boolean alive) { this.alive = alive; }

    public Long getPid() { return pid; }
    public void setPid(Long pid) { this.pid = pid; }

    public String getVersion() { return version; }
    public void setVersion(String version) { this.version = version; }

    public int getHealthHttpStatus() { return healthHttpStatus; }
    public void setHealthHttpStatus(int healthHttpStatus) { this.healthHttpStatus = healthHttpStatus; }

    public long getProbeLatencyMs() { return probeLatencyMs; }
    public void setProbeLatencyMs(long probeLatencyMs) { this.probeLatencyMs = probeLatencyMs; }

    public boolean isManagedByHarness() { return managedByHarness; }
    public void setManagedByHarness(boolean managedByHarness) { this.managedByHarness = managedByHarness; }

    public String getDetail() { return detail; }
    public void setDetail(String detail) { this.detail = detail; }
}
