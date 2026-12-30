package com.xfg.harness.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 新增或修改项目的请求参数 DTO (Week 2 向后兼容扩展环境、审批开关与 Docker 沙箱配额)
 */
public class ProjectSaveReq {

    @NotBlank(message = "项目名称不能为空")
    private String name;

    private String description;

    @NotBlank(message = "本机工作目录 workDir 不能为空")
    private String workDir;

    @NotBlank(message = "构建步骤配置 stepsConfig 不能为空")
    private String stepsConfig;

    /** 目标发布环境: DEV / STAGING / PROD (默认 DEV) */
    private String envType;

    /** 项目级强制人工审批开关 (默认 false) */
    private Boolean requireApproval;

    /** 沙箱隔离模式: HOST / DOCKER_AUTO / DOCKER (默认 HOST) */
    private String sandboxMode;

    /** 默认 Docker 镜像 (默认 maven:3.9.6-eclipse-temurin-17) */
    private String dockerImage;

    /** Docker CPU 核数限制 (默认 1.0) */
    private String dockerCpuLimit;

    /** Docker 内存上限 (默认 512m) */
    private String dockerMemLimit;

    /** Docker 网络隔离模式: bridge / none (默认 bridge) */
    private String dockerNetwork;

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
}
