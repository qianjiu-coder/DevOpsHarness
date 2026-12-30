package com.xfg.harness.deploy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xfg.harness.common.CanaryStatus;
import com.xfg.harness.entity.Project;
import com.xfg.harness.manager.CommandRunner;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * 真实双端口服务进程部署、存活探针与回滚杀进程监管器 (Step 3 核心基础设施)
 *
 * 解决四大真实生产工程痛点：
 * 1. Windows Jar 文件锁隔离：启动进程前将 target/*.jar 归档拷贝至独立 `.harness-artifacts/project-{id}/` 目录再执行 `java -jar`，
 *    确保运行中的服务绝不锁死构建工作区，下一次 `mvn clean package` 随时可无阻碍重编！
 * 2. 真实 TCP/HTTP 存活探针：拉起子进程后持续轮询真实 `GET {url}/health`，若进程启动即崩溃 (isAlive()==false) 则毫秒级短路报错并提取崩溃日志；
 * 3. 回滚真杀故障进程：灰度回滚时通过 JDK 17 `ProcessHandle` 递归强杀故障金丝雀进程树 (释放端口与内存) 并校验端口已关闭；
 * 4. 零停机滚动转正：金丝雀验收通过后，在网关 100% 流量由金丝雀承接期间将基线端口滚动升级至新版本 Jar 并通过 `/health` 校验，最后优雅下线临时金丝雀进程。
 */
@Component
public class ServiceInstanceManager {

    private static final Logger log = LoggerFactory.getLogger(ServiceInstanceManager.class);

    @Value("${harness.deploy.readiness-timeout-seconds:18}")
    private int readinessTimeoutSeconds = 18;

    @Value("${harness.deploy.artifacts-root:.harness-artifacts}")
    private String artifactsRootDir = ".harness-artifacts";

    public static class ManagedProcess {
        private final Long projectId;
        private final String slot;
        private final Process process;
        private final long pid;
        private final int port;
        private final String baseUrl;
        private final String version;
        private final Path stagedJarPath;
        private final Path logFilePath;

        public ManagedProcess(Long projectId,
                              String slot,
                              Process process,
                              long pid,
                              int port,
                              String baseUrl,
                              String version,
                              Path stagedJarPath,
                              Path logFilePath) {
            this.projectId = projectId;
            this.slot = slot;
            this.process = process;
            this.pid = pid;
            this.port = port;
            this.baseUrl = baseUrl;
            this.version = version;
            this.stagedJarPath = stagedJarPath;
            this.logFilePath = logFilePath;
        }

        public Long getProjectId() { return projectId; }
        public String getSlot() { return slot; }
        public Process getProcess() { return process; }
        public long getPid() { return pid; }
        public int getPort() { return port; }
        public String getBaseUrl() { return baseUrl; }
        public String getVersion() { return version; }
        public Path getStagedJarPath() { return stagedJarPath; }
        public Path getLogFilePath() { return logFilePath; }
    }

    /** key: "{projectId}:STABLE" 或 "{projectId}:CANARY" */
    private final Map<String, ManagedProcess> managedProcesses = new ConcurrentHashMap<>();

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final CommandRunner commandRunner;

    public ServiceInstanceManager(ObjectMapper objectMapper, CommandRunner commandRunner) {
        this.objectMapper = objectMapper;
        this.commandRunner = commandRunner;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(1500))
                .build();
    }

    /**
     * 确保线上 STABLE 基线实例在线运行：
     * - 若 `{stableUrl}{healthCheckPath}` 已返回 200 UP（无论是平台之前拉起的还是外部独立部署的），直接复用，绝不中断线上基线；
     * - 若基线尚未启动，则优先使用已归档的基线 Jar（首次发布则使用当前构建产物 Jar，且不附带实验性故障参数）拉起基线进程并等待就绪。
     */
    public InstanceStatusSnapshot ensureBaselineRunning(Project project,
                                                        Consumer<String> onLine) throws Exception {
        InstanceStatusSnapshot current = probeInstance(project, CanaryStatus.TARGET_STABLE);
        if (current.isAlive()) {
            emit(onLine, String.format("[DEPLOY-BASELINE] 线上基线实例在线健康: url=%s | version=%s | pid=%s | 探针=%dms",
                    current.getBaseUrl(),
                    current.getVersion() != null ? current.getVersion() : project.getStableVersion(),
                    current.getPid() != null ? current.getPid() : "external",
                    current.getProbeLatencyMs()));
            return current;
        }

        Path stableArchiveJar = resolveArchivedStableJar(project.getId());
        File sourceJar;
        if (Files.exists(stableArchiveJar)) {
            sourceJar = stableArchiveJar.toFile();
        } else {
            sourceJar = resolveBuiltArtifactFile(project);
            // 首次冷启动：同步归档一份干净基线包
            Files.createDirectories(stableArchiveJar.getParent());
            Files.copy(sourceJar.toPath(), stableArchiveJar, StandardCopyOption.REPLACE_EXISTING);
        }

        int stablePort = project.getStablePort() != null ? project.getStablePort() : 9081;
        String stableUrl = resolveBaseUrl(project.getStableUrl(), stablePort);
        String stableVer = project.getStableVersion() != null ? project.getStableVersion() : "v1.0.0";

        emit(onLine, String.format("[DEPLOY-BASELINE] 检测到基线端口 :%d 未运行，正在冷启动稳定基线实例 (%s)...",
                stablePort, stableVer));

        // 基线冷启动不注入候选实验性 serviceArgs，确保基线稳定可靠
        ManagedProcess started = spawnAndAwaitHealthy(
                project, CanaryStatus.TARGET_STABLE, 0L, sourceJar.toPath(),
                stablePort, stableUrl, stableVer, "", onLine);

        InstanceStatusSnapshot ready = probeInstance(project, CanaryStatus.TARGET_STABLE);
        if (ready.getPid() == null) {
            ready.setPid(started.getPid());
        }
        return ready;
    }

    /**
     * 部署并拉起金丝雀新版本真实 OS 进程 (默认端口 9082)，轮询真实 HTTP /health 直至就绪
     */
    public InstanceStatusSnapshot deployCanaryInstance(Long runId,
                                                       Project project,
                                                       Consumer<String> onLine) throws Exception {
        File builtJar = resolveBuiltArtifactFile(project);
        int canaryPort = project.getCanaryPort() != null ? project.getCanaryPort() : 9082;
        String canaryUrl = resolveBaseUrl(project.getCanaryUrl(), canaryPort);
        String canaryVer = (project.getCanaryVersion() != null && !project.getCanaryVersion().isBlank())
                ? project.getCanaryVersion().trim()
                : ("v1.1." + runId);
        String extraArgs = project.getServiceArgs() != null ? project.getServiceArgs().trim() : "";

        // 若上一次有残留的金丝雀受管进程，先干净终止释放端口
        stopManagedSlotQuietly(project.getId(), CanaryStatus.TARGET_CANARY, onLine);

        ManagedProcess proc = spawnAndAwaitHealthy(
                project, CanaryStatus.TARGET_CANARY, runId, builtJar.toPath(),
                canaryPort, canaryUrl, canaryVer, extraArgs, onLine);

        InstanceStatusSnapshot snap = probeInstance(project, CanaryStatus.TARGET_CANARY);
        if (snap.getPid() == null) {
            snap.setPid(proc.getPid());
        }
        return snap;
    }

    /**
     * 仅执行直接滚动部署（当项目开启了 deployEnabled=true 但未开启 canaryEnabled 灰度分流时，直接滚动更新基线端口）
     */
    public InstanceStatusSnapshot deployDirectToBaseline(Long runId,
                                                         Project project,
                                                         Consumer<String> onLine) throws Exception {
        File builtJar = resolveBuiltArtifactFile(project);
        Path stableArchiveJar = resolveArchivedStableJar(project.getId());
        Files.createDirectories(stableArchiveJar.getParent());
        Files.copy(builtJar.toPath(), stableArchiveJar, StandardCopyOption.REPLACE_EXISTING);

        int stablePort = project.getStablePort() != null ? project.getStablePort() : 9081;
        String stableUrl = resolveBaseUrl(project.getStableUrl(), stablePort);
        String targetVer = (project.getCanaryVersion() != null && !project.getCanaryVersion().isBlank())
                ? project.getCanaryVersion().trim()
                : (project.getStableVersion() != null ? project.getStableVersion() : "v1.0.0");
        String extraArgs = project.getServiceArgs() != null ? project.getServiceArgs().trim() : "";

        stopManagedSlotQuietly(project.getId(), CanaryStatus.TARGET_STABLE, onLine);
        spawnAndAwaitHealthy(project, CanaryStatus.TARGET_STABLE, runId, stableArchiveJar,
                stablePort, stableUrl, targetVer, extraArgs, onLine);
        return probeInstance(project, CanaryStatus.TARGET_STABLE);
    }

    /**
     * 真实回滚动作：递归强杀故障的金丝雀 OS 进程（释放 9082 端口与内存），执行可选 rollbackCmd，并核验基线 9081 存活
     */
    public void rollbackAndKillCanary(Project project, Long runId, Consumer<String> onLine) {
        String key = slotKey(project.getId(), CanaryStatus.TARGET_CANARY);
        ManagedProcess canaryProc = managedProcesses.remove(key);

        if (canaryProc != null) {
            long pid = canaryProc.getPid();
            int port = canaryProc.getPort();
            killOsProcessTree(canaryProc.getProcess(), pid);
            deleteFileQuietly(canaryProc.getStagedJarPath());
            emit(onLine, String.format(
                    "🛑 [DEPLOY-ROLLBACK] 已强制终止故障金丝雀服务进程: PID=%d | 释放端口=:%d | 版本=%s",
                    pid, port, canaryProc.getVersion()));
        } else {
            emit(onLine, "[DEPLOY-ROLLBACK] 当前无受管金丝雀子进程句柄（外部上游实例已完成网关 0% 流量隔离）");
        }

        // 若项目配置了自定义回滚补偿脚本，一并执行
        if (project.getRollbackCmd() != null && !project.getRollbackCmd().isBlank()) {
            File workDir = new File(project.getWorkDir());
            if (workDir.exists() && workDir.isDirectory()) {
                try {
                    emit(onLine, "[DEPLOY-ROLLBACK] 正在执行自定义回滚补偿脚本: " + project.getRollbackCmd());
                    commandRunner.execute(workDir, project.getRollbackCmd(), onLine);
                } catch (Exception e) {
                    log.warn("执行自定义回滚脚本异常: {}", e.getMessage());
                }
            }
        }

        InstanceStatusSnapshot canaryAfter = probeInstance(project, CanaryStatus.TARGET_CANARY);
        InstanceStatusSnapshot stableAfter = probeInstance(project, CanaryStatus.TARGET_STABLE);
        emit(onLine, String.format(
                "🔍 [DEPLOY-ROLLBACK] 进程拓扑核验: 基线实例(%s)=%s (PID=%s) | 故障金丝雀(%s)=%s",
                stableAfter.getBaseUrl(), stableAfter.isAlive() ? "200 UP" : "DOWN",
                stableAfter.getPid() != null ? stableAfter.getPid() : "-",
                canaryAfter.getBaseUrl(), canaryAfter.isAlive() ? "STILL_UP" : "TERMINATED (端口已关闭)"));
    }

    /**
     * 零停机滚动转正交接：
     * 此时网关已将 100% 实时流量指向健康的金丝雀实例 (:9082)；
     * 1) 将验证通过的金丝雀 Jar 正式归档为新的稳定基线包；
     * 2) 重启基线端口 (:9081) 加载新版本并通过真实 HTTP `/health` 校验；
     * 3) 优雅下线临时金丝雀实例 (:9082) 回收端口，供下次灰度发布复用。
     */
    public InstanceStatusSnapshot promoteCanaryToBaseline(Project project,
                                                          Long runId,
                                                          Consumer<String> onLine) throws Exception {
        String canaryKey = slotKey(project.getId(), CanaryStatus.TARGET_CANARY);
        ManagedProcess canaryProc = managedProcesses.get(canaryKey);
        if (canaryProc == null || !Files.exists(canaryProc.getStagedJarPath())) {
            // 若是外部非受管上游实例，仅返回当前探针快照
            emit(onLine, "[DEPLOY-PROMOTE] 当前为外部独立上游实例，已完成网关版本基线切换");
            return probeInstance(project, CanaryStatus.TARGET_CANARY);
        }

        Path promotedStableJar = resolveArchivedStableJar(project.getId());
        Files.createDirectories(promotedStableJar.getParent());
        Files.copy(canaryProc.getStagedJarPath(), promotedStableJar, StandardCopyOption.REPLACE_EXISTING);

        int stablePort = project.getStablePort() != null ? project.getStablePort() : 9081;
        String stableUrl = resolveBaseUrl(project.getStableUrl(), stablePort);
        String newBaselineVersion = canaryProc.getVersion();
        String extraArgs = project.getServiceArgs() != null ? project.getServiceArgs().trim() : "";

        emit(onLine, String.format(
                "🔄 [DEPLOY-PROMOTE] 正在执行零停机滚动交接：由金丝雀 :%d 承接流量，滚动升级基线端口 :%d -> [%s]...",
                canaryProc.getPort(), stablePort, newBaselineVersion));

        stopManagedSlotQuietly(project.getId(), CanaryStatus.TARGET_STABLE, null);
        ManagedProcess newStable = spawnAndAwaitHealthy(
                project, CanaryStatus.TARGET_STABLE, runId, promotedStableJar,
                stablePort, stableUrl, newBaselineVersion, extraArgs, onLine);

        // 新基线 :9081 已完全就绪 (200 UP)，安全下线回收临时金丝雀 :9082 进程
        stopManagedSlotQuietly(project.getId(), CanaryStatus.TARGET_CANARY, null);
        emit(onLine, String.format(
                "✅ [DEPLOY-PROMOTE] 零停机交接完成：新基线 :%d 已就绪 (PID=%d, version=%s)，临时金丝雀 :%d 已优雅下线回收！",
                stablePort, newStable.getPid(), newBaselineVersion, canaryProc.getPort()));

        return probeInstance(project, CanaryStatus.TARGET_STABLE);
    }

    /**
     * 对项目的 STABLE 或 CANARY 地址发起真实 HTTP 健康检查请求并解析真实进程 PID 与版本号
     */
    public InstanceStatusSnapshot probeInstance(Project project, String slot) {
        boolean isCanary = CanaryStatus.TARGET_CANARY.equalsIgnoreCase(slot);
        int port = isCanary
                ? (project.getCanaryPort() != null ? project.getCanaryPort() : 9082)
                : (project.getStablePort() != null ? project.getStablePort() : 9081);
        String baseUrl = isCanary
                ? resolveBaseUrl(project.getCanaryUrl(), port)
                : resolveBaseUrl(project.getStableUrl(), port);
        String healthPath = (project.getHealthCheckPath() != null && !project.getHealthCheckPath().isBlank())
                ? project.getHealthCheckPath().trim() : "/health";
        if (!healthPath.startsWith("/")) {
            healthPath = "/" + healthPath;
        }

        ManagedProcess managed = managedProcesses.get(slotKey(project.getId(), isCanary ? CanaryStatus.TARGET_CANARY : CanaryStatus.TARGET_STABLE));
        boolean managedAlive = managed != null && managed.getProcess().isAlive();

        InstanceStatusSnapshot snap = new InstanceStatusSnapshot();
        snap.setSlot(isCanary ? CanaryStatus.TARGET_CANARY : CanaryStatus.TARGET_STABLE);
        snap.setBaseUrl(baseUrl);
        snap.setPort(port);
        snap.setManagedByHarness(managedAlive);
        if (managedAlive) {
            snap.setPid(managed.getPid());
            snap.setVersion(managed.getVersion());
        }

        long startNs = System.nanoTime();
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + healthPath))
                    .timeout(Duration.ofMillis(1500))
                    .GET()
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            long costMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs);

            snap.setHealthHttpStatus(resp.statusCode());
            snap.setProbeLatencyMs(Math.max(1L, costMs));
            boolean ok = resp.statusCode() >= 200 && resp.statusCode() < 300;
            snap.setAlive(ok);

            if (resp.body() != null && resp.body().trim().startsWith("{")) {
                try {
                    JsonNode json = objectMapper.readTree(resp.body());
                    if (json.hasNonNull("pid")) {
                        snap.setPid(json.get("pid").asLong());
                    }
                    if (json.hasNonNull("version")) {
                        snap.setVersion(json.get("version").asText());
                    }
                } catch (Exception ignored) {
                }
            }
            snap.setDetail(ok ? ("HTTP " + resp.statusCode() + " UP") : ("HTTP " + resp.statusCode()));
        } catch (Exception e) {
            snap.setAlive(false);
            snap.setHealthHttpStatus(0);
            snap.setProbeLatencyMs(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs));
            snap.setDetail("未监听或连接拒绝 (" + e.getClass().getSimpleName() + ")");
        }
        return snap;
    }

    public Map<String, InstanceStatusSnapshot> inspectProjectTopology(Project project) {
        Map<String, InstanceStatusSnapshot> map = new LinkedHashMap<>();
        map.put("stable", probeInstance(project, CanaryStatus.TARGET_STABLE));
        map.put("canary", probeInstance(project, CanaryStatus.TARGET_CANARY));
        return map;
    }

    public void stopManagedSlotQuietly(Long projectId, String slot, Consumer<String> onLine) {
        ManagedProcess existing = managedProcesses.remove(slotKey(projectId, slot));
        if (existing != null) {
            killOsProcessTree(existing.getProcess(), existing.getPid());
            if (CanaryStatus.TARGET_CANARY.equals(slot)) {
                deleteFileQuietly(existing.getStagedJarPath());
            }
            emit(onLine, String.format("[DEPLOY-SUPERVISOR] 已停止旧 %s 实例进程 (PID=%d, port=:%d)",
                    slot, existing.getPid(), existing.getPort()));
        }
    }

    @PreDestroy
    public void shutdownAllManagedProcesses() {
        if (managedProcesses.isEmpty()) {
            return;
        }
        log.info("[服务关闭清理] 正在回收 {} 个受管业务微服务子进程...", managedProcesses.size());
        for (ManagedProcess mp : new ArrayList<>(managedProcesses.values())) {
            killOsProcessTree(mp.getProcess(), mp.getPid());
        }
        managedProcesses.clear();
    }

    private ManagedProcess spawnAndAwaitHealthy(Project project,
                                                String slot,
                                                Long runId,
                                                Path sourceJar,
                                                int port,
                                                String baseUrl,
                                                String version,
                                                String extraServiceArgs,
                                                Consumer<String> onLine) throws Exception {
        Path projectStageRoot = Path.of(artifactsRootDir, "project-" + project.getId());
        Path runtimeDir = projectStageRoot.resolve("runtime");
        Path logsDir = projectStageRoot.resolve("logs");
        Files.createDirectories(runtimeDir);
        Files.createDirectories(logsDir);

        // 每次启动复制为带唯一时间戳的运行副本 Jar，彻底规避 Windows 文件句柄占用锁死
        String uniqueTag = slot.toLowerCase() + "-r" + (runId != null ? runId : 0) + "-" + System.currentTimeMillis();
        Path runtimeJar = runtimeDir.resolve(uniqueTag + ".jar");
        Files.copy(sourceJar, runtimeJar, StandardCopyOption.REPLACE_EXISTING);
        Path logFile = logsDir.resolve(uniqueTag + ".log");

        String javaBin = resolveJavaExecutable();
        List<String> cmd = new ArrayList<>();
        cmd.add(javaBin);
        if (extraServiceArgs != null && !extraServiceArgs.isBlank()) {
            for (String token : extraServiceArgs.trim().split("\\s+")) {
                if (!token.isBlank()) {
                    cmd.add(token);
                }
            }
        }
        cmd.add("-Dserver.port=" + port);
        cmd.add("-Dapp.version=" + version);
        cmd.add("-jar");
        cmd.add(runtimeJar.toAbsolutePath().toString());
        cmd.add("--port=" + port);
        cmd.add("--version=" + version);

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(projectStageRoot.toFile());
        pb.redirectErrorStream(true);
        pb.redirectOutput(logFile.toFile());

        Process process = pb.start();
        long pid = process.pid();
        ManagedProcess mp = new ManagedProcess(
                project.getId(), slot, process, pid, port, baseUrl, version, runtimeJar, logFile);
        managedProcesses.put(slotKey(project.getId(), slot), mp);

        emit(onLine, String.format("[DEPLOY-SUPERVISOR] 已拉起 %s 真实 JVM 进程: PID=%d | port=:%d | version=%s | 正在等待 /health 探针就绪...",
                slot, pid, port, version));

        long deadlineMs = System.currentTimeMillis() + Math.max(3, readinessTimeoutSeconds) * 1000L;
        long startWaitMs = System.currentTimeMillis();

        while (System.currentTimeMillis() < deadlineMs) {
            if (!process.isAlive()) {
                managedProcesses.remove(slotKey(project.getId(), slot), mp);
                String crashTail = readTailLines(logFile, 25);
                deleteFileQuietly(runtimeJar);
                throw new IllegalStateException(String.format(
                        "%s 实例进程 (PID=%d, port=:%d) 启动后立即异常退出 (exitCode=%d)！启动日志:\n%s",
                        slot, pid, port, process.exitValue(), crashTail));
            }

            InstanceStatusSnapshot probe = probeInstance(project, slot);
            if (probe.isAlive()) {
                long bootMs = System.currentTimeMillis() - startWaitMs;
                emit(onLine, String.format(
                        "✅ [DEPLOY-SUPERVISOR] %s 实例探针校验通过: url=%s | PID=%d | version=%s | 启动就绪耗时=%dms",
                        slot, baseUrl, pid, probe.getVersion() != null ? probe.getVersion() : version, bootMs));
                return mp;
            }
            Thread.sleep(220L);
        }

        // 超时未就绪：立即清理该半死进程防残留
        managedProcesses.remove(slotKey(project.getId(), slot), mp);
        killOsProcessTree(process, pid);
        String timeoutLog = readTailLines(logFile, 25);
        deleteFileQuietly(runtimeJar);
        throw new IllegalStateException(String.format(
                "%s 实例 (PID=%d, url=%s) 在 %d 秒内未通过 HTTP /health 健康检查，已自动强杀清理！末尾日志:\n%s",
                slot, pid, baseUrl, readinessTimeoutSeconds, timeoutLog));
    }

    private File resolveBuiltArtifactFile(Project project) {
        String relPath = (project.getArtifactPath() != null && !project.getArtifactPath().isBlank())
                ? project.getArtifactPath().trim() : "target/demo-order-service.jar";
        File candidate = new File(relPath);
        if (!candidate.isAbsolute()) {
            candidate = new File(project.getWorkDir(), relPath);
        }
        if (!candidate.exists() || !candidate.isFile()) {
            throw new IllegalStateException("未找到构建产物 Jar 包: " + candidate.getAbsolutePath()
                    + "（请确认构建步骤已成功执行 mvn package）");
        }
        return candidate;
    }

    private Path resolveArchivedStableJar(Long projectId) {
        return Path.of(artifactsRootDir, "project-" + projectId, "stable", "app-stable-baseline.jar");
    }

    private String resolveBaseUrl(String configuredUrl, int port) {
        if (configuredUrl == null || configuredUrl.isBlank()) {
            return "http://127.0.0.1:" + port;
        }
        String trimmed = configuredUrl.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    private String resolveJavaExecutable() {
        boolean isWin = System.getProperty("os.name").toLowerCase().contains("win");
        Path bin = Path.of(System.getProperty("java.home"), "bin", isWin ? "java.exe" : "java");
        return Files.exists(bin) ? bin.toAbsolutePath().toString() : "java";
    }

    private void killOsProcessTree(Process process, long pid) {
        try {
            if (process != null) {
                process.descendants().forEach(ph -> {
                    try { ph.destroyForcibly(); } catch (Exception ignored) {}
                });
                process.destroyForcibly();
                process.waitFor(3, TimeUnit.SECONDS);
            } else {
                ProcessHandle.of(pid).ifPresent(ph -> {
                    ph.descendants().forEach(d -> {
                        try { d.destroyForcibly(); } catch (Exception ignored) {}
                    });
                    ph.destroyForcibly();
                });
            }
        } catch (Exception e) {
            log.debug("清理进程 PID={} 异常: {}", pid, e.getMessage());
        }
    }

    private String readTailLines(Path logFile, int maxLines) {
        if (logFile == null || !Files.exists(logFile)) {
            return "(无启动日志文件)";
        }
        try {
            List<String> all = Files.readAllLines(logFile, StandardCharsets.UTF_8);
            int from = Math.max(0, all.size() - maxLines);
            return String.join("\n", all.subList(from, all.size()));
        } catch (IOException e) {
            return "(读取启动日志失败: " + e.getMessage() + ")";
        }
    }

    private void deleteFileQuietly(Path path) {
        if (path == null) return;
        try {
            Files.deleteIfExists(path);
        } catch (Exception ignored) {
        }
    }

    private String slotKey(Long projectId, String slot) {
        return projectId + ":" + slot;
    }

    private void emit(Consumer<String> onLine, String msg) {
        if (onLine != null && msg != null) {
            onLine.accept(msg);
        }
    }

    public void setArtifactsRootDir(String artifactsRootDir) {
        this.artifactsRootDir = artifactsRootDir;
    }

    public void setReadinessTimeoutSeconds(int readinessTimeoutSeconds) {
        this.readinessTimeoutSeconds = readinessTimeoutSeconds;
    }
}
