package com.xfg.harness.manager;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * 本机子进程命令执行器 (Week 1 核心组件，Week 2 扩展环境变量隔离注入能力)
 *
 * 重点解决 Java ProcessBuilder 三个经典工程痛点：
 * 1. 缓冲区死锁：通过 redirectErrorStream(true) 合并标准输出与错误流，并用独立读取线程实时消费管道；
 * 2. 超时僵尸进程：通过 waitFor(timeout) 控制超时，超时后连同派生的全部子孙进程树 (descendants) 一并强杀；
 * 3. Windows 中文乱码：支持按配置字符集 (Windows 默认为 GBK) 解码控制台输出。
 */
@Component
public class CommandRunner {

    private static final Logger log = LoggerFactory.getLogger(CommandRunner.class);

    @Value("${harness.runner.step-timeout-seconds:300}")
    private long stepTimeoutSeconds;

    @Value("${harness.runner.console-charset:GBK}")
    private String consoleCharset;

    /**
     * 单次命令执行结果封装
     */
    public static class CommandResult {
        private final int exitCode;
        private final String output;
        private final boolean timedOut;

        public CommandResult(int exitCode, String output, boolean timedOut) {
            this.exitCode = exitCode;
            this.output = output;
            this.timedOut = timedOut;
        }

        public int getExitCode() {
            return exitCode;
        }

        public String getOutput() {
            return output;
        }

        public boolean isTimedOut() {
            return timedOut;
        }
    }

    public CommandResult execute(File workDir, String command, Consumer<String> onLine) throws Exception {
        return execute(workDir, command, Collections.emptyMap(), onLine);
    }

    /**
     * 在指定工作目录执行一条 Shell/CMD 命令，支持注入隔离环境变量
     */
    public CommandResult execute(File workDir,
                                 String command,
                                 Map<String, String> extraEnv,
                                 Consumer<String> onLine) throws Exception {
        boolean isWindows = System.getProperty("os.name").toLowerCase().contains("win");
        List<String> shellCmd = isWindows
                ? List.of("cmd.exe", "/c", command)
                : List.of("sh", "-c", command);

        ProcessBuilder pb = new ProcessBuilder(shellCmd);
        pb.directory(workDir);
        if (extraEnv != null && !extraEnv.isEmpty()) {
            pb.environment().putAll(extraEnv);
        }
        // 合并 stderr 到 stdout，避免错误流缓冲区满导致子进程死锁
        pb.redirectErrorStream(true);

        Charset charset = resolveCharset(isWindows);
        return runProcessWithTimeout(pb, charset, stepTimeoutSeconds, onLine, null);
    }

    /**
     * 通用受控进程启动与超时治理模板（供宿主机模式与 Docker 容器执行器复用）
     *
     * @param onTimeoutExtraCleanup 超时发生时的额外钩子（例如 Docker 模式下主动执行 docker rm -f 强杀后台孤儿容器）
     */
    public CommandResult runProcessWithTimeout(ProcessBuilder pb,
                                               Charset charset,
                                               long timeoutSeconds,
                                               Consumer<String> onLine,
                                               Runnable onTimeoutExtraCleanup) throws Exception {
        Process process = pb.start();
        StringBuilder fullLog = new StringBuilder();

        Thread readerThread = new Thread(() -> {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), charset))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    fullLog.append(line).append("\n");
                    if (onLine != null) {
                        onLine.accept(line);
                    }
                }
            } catch (Exception e) {
                log.debug("命令输出流读取结束: {}", e.getMessage());
            }
        }, "cmd-output-reader");
        readerThread.setDaemon(true);
        readerThread.start();

        long effectiveTimeout = timeoutSeconds > 0 ? timeoutSeconds : stepTimeoutSeconds;
        boolean finished = process.waitFor(effectiveTimeout, TimeUnit.SECONDS);
        if (!finished) {
            if (onTimeoutExtraCleanup != null) {
                try {
                    onTimeoutExtraCleanup.run();
                } catch (Exception ex) {
                    log.warn("执行超时附加清理钩子异常", ex);
                }
            }
            killProcessTree(process);
            readerThread.join(2000L);
            String timeoutNotice = "\n[HARNESS_TIMEOUT] 步骤执行超过最大限制 (" + effectiveTimeout + " 秒)，已强制终止进程树与关联沙箱！\n";
            fullLog.append(timeoutNotice);
            if (onLine != null) {
                onLine.accept(timeoutNotice.trim());
            }
            return new CommandResult(-1, fullLog.toString(), true);
        }

        readerThread.join(3000L);
        return new CommandResult(process.exitValue(), fullLog.toString(), false);
    }

    public long getStepTimeoutSeconds() {
        return stepTimeoutSeconds;
    }

    private void killProcessTree(Process process) {
        try {
            process.descendants().forEach(handle -> {
                try {
                    handle.destroyForcibly();
                } catch (Exception ignored) {
                }
            });
            process.destroyForcibly();
        } catch (Exception e) {
            log.warn("清理超时子进程树异常", e);
        }
    }

    private Charset resolveCharset(boolean isWindows) {
        try {
            if (consoleCharset != null && !consoleCharset.isBlank()) {
                return Charset.forName(consoleCharset.trim());
            }
        } catch (Exception ignored) {
        }
        return isWindows ? Charset.forName("GBK") : Charset.forName("UTF-8");
    }
}
