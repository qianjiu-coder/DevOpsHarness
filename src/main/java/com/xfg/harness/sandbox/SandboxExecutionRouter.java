package com.xfg.harness.sandbox;

import com.xfg.harness.common.SandboxMode;
import com.xfg.harness.manager.CommandRunner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.function.Consumer;

/**
 * 步骤沙箱隔离路由器 (策略模式上下文 · 统一协调 HOST / DOCKER / DOCKER_AUTO)
 */
@Component
public class SandboxExecutionRouter {

    private static final Logger log = LoggerFactory.getLogger(SandboxExecutionRouter.class);

    private final DockerDaemonProbe dockerDaemonProbe;
    private final DockerCommandBuilder dockerCommandBuilder;
    private final HostExecutionStrategy hostExecutionStrategy;
    private final DockerContainerExecutionStrategy dockerExecutionStrategy;

    public SandboxExecutionRouter(DockerDaemonProbe dockerDaemonProbe,
                                  DockerCommandBuilder dockerCommandBuilder,
                                  HostExecutionStrategy hostExecutionStrategy,
                                  DockerContainerExecutionStrategy dockerExecutionStrategy) {
        this.dockerDaemonProbe = dockerDaemonProbe;
        this.dockerCommandBuilder = dockerCommandBuilder;
        this.hostExecutionStrategy = hostExecutionStrategy;
        this.dockerExecutionStrategy = dockerExecutionStrategy;
    }

    public StepExecutionOutcome execute(StepExecutionContext context, Consumer<String> onLine) throws Exception {
        String mode = SandboxMode.normalize(context.getRequestedSandboxMode());

        if (SandboxMode.HOST.equals(mode)) {
            return hostExecutionStrategy.execute(context, onLine);
        }

        // 只要请求了 DOCKER 或 DOCKER_AUTO，首先执行严格的镜像名、配额与防目录逃逸编译校验
        DockerCommandBuilder.DockerCommandSpec spec = dockerCommandBuilder.build(context);
        DockerDaemonProbe.ProbeSnapshot probe = dockerDaemonProbe.probe(false);

        if (probe.isAvailable()) {
            return dockerExecutionStrategy.execute(context, onLine);
        }

        // 本机 Docker Daemon 未就绪时的分级治理：
        if (SandboxMode.DOCKER.equals(mode)) {
            String errMsg = "[DOCKER-SANDBOX] [严格隔离阻断] 当前步骤要求强制容器隔离 (DOCKER)，但本机 Docker Engine 不可用: "
                    + probe.getDetail();
            if (onLine != null) {
                onLine.accept(errMsg);
            }
            return new StepExecutionOutcome(
                    new CommandRunner.CommandResult(-2, errMsg, false),
                    SandboxMode.DOCKER,
                    spec.getImage(),
                    spec.getDisplayCommand()
            );
        }

        // DOCKER_AUTO 模式：打印已编译通过的完整受控容器编排指令快照，并平滑降级至独立临时工作区子进程沙箱
        String notice1 = "[DOCKER-SANDBOX] 容器隔离编排规约已生成并通过安全校验: " + spec.getDisplayCommand();
        String notice2 = "[DOCKER-SANDBOX] 探针检测本机未启动 Docker Daemon，已按 DOCKER_AUTO 策略切换至受限工作区隔离沙箱 (DOCKER_FALLBACK) 执行";
        log.info("runId={}, step={} -> {}", context.getRunId(), context.getStepOrder(), notice2);

        StringBuilder prefixLog = new StringBuilder();
        prefixLog.append(notice1).append("\n").append(notice2).append("\n");
        if (onLine != null) {
            onLine.accept(notice1);
            onLine.accept(notice2);
        }

        StepExecutionOutcome fallbackOutcome = hostExecutionStrategy.executeWithAuditMode(
                context,
                SandboxMode.DOCKER_FALLBACK,
                spec.getImage(),
                spec.getDisplayCommand(),
                onLine
        );
        CommandRunner.CommandResult raw = fallbackOutcome.getCommandResult();
        CommandRunner.CommandResult merged = new CommandRunner.CommandResult(
                raw.getExitCode(),
                prefixLog + raw.getOutput(),
                raw.isTimedOut()
        );
        return new StepExecutionOutcome(
                merged,
                SandboxMode.DOCKER_FALLBACK,
                spec.getImage(),
                spec.getDisplayCommand()
        );
    }
}
