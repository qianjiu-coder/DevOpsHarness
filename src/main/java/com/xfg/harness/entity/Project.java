package com.xfg.harness.entity;

import java.time.LocalDateTime;

/**
 * 对应数据库表: t_project (交付项目配置表 · Week 2 扩展环境策略与 Docker 容器配额)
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
    /** 默认 Docker 构建镜像，如 maven:3.9.6-eclipse-temurin-17 */
    private String dockerImage;
    /** 容器 CPU 上限，如 1.0 */
    private String dockerCpuLimit;
    /** 容器内存上限，如 512m */
    private String dockerMemLimit;
    /** 容器网络隔离模式: bridge / none */
    private String dockerNetwork;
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
