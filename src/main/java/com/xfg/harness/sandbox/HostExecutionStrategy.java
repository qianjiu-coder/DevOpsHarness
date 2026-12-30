package com.xfg.harness.sandbox;

import com.xfg.harness.common.SandboxMode;
import com.xfg.harness.manager.CommandRunner;
import org.springframework.stereotype.Component;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * 宿主机受限工作区子进程执行策略 (兼容 Week 1，同时为每次运行分配独立临时目录并在步后自动清理)
 */
@Component
public class HostExecutionStrategy implements StepExecutionStrategy {

    private final CommandRunner commandRunner;

    public HostExecutionStrategy(CommandRunner commandRunner) {
        this.commandRunner = commandRunner;
    }

    @Override
    public StepExecutionOutcome execute(StepExecutionContext context, Consumer<String> onLine) throws Exception {
        return executeWithAuditMode(context, SandboxMode.HOST, null, null, onLine);
    }

    public StepExecutionOutcome executeWithAuditMode(StepExecutionContext context,
                                                     String recordedMode,
                                                     String recordedImage,
                                                     String recordedContainerCmd,
                                                     Consumer<String> onLine) throws Exception {
        File isolatedTmpDir = new File(context.getWorkDir(),
                ".harness-tmp/run-" + context.getRunId() + "-step-" + context.getStepOrder());
        if (!isolatedTmpDir.exists()) {
            isolatedTmpDir.mkdirs();
        }

        Map<String, String> env = new LinkedHashMap<>();
        env.put("HARNESS_RUN_ID", String.valueOf(context.getRunId()));
        env.put("HARNESS_STEP_ORDER", String.valueOf(context.getStepOrder()));
        env.put("HARNESS_ENV", context.getEnvType() != null ? context.getEnvType() : "DEV");
        env.put("HARNESS_SANDBOX_MODE", recordedMode);
        env.put("TMP", isolatedTmpDir.getAbsolutePath());
        env.put("TEMP", isolatedTmpDir.getAbsolutePath());

        try {
            CommandRunner.CommandResult result =
                    commandRunner.execute(context.getWorkDir(), context.getCommand(), env, onLine);
            return new StepExecutionOutcome(result, recordedMode, recordedImage, recordedContainerCmd);
        } finally {
            cleanupTempDirectoryQuietly(isolatedTmpDir.toPath());
        }
    }

    private void cleanupTempDirectoryQuietly(Path dir) {
        try {
            if (Files.exists(dir)) {
                try (Stream<Path> walk = Files.walk(dir)) {
                    walk.sorted(Comparator.reverseOrder())
                            .forEach(p -> {
                                try {
                                    Files.deleteIfExists(p);
                                } catch (Exception ignored) {
                                }
                            });
                }
            }
            Path parent = dir.getParent();
            if (parent != null && Files.exists(parent) && Files.isDirectory(parent)) {
                try (Stream<Path> entries = Files.list(parent)) {
                    if (entries.findAny().isEmpty()) {
                        Files.deleteIfExists(parent);
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }
}
