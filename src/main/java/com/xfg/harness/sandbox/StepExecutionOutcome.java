package com.xfg.harness.sandbox;

import com.xfg.harness.manager.CommandRunner;

/**
 * 步骤沙箱执行结果封装（在原始进程退出码/日志基础上补充实际隔离模式与容器命令审计快照）
 */
public class StepExecutionOutcome {

    private final CommandRunner.CommandResult commandResult;
    /** 实际生效模式: HOST / DOCKER / DOCKER_FALLBACK */
    private final String actualSandboxMode;
    private final String effectiveImage;
    private final String containerCmdSummary;

    public StepExecutionOutcome(CommandRunner.CommandResult commandResult,
                                String actualSandboxMode,
                                String effectiveImage,
                                String containerCmdSummary) {
        this.commandResult = commandResult;
        this.actualSandboxMode = actualSandboxMode;
        this.effectiveImage = effectiveImage;
        this.containerCmdSummary = containerCmdSummary;
    }

    public CommandRunner.CommandResult getCommandResult() {
        return commandResult;
    }

    public String getActualSandboxMode() {
        return actualSandboxMode;
    }

    public String getEffectiveImage() {
        return effectiveImage;
    }

    public String getContainerCmdSummary() {
        return containerCmdSummary;
    }
}
