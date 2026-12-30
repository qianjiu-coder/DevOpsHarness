package com.xfg.harness.sandbox;

import com.xfg.harness.common.SandboxMode;
import com.xfg.harness.manager.CommandRunner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Docker 容器沙箱隔离执行策略 (Week 2 核心亮点)
 *
 * 重点解决容器化 CI 执行的两个工程痛点：
 * 1. Cgroups 硬隔离：基于 DockerCommandBuilder 注入 --cpus / --memory / --pids-limit / --network / no-new-privileges；
 * 2. 超时防孤儿容器逃逸：一旦构建超时，若仅强杀宿主机 docker CLI 客户端进程，Docker Daemon 中的容器仍会继续后台运行耗尽资源；
 *    因此超时钩子会主动调用 `docker rm -f <containerName>` 彻底销毁后台沙箱容器！
 */
@Component
public class DockerContainerExecutionStrategy implements StepExecutionStrategy {

    private static final Logger log = LoggerFactory.getLogger(DockerContainerExecutionStrategy.class);

    private final DockerCommandBuilder dockerCommandBuilder;
    private final CommandRunner commandRunner;

    public DockerContainerExecutionStrategy(DockerCommandBuilder dockerCommandBuilder,
                                            CommandRunner commandRunner) {
        this.dockerCommandBuilder = dockerCommandBuilder;
        this.commandRunner = commandRunner;
    }

    @Override
    public StepExecutionOutcome execute(StepExecutionContext context, Consumer<String> onLine) throws Exception {
        DockerCommandBuilder.DockerCommandSpec spec = dockerCommandBuilder.build(context);

        emitLine(onLine, String.format(
                "[DOCKER-SANDBOX] 启动隔离容器沙箱: name=%s | image=%s | cpus=%s | memory=%s | net=%s",
                spec.getContainerName(), spec.getImage(),
                context.getCpuLimit(), context.getMemLimit(), context.getNetworkMode()));
        emitLine(onLine, "[DOCKER-SANDBOX] 容器执行规约: " + spec.getDisplayCommand());

        ProcessBuilder pb = new ProcessBuilder(spec.getCommandArgs());
        pb.directory(context.getWorkDir());
        pb.redirectErrorStream(true);

        // Linux 容器内进程输出统一采用 UTF-8 解码，并在超时钩子中强制执行 docker rm -f 回收后台容器
        CommandRunner.CommandResult result = commandRunner.runProcessWithTimeout(
                pb,
                StandardCharsets.UTF_8,
                commandRunner.getStepTimeoutSeconds(),
                onLine,
                () -> forceRemoveOrphanContainer(spec.getContainerName(), onLine)
        );

        if (result.getExitCode() == 137) {
            emitLine(onLine, "[DOCKER-SANDBOX] 检测到容器退出码 137 (SIGKILL / OOMKilled)：容器内存可能触达 --memory="
                    + context.getMemLimit() + " 硬上限被内核 Cgroup 强制终止！");
        }

        return new StepExecutionOutcome(
                result,
                SandboxMode.DOCKER,
                spec.getImage(),
                spec.getDisplayCommand()
        );
    }

    private void forceRemoveOrphanContainer(String containerName, Consumer<String> onLine) {
        log.warn("[容器超时回收] 正在强制销毁超时沙箱容器: {}", containerName);
        emitLine(onLine, "[DOCKER-SANDBOX] 步骤超时，正在执行 docker rm -f " + containerName + " 强制销毁后台沙箱容器...");
        try {
            Process p = new ProcessBuilder(List.of("docker", "rm", "-f", containerName))
                    .redirectErrorStream(true)
                    .start();
            if (!p.waitFor(10, TimeUnit.SECONDS)) {
                p.destroyForcibly();
            }
        } catch (Exception e) {
            log.warn("[容器超时回收异常] container={}: {}", containerName, e.getMessage());
        }
    }

    private void emitLine(Consumer<String> onLine, String msg) {
        if (onLine != null) {
            onLine.accept(msg);
        }
    }
}
