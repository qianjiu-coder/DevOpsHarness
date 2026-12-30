package com.xfg.harness.common;

/**
 * 步骤执行沙箱隔离模式常量 (Week 2 Docker 容器隔离引擎)
 */
public final class SandboxMode {

    /** 宿主机本地子进程直接执行 (兼容 Week 1) */
    public static final String HOST = "HOST";

    /** 容器隔离优先：本机 Docker Engine 就绪时走真实容器隔离，未安装/未启动时自动生成容器规约并安全降级执行 */
    public static final String DOCKER_AUTO = "DOCKER_AUTO";

    /** 严格 Docker 容器隔离：必须在真实 Docker 容器沙箱内运行，Docker 不可用时由门禁直接阻断 */
    public static final String DOCKER = "DOCKER";

    /** 运行期实际落盘审计标记：配置为 DOCKER_AUTO 且本机无活跃 Docker Daemon 时触发的降级执行标记 */
    public static final String DOCKER_FALLBACK = "DOCKER_FALLBACK";

    private SandboxMode() {
    }

    public static String normalize(String mode) {
        if (mode == null || mode.isBlank()) {
            return HOST;
        }
        String upper = mode.trim().toUpperCase();
        if (DOCKER.equals(upper) || DOCKER_AUTO.equals(upper) || HOST.equals(upper)) {
            return upper;
        }
        throw new IllegalArgumentException("不支持的沙箱隔离模式: " + mode + "（仅支持 HOST / DOCKER_AUTO / DOCKER）");
    }

    public static boolean isDockerRequested(String mode) {
        return DOCKER.equalsIgnoreCase(mode) || DOCKER_AUTO.equalsIgnoreCase(mode);
    }
}
