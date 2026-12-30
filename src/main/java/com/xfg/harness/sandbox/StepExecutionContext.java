package com.xfg.harness.sandbox;

import java.io.File;

/**
 * 单步骤沙箱执行上下文 (封装运行标识、命令与容器资源配额参数)
 */
public class StepExecutionContext {

    private final Long runId;
    private final Integer stepOrder;
    private final String stepName;
    private final String command;
    private final File workDir;
    private final String envType;
    private final String requestedSandboxMode;
    private final String dockerImage;
    private final String cpuLimit;
    private final String memLimit;
    private final String networkMode;

    public StepExecutionContext(Long runId,
                                Integer stepOrder,
                                String stepName,
                                String command,
                                File workDir,
                                String envType,
                                String requestedSandboxMode,
                                String dockerImage,
                                String cpuLimit,
                                String memLimit,
                                String networkMode) {
        this.runId = runId;
        this.stepOrder = stepOrder;
        this.stepName = stepName;
        this.command = command;
        this.workDir = workDir;
        this.envType = envType;
        this.requestedSandboxMode = requestedSandboxMode;
        this.dockerImage = dockerImage;
        this.cpuLimit = cpuLimit;
        this.memLimit = memLimit;
        this.networkMode = networkMode;
    }

    public Long getRunId() {
        return runId;
    }

    public Integer getStepOrder() {
        return stepOrder;
    }

    public String getStepName() {
        return stepName;
    }

    public String getCommand() {
        return command;
    }

    public File getWorkDir() {
        return workDir;
    }

    public String getEnvType() {
        return envType;
    }

    public String getRequestedSandboxMode() {
        return requestedSandboxMode;
    }

    public String getDockerImage() {
        return dockerImage;
    }

    public String getCpuLimit() {
        return cpuLimit;
    }

    public String getMemLimit() {
        return memLimit;
    }

    public String getNetworkMode() {
        return networkMode;
    }
}
