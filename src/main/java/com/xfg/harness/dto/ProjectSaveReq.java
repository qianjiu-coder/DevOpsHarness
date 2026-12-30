package com.xfg.harness.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 新增或修改项目的请求参数 DTO (支持真 Git 检出、真双端口服务进程部署与真 HTTP 反代灰度配置)
 */
public class ProjectSaveReq {

    @NotBlank(message = "项目名称不能为空")
    private String name;

    private String description;

    @NotBlank(message = "本机工作目录 workDir 不能为空")
    private String workDir;

    private String gitRepoUrl;
    private String gitBranch;
    private String webhookSecret;

    @NotBlank(message = "构建步骤配置 stepsConfig 不能为空")
    private String stepsConfig;

    private String envType;
    private Boolean requireApproval;
    private String sandboxMode;
    private String dockerImage;
    private String dockerCpuLimit;
    private String dockerMemLimit;
    private String dockerNetwork;

    /** 真双端口进程部署与七层 HTTP 反代配置 */
    private Boolean deployEnabled;
    private String artifactPath;
    private String serviceArgs;
    private Integer stablePort;
    private Integer canaryPort;
    private String stableUrl;
    private String canaryUrl;
    private String healthCheckPath;
    private String canaryProbePath;
    private String rollbackCmd;

    private Boolean canaryEnabled;
    private Integer canaryWeight;
    private Double errorThresholdPct;
    private Integer minSampleSize;
    private Integer canaryObserveSeconds;
    private String stableVersion;
    private String canaryVersion;
    private Integer mockCanaryFaultRate;

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getWorkDir() { return workDir; }
    public void setWorkDir(String workDir) { this.workDir = workDir; }

    public String getGitRepoUrl() { return gitRepoUrl; }
    public void setGitRepoUrl(String gitRepoUrl) { this.gitRepoUrl = gitRepoUrl; }

    public String getGitBranch() { return gitBranch; }
    public void setGitBranch(String gitBranch) { this.gitBranch = gitBranch; }

    public String getWebhookSecret() { return webhookSecret; }
    public void setWebhookSecret(String webhookSecret) { this.webhookSecret = webhookSecret; }

    public String getStepsConfig() { return stepsConfig; }
    public void setStepsConfig(String stepsConfig) { this.stepsConfig = stepsConfig; }

    public String getEnvType() { return envType; }
    public void setEnvType(String envType) { this.envType = envType; }

    public Boolean getRequireApproval() { return requireApproval; }
    public void setRequireApproval(Boolean requireApproval) { this.requireApproval = requireApproval; }

    public String getSandboxMode() { return sandboxMode; }
    public void setSandboxMode(String sandboxMode) { this.sandboxMode = sandboxMode; }

    public String getDockerImage() { return dockerImage; }
    public void setDockerImage(String dockerImage) { this.dockerImage = dockerImage; }

    public String getDockerCpuLimit() { return dockerCpuLimit; }
    public void setDockerCpuLimit(String dockerCpuLimit) { this.dockerCpuLimit = dockerCpuLimit; }

    public String getDockerMemLimit() { return dockerMemLimit; }
    public void setDockerMemLimit(String dockerMemLimit) { this.dockerMemLimit = dockerMemLimit; }

    public String getDockerNetwork() { return dockerNetwork; }
    public void setDockerNetwork(String dockerNetwork) { this.dockerNetwork = dockerNetwork; }

    public Boolean getDeployEnabled() { return deployEnabled; }
    public void setDeployEnabled(Boolean deployEnabled) { this.deployEnabled = deployEnabled; }

    public String getArtifactPath() { return artifactPath; }
    public void setArtifactPath(String artifactPath) { this.artifactPath = artifactPath; }

    public String getServiceArgs() { return serviceArgs; }
    public void setServiceArgs(String serviceArgs) { this.serviceArgs = serviceArgs; }

    public Integer getStablePort() { return stablePort; }
    public void setStablePort(Integer stablePort) { this.stablePort = stablePort; }

    public Integer getCanaryPort() { return canaryPort; }
    public void setCanaryPort(Integer canaryPort) { this.canaryPort = canaryPort; }

    public String getStableUrl() { return stableUrl; }
    public void setStableUrl(String stableUrl) { this.stableUrl = stableUrl; }

    public String getCanaryUrl() { return canaryUrl; }
    public void setCanaryUrl(String canaryUrl) { this.canaryUrl = canaryUrl; }

    public String getHealthCheckPath() { return healthCheckPath; }
    public void setHealthCheckPath(String healthCheckPath) { this.healthCheckPath = healthCheckPath; }

    public String getCanaryProbePath() { return canaryProbePath; }
    public void setCanaryProbePath(String canaryProbePath) { this.canaryProbePath = canaryProbePath; }

    public String getRollbackCmd() { return rollbackCmd; }
    public void setRollbackCmd(String rollbackCmd) { this.rollbackCmd = rollbackCmd; }

    public Boolean getCanaryEnabled() { return canaryEnabled; }
    public void setCanaryEnabled(Boolean canaryEnabled) { this.canaryEnabled = canaryEnabled; }

    public Integer getCanaryWeight() { return canaryWeight; }
    public void setCanaryWeight(Integer canaryWeight) { this.canaryWeight = canaryWeight; }

    public Double getErrorThresholdPct() { return errorThresholdPct; }
    public void setErrorThresholdPct(Double errorThresholdPct) { this.errorThresholdPct = errorThresholdPct; }

    public Integer getMinSampleSize() { return minSampleSize; }
    public void setMinSampleSize(Integer minSampleSize) { this.minSampleSize = minSampleSize; }

    public Integer getCanaryObserveSeconds() { return canaryObserveSeconds; }
    public void setCanaryObserveSeconds(Integer canaryObserveSeconds) { this.canaryObserveSeconds = canaryObserveSeconds; }

    public String getStableVersion() { return stableVersion; }
    public void setStableVersion(String stableVersion) { this.stableVersion = stableVersion; }

    public String getCanaryVersion() { return canaryVersion; }
    public void setCanaryVersion(String canaryVersion) { this.canaryVersion = canaryVersion; }

    public Integer getMockCanaryFaultRate() { return mockCanaryFaultRate; }
    public void setMockCanaryFaultRate(Integer mockCanaryFaultRate) { this.mockCanaryFaultRate = mockCanaryFaultRate; }
}
