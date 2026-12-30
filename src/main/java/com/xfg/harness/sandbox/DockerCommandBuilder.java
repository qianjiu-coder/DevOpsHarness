package com.xfg.harness.sandbox;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Docker 受控容器命令构建与安全校验器 (Week 2 容器隔离核心组件)
 *
 * 核心安全与工程保障：
 * 1. 防参数注入：镜像名、CPU/Memory Cgroup 限额、网络模式全部强制白名单正则校验，并输出独立 argv 参数列表直接交由 ProcessBuilder 启动，绕过宿主机 Shell 二次解释；
 * 2. 防目录挂载逃逸：严禁将宿主机根目录 (/ 或 C:\)、系统核心目录 (/etc、C:\Windows) 或 docker.sock 挂载进容器；
 * 3. 资源硬隔离：强制附加 --rm、--cpus、--memory、--pids-limit 以及 --security-opt=no-new-privileges，杜绝 Fork 炸弹与容器提权。
 */
@Component
public class DockerCommandBuilder {

    private static final Pattern IMAGE_PATTERN =
            Pattern.compile("^[a-zA-Z0-9][a-zA-Z0-9._/-]{0,110}(:[a-zA-Z0-9._-]{1,40})?$");
    private static final Pattern CPU_PATTERN =
            Pattern.compile("^(0\\.[1-9][0-9]*|[1-9][0-9]*(\\.[0-9]+)?)$");
    private static final Pattern MEM_PATTERN =
            Pattern.compile("^[1-9][0-9]{0,5}[mMgG]$");
    private static final Set<String> ALLOWED_NETWORKS = Set.of("bridge", "none");

    private static final Set<String> FORBIDDEN_UNIX_PREFIXES = Set.of(
            "/", "/etc", "/var/run", "/proc", "/sys", "/boot", "/dev", "/root"
    );

    @Value("${harness.sandbox.mount-maven-repo:true}")
    private boolean mountMavenRepo;

    @Value("${harness.sandbox.pids-limit:256}")
    private int pidsLimit;

    public static class DockerCommandSpec {
        private final String containerName;
        private final String image;
        private final List<String> commandArgs;
        private final String displayCommand;

        public DockerCommandSpec(String containerName,
                                 String image,
                                 List<String> commandArgs,
                                 String displayCommand) {
            this.containerName = containerName;
            this.image = image;
            this.commandArgs = List.copyOf(commandArgs);
            this.displayCommand = displayCommand;
        }

        public String getContainerName() {
            return containerName;
        }

        public String getImage() {
            return image;
        }

        public List<String> getCommandArgs() {
            return commandArgs;
        }

        public String getDisplayCommand() {
            return displayCommand;
        }
    }

    /**
     * 校验配额与挂载路径合法性并构建完整 docker run 参数规约
     */
    public DockerCommandSpec build(StepExecutionContext ctx) {
        String image = (ctx.getDockerImage() == null || ctx.getDockerImage().isBlank())
                ? "maven:3.9.6-eclipse-temurin-17" : ctx.getDockerImage().trim();
        if (!IMAGE_PATTERN.matcher(image).matches()) {
            throw new IllegalArgumentException("非法 Docker 镜像名称: " + image);
        }

        String cpu = (ctx.getCpuLimit() == null || ctx.getCpuLimit().isBlank())
                ? "1.0" : ctx.getCpuLimit().trim();
        if (!CPU_PATTERN.matcher(cpu).matches() || Double.parseDouble(cpu) > 32.0) {
            throw new IllegalArgumentException("非法 Docker CPU 配额参数: " + cpu + "（示例: 0.5 / 1.0 / 2.0，上限 32）");
        }

        String mem = (ctx.getMemLimit() == null || ctx.getMemLimit().isBlank())
                ? "512m" : ctx.getMemLimit().trim().toLowerCase(Locale.ROOT);
        if (!MEM_PATTERN.matcher(mem).matches()) {
            throw new IllegalArgumentException("非法 Docker 内存限额参数: " + mem + "（示例: 256m / 512m / 1g）");
        }

        String network = (ctx.getNetworkMode() == null || ctx.getNetworkMode().isBlank())
                ? "bridge" : ctx.getNetworkMode().trim().toLowerCase(Locale.ROOT);
        if (!ALLOWED_NETWORKS.contains(network)) {
            throw new IllegalArgumentException("不允许的 Docker 网络隔离模式: " + network + "（仅允许 bridge 或 none）");
        }

        String normalizedWorkDir = validateAndNormalizeMountPath(ctx.getWorkDir());
        String shortSuffix = UUID.randomUUID().toString().replace("-", "").substring(0, 6);
        long safeRunId = ctx.getRunId() != null ? ctx.getRunId() : 0L;
        int safeOrder = ctx.getStepOrder() != null ? ctx.getStepOrder() : 1;
        String containerName = String.format("harness-run-%d-s%d-%s", safeRunId, safeOrder, shortSuffix);

        int effectivePids = pidsLimit > 0 ? pidsLimit : 256;
        String safeEnv = ctx.getEnvType() != null ? ctx.getEnvType() : "DEV";

        List<String> args = new ArrayList<>();
        args.add("docker");
        args.add("run");
        args.add("--rm");
        args.add("--name");
        args.add(containerName);
        args.add("--cpus=" + cpu);
        args.add("--memory=" + mem);
        args.add("--pids-limit=" + effectivePids);
        args.add("--network=" + network);
        args.add("--security-opt=no-new-privileges");
        args.add("-e");
        args.add("HARNESS_RUN_ID=" + safeRunId);
        args.add("-e");
        args.add("HARNESS_STEP_ORDER=" + safeOrder);
        args.add("-e");
        args.add("HARNESS_ENV=" + safeEnv);
        args.add("-v");
        args.add(normalizedWorkDir + ":/workspace");

        // 若启用宿主机 Maven 缓存挂载且本机存在 ~/.m2/repository，挂载进容器避免每次拉取全量依赖
        if (mountMavenRepo) {
            String userHome = System.getProperty("user.home");
            if (userHome != null && !userHome.isBlank()) {
                File m2Repo = new File(userHome, ".m2/repository");
                if (m2Repo.exists() && m2Repo.isDirectory()) {
                    String m2Normalized = m2Repo.getAbsolutePath().replace('\\', '/');
                    args.add("-v");
                    args.add(m2Normalized + ":/root/.m2/repository");
                }
            }
        }

        args.add("-w");
        args.add("/workspace");
        args.add(image);
        args.add("sh");
        args.add("-c");
        args.add(ctx.getCommand());

        String displayCmd = String.format(
                "docker run --rm --name %s --cpus=%s --memory=%s --pids-limit=%d --network=%s "
                        + "--security-opt=no-new-privileges -v \"%s:/workspace\" -w /workspace %s sh -c \"%s\"",
                containerName, cpu, mem, effectivePids, network,
                normalizedWorkDir, image, ctx.getCommand().replace("\"", "\\\""));

        return new DockerCommandSpec(containerName, image, args, displayCmd);
    }

    /**
     * 校验待挂载的宿主机工作目录，防止挂载磁盘根目录、操作系统核心目录或 docker.sock 引发容器逃逸
     */
    public String validateAndNormalizeMountPath(File workDir) {
        if (workDir == null) {
            throw new IllegalArgumentException("工作目录 workDir 不能为空");
        }
        String canonical;
        try {
            canonical = workDir.getCanonicalPath();
        } catch (IOException e) {
            canonical = workDir.getAbsolutePath();
        }
        String normalized = canonical.replace('\\', '/');
        while (normalized.length() > 1 && normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }

        String lower = normalized.toLowerCase(Locale.ROOT);
        if (lower.contains("docker.sock")) {
            throw new IllegalArgumentException("容器沙箱安全违规：严禁将宿主机 docker.sock 挂载至构建容器！");
        }

        // 拦截 Windows 盘符根目录（如 C: 或 D:）及 Windows 系统目录
        if (lower.matches("^[a-z]:$") || lower.matches("^[a-z]:/windows(/.*)?$")
                || lower.matches("^[a-z]:/program files(/.*)?$")
                || lower.matches("^[a-z]:/system32(/.*)?$")) {
            throw new IllegalArgumentException("容器沙箱安全违规：禁止挂载宿主机磁盘根目录或系统目录: " + normalized);
        }

        // 拦截 Linux/Unix 根目录及敏感系统目录
        if (FORBIDDEN_UNIX_PREFIXES.contains(lower)
                || lower.startsWith("/etc/")
                || lower.startsWith("/proc/")
                || lower.startsWith("/sys/")
                || lower.startsWith("/var/run/")) {
            throw new IllegalArgumentException("容器沙箱安全违规：禁止挂载敏感系统目录: " + normalized);
        }

        return normalized;
    }

    public void setMountMavenRepo(boolean mountMavenRepo) {
        this.mountMavenRepo = mountMavenRepo;
    }

    public void setPidsLimit(int pidsLimit) {
        this.pidsLimit = pidsLimit;
    }
}
