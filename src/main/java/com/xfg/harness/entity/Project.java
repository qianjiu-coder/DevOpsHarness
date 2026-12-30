package com.xfg.harness.entity;

import java.time.LocalDateTime;

/**
 * 对应数据库表: t_project (交付项目配置表 · Week 3 扩展金丝雀灰度比例与 SLO 自动回滚红线)
 */
public class Project {

    private Long id;
    private String name;
    private String description;
    private String workDir;
    private String stepsConfig;
    /** 目标发布环境: DEV / STAGING / PROD */
    private String envType;
    /** 项目级强制人工审批开关 */
    private Boolean requireApproval;
    /** 沙箱隔离模式: HOST / DOCKER_AUTO / DOCKER */
    private String sandboxMode;
    /** 默认 Docker 构建镜像 */
    private String dockerImage;
    /** 容器 CPU 上限 */
    private String dockerCpuLimit;
    /** 容器内存上限 */
    private String dockerMemLimit;
    /** 容器网络隔离模式: bridge / none */
    private String dockerNetwork;

    /** Week 3: 是否启用构建后金丝雀灰度发布 */
    private Boolean canaryEnabled;
    /** Week 3: 初始金丝雀灰度流量比例 (默认 5%) */
    private Integer canaryWeight;
    /** Week 3: 灰度报错率自动回滚阈值百分比 (默认 10.0%) */
    private Double errorThresholdPct;
    /** Week 3: 触发自动回滚的最小金丝雀样本请求数 (默认 5) */
    private Integer minSampleSize;
    /** Week 3: 灰度自动流量观测时长 (秒) */
    private Integer canaryObserveSeconds;
    /** Week 3: 当前线上稳定基线版本标识 */
    private String stableVersion;
    /** Week 3: 本次待灰度验证的新版本标识 */
    private String canaryVersion;
    /** Week 3: 演练故障注入率 (0~100%，0 代表健康版本) */
    private Integer mockCanaryFaultRate;

    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getWorkDir() {
        return workDir;
    }

    public void setWorkDir(String workDir) {
        this.workDir = workDir;
    }

    public String getStepsConfig() {
        return stepsConfig;
    }

    public void setStepsConfig(String stepsConfig) {
        this.stepsConfig = stepsConfig;
    }

    public String getEnvType() {
        return envType;
    }

    public void setEnvType(String envType) {
        this.envType = envType;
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

    public String getDockerCpuLimit() {
        return dockerCpuLimit;
    }

    public void setDockerCpuLimit(String dockerCpuLimit) {
        this.dockerCpuLimit = dockerCpuLimit;
    }

    public String getDockerMemLimit() {
        return dockerMemLimit;
    }

    public void setDockerMemLimit(String dockerMemLimit) {
        this.dockerMemLimit = dockerMemLimit;
    }

    public String getDockerNetwork() {
        return dockerNetwork;
    }

    public void setDockerNetwork(String dockerNetwork) {
        this.dockerNetwork = dockerNetwork;
    }

    public Boolean getCanaryEnabled() {
        return canaryEnabled;
    }

    public void setCanaryEnabled(Boolean canaryEnabled) {
        this.canaryEnabled = canaryEnabled;
    }

    public Integer getCanaryWeight() {
        return canaryWeight;
    }

    public void setCanaryWeight(Integer canaryWeight) {
        this.canaryWeight = canaryWeight;
    }

    public Double getErrorThresholdPct() {
        return errorThresholdPct;
    }

    public void setErrorThresholdPct(Double errorThresholdPct) {
        this.errorThresholdPct = errorThresholdPct;
    }

    public Integer getMinSampleSize() {
        return minSampleSize;
    }

    public void setMinSampleSize(Integer minSampleSize) {
        this.minSampleSize = minSampleSize;
    }

    public Integer getCanaryObserveSeconds() {
        return canaryObserveSeconds;
    }

    public void setCanaryObserveSeconds(Integer canaryObserveSeconds) {
        this.canaryObserveSeconds = canaryObserveSeconds;
    }

    public String getStableVersion() {
        return stableVersion;
    }

    public void setStableVersion(String stableVersion) {
        this.stableVersion = stableVersion;
    }

    public String getCanaryVersion() {
        return canaryVersion;
    }

    public void setCanaryVersion(String canaryVersion) {
        this.canaryVersion = canaryVersion;
    }

    public Integer getMockCanaryFaultRate() {
        return mockCanaryFaultRate;
    }

    public void setMockCanaryFaultRate(Integer mockCanaryFaultRate) {
        this.mockCanaryFaultRate = mockCanaryFaultRate;
    }

    public LocalDateTime getCreateTime() {
        return createTime;
    }

    public void setCreateTime(LocalDateTime createTime) {
        this.createTime = createTime;
    }

    public LocalDateTime getUpdateTime() {
        return updateTime;
    }

    public void setUpdateTime(LocalDateTime updateTime) {
        this.updateTime = updateTime;
    }
}
