package com.xfg.harness.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 新增或修改项目的请求参数 DTO (Week 3 向后兼容扩展 5% 灰度权重、错误率阈值与版本标识)
 */
public class ProjectSaveReq {

    @NotBlank(message = "项目名称不能为空")
    private String name;

    private String description;

    @NotBlank(message = "本机工作目录 workDir 不能为空")
    private String workDir;

    @NotBlank(message = "构建步骤配置 stepsConfig 不能为空")
    private String stepsConfig;

    private String envType;
    private Boolean requireApproval;
    private String sandboxMode;
    private String dockerImage;
    private String dockerCpuLimit;
    private String dockerMemLimit;
    private String dockerNetwork;

    /** Week 3: 是否开启金丝雀灰度发布 (默认 false) */
    private Boolean canaryEnabled;
    /** Week 3: 初始金丝雀分流百分比 (默认 5) */
    private Integer canaryWeight;
    /** Week 3: 报错率自动回滚红线百分比 (默认 10.0) */
    private Double errorThresholdPct;
    /** Week 3: 触发熔断最小灰度样本数 (默认 5) */
    private Integer minSampleSize;
    /** Week 3: 灰度自动观测时长秒数 (默认 8) */
    private Integer canaryObserveSeconds;
    /** Week 3: 当前稳定基线版本 (默认 v1.0.0-stable) */
    private String stableVersion;
    /** Week 3: 待灰度新版本 (默认 v1.1.0-canary) */
    private String canaryVersion;
    /** Week 3: 演练故障注入率 0~100 (默认 0) */
    private Integer mockCanaryFaultRate;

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
}
