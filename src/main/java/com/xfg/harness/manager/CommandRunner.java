package com.xfg.harness.manager;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * 本机子进程命令执行器 (Day 3 核心底层组件)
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

    /**
     * 在指定工作目录执行一条 Shell/CMD 命令
     *
     * @param workDir 工作目录
     * @param command 要执行的命令字符串，例如 "mvn test-compile"
     * @param onLine  每读到一行控制台输出时的实时回调 (Day 4 将直接用于 SSE 实时推流)
     */
    public CommandResult execute(File workDir, String command, Consumer<String> onLine) throws Exception {
        boolean isWindows = System.getProperty("os.name").toLowerCase().contains("win");
        List<String> shellCmd = isWindows
                ? List.of("cmd.exe", "/c", command)
                : List.of("sh", "-c", command);

        ProcessBuilder pb = new ProcessBuilder(shellCmd);
        pb.directory(workDir);
        // 合并 stderr 到 stdout，避免错误流缓冲区满导致子进程死锁
        pb.redirectErrorStream(true);

        Charset charset = resolveCharset(isWindows);
        Process process = pb.start();
        StringBuilder fullLog = new StringBuilder();

        // 启动独立守护线程实时抽干输出管道，防止阻塞主控线程的超时计时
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

        boolean finished = process.waitFor(stepTimeoutSeconds, TimeUnit.SECONDS);
        if (!finished) {
            // 超时未结束：先强杀所有子孙进程（如 cmd 拉起的 java/mvn 子进程），再杀父进程
            killProcessTree(process);
            readerThread.join(2000L);
            String timeoutNotice = "\n[HARNESS_TIMEOUT] 步骤执行超过最大限制 (" + stepTimeoutSeconds + " 秒)，已强制终止进程树！\n";
            fullLog.append(timeoutNotice);
            if (onLine != null) {
                onLine.accept(timeoutNotice.trim());
            }
            return new CommandResult(-1, fullLog.toString(), true);
        }

        // 等待输出流最后几行完全读完
        readerThread.join(3000L);
        return new CommandResult(process.exitValue(), fullLog.toString(), false);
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
