package com.xfg.harness.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * 对应 t_project.steps_config JSON 数组中的单个步骤结构
 * 100% 向后兼容 Week 1 格式: {"name": "检查JDK版本", "cmd": "java -version"}
 * Week 2 支持步骤级细粒度扩展:
 * {"name": "生产发布", "cmd": "./deploy.sh", "requireApproval": true, "sandboxMode": "DOCKER_AUTO", "dockerImage": "alpine:3.19"}
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class StepConfigItem {

    private String name;
    private String cmd;
    /** 执行该步骤前是否挂起等待人工审批 */
    private Boolean requireApproval;
    /** 步骤级隔离模式覆盖 (为空则继承 Project.sandboxMode) */
    private String sandboxMode;
    /** 步骤级 Docker 镜像覆盖 (为空则继承 Project.dockerImage) */
    private String dockerImage;
    /** 步骤级容器网络覆盖: bridge / none (为空则继承 Project.dockerNetwork) */
    private String networkMode;

    public StepConfigItem() {
    }

    public StepConfigItem(String name, String cmd) {
        this.name = name;
        this.cmd = cmd;
    }

    public StepConfigItem(String name, String cmd, Boolean requireApproval) {
        this.name = name;
        this.cmd = cmd;
        this.requireApproval = requireApproval;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getCmd() {
        return cmd;
    }

    public void setCmd(String cmd) {
        this.cmd = cmd;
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

    public String getNetworkMode() {
        return networkMode;
    }

    public void setNetworkMode(String networkMode) {
        this.networkMode = networkMode;
    }
}
