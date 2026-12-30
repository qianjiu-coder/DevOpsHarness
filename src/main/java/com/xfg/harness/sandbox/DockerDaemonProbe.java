package com.xfg.harness.sandbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Docker Daemon 运行态健康探针 (Week 2 容器沙箱隔离基础设施)
 *
 * 采用 15 秒轻量级内存缓存避免高频构建时重复 fork 探针子进程，同时支持前端手动强制刷新。
 */
@Component
public class DockerDaemonProbe {

    private static final Logger log = LoggerFactory.getLogger(DockerDaemonProbe.class);
    private static final long CACHE_TTL_MS = 15_000L;

    private volatile ProbeSnapshot cachedSnapshot;

    public static class ProbeSnapshot {
        private final boolean available;
        private final String serverVersion;
        private final String detail;
        private final long checkedAtEpochMs;

        public ProbeSnapshot(boolean available, String serverVersion, String detail, long checkedAtEpochMs) {
            this.available = available;
            this.serverVersion = serverVersion;
            this.detail = detail;
            this.checkedAtEpochMs = checkedAtEpochMs;
        }

        public boolean isAvailable() {
            return available;
        }

        public String getServerVersion() {
            return serverVersion;
        }

        public String getDetail() {
            return detail;
        }

        public long getCheckedAtEpochMs() {
            return checkedAtEpochMs;
        }
    }

    public ProbeSnapshot probe(boolean forceRefresh) {
        long now = System.currentTimeMillis();
        ProbeSnapshot current = this.cachedSnapshot;
        if (!forceRefresh && current != null && (now - current.getCheckedAtEpochMs()) < CACHE_TTL_MS) {
            return current;
        }
        ProbeSnapshot fresh = doProbe(now);
        this.cachedSnapshot = fresh;
        return fresh;
    }

    private ProbeSnapshot doProbe(long now) {
        try {
            ProcessBuilder pb = new ProcessBuilder(List.of("docker", "info", "--format", "{{.ServerVersion}}"));
            pb.redirectErrorStream(true);
            Process p = pb.start();
            StringBuilder sb = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line).append(" ");
                }
            }
            boolean finished = p.waitFor(3, TimeUnit.SECONDS);
            if (!finished) {
                p.destroyForcibly();
                return new ProbeSnapshot(false, null,
                        "Docker CLI 响应超时 (3s)，本机 Docker Desktop 可能处于挂起或未启动状态", now);
            }
            String out = sb.toString().trim();
            if (p.exitValue() == 0 && !out.isBlank() && !out.toLowerCase().contains("error")) {
                return new ProbeSnapshot(true, out, "Docker Engine 在线就绪 (v" + out + ")", now);
            }
            return new ProbeSnapshot(false, null,
                    "Docker Daemon 未运行: " + (out.isBlank() ? "exitCode=" + p.exitValue() : out), now);
        } catch (Exception e) {
            log.debug("本机未检测到 Docker CLI: {}", e.getMessage());
            return new ProbeSnapshot(false, null,
                    "本机未安装或未启动 Docker Engine（DOCKER_AUTO 模式支持输出容器编排规约并降级执行）", now);
        }
    }
}
