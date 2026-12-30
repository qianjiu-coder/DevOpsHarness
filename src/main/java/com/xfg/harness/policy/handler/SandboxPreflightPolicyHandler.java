package com.xfg.harness.policy.handler;

import com.xfg.harness.common.SandboxMode;
import com.xfg.harness.dto.StepConfigItem;
import com.xfg.harness.entity.Project;
import com.xfg.harness.policy.PolicyChain;
import com.xfg.harness.policy.PolicyContext;
import com.xfg.harness.policy.ReleasePolicyHandler;
import com.xfg.harness.sandbox.DockerCommandBuilder;
import com.xfg.harness.sandbox.DockerDaemonProbe;
import com.xfg.harness.sandbox.StepExecutionContext;
import org.springframework.stereotype.Component;

import java.io.File;

/**
 * [门禁节点 2 · Order=20] 容器沙箱隔离与目录挂载预检门禁
 *
 * 1. 检查项目工作目录是否真实存在；
 * 2. 若启用了 DOCKER 或 DOCKER_AUTO，提前编译校验全部步骤的镜像名、CPU/内存配额与目录挂载防逃逸规则；
 * 3. 若配置为强制 DOCKER 严格容器隔离而本机 Docker Daemon 未启动，直接在门禁阶段 BLOCK 阻断，防止意外降级在宿主机裸跑。
 */
@Component
public class SandboxPreflightPolicyHandler implements ReleasePolicyHandler {

    private final DockerCommandBuilder dockerCommandBuilder;
    private final DockerDaemonProbe dockerDaemonProbe;

    public SandboxPreflightPolicyHandler(DockerCommandBuilder dockerCommandBuilder,
                                         DockerDaemonProbe dockerDaemonProbe) {
        this.dockerCommandBuilder = dockerCommandBuilder;
        this.dockerDaemonProbe = dockerDaemonProbe;
    }

    @Override
    public int getOrder() {
        return 20;
    }

    @Override
    public String getPolicyCode() {
        return "SANDBOX_PREFLIGHT";
    }

    @Override
    public String getPolicyName() {
        return "容器沙箱与挂载预检";
    }

    @Override
    public void handle(PolicyContext context, PolicyChain chain) {
        long start = System.currentTimeMillis();
        Project project = context.getProject();
        File workDir = new File(project.getWorkDir());

        if (!workDir.exists() || !workDir.isDirectory()) {
            context.recordBlock(this,
                    "项目工作目录不存在或不是有效文件夹: " + project.getWorkDir(),
                    System.currentTimeMillis() - start);
            return;
        }

        boolean anyStrictDocker = false;
        boolean anyAutoDocker = false;

        try {
            for (int i = 0; i < context.getSteps().size(); i++) {
                StepConfigItem step = context.getSteps().get(i);
                String mode = (step.getSandboxMode() != null && !step.getSandboxMode().isBlank())
                        ? SandboxMode.normalize(step.getSandboxMode())
                        : SandboxMode.normalize(context.getSandboxMode());

                if (SandboxMode.DOCKER.equals(mode)) {
                    anyStrictDocker = true;
                } else if (SandboxMode.DOCKER_AUTO.equals(mode)) {
                    anyAutoDocker = true;
                }

                if (SandboxMode.isDockerRequested(mode)) {
                    String img = (step.getDockerImage() != null && !step.getDockerImage().isBlank())
                            ? step.getDockerImage() : project.getDockerImage();
                    String net = (step.getNetworkMode() != null && !step.getNetworkMode().isBlank())
                            ? step.getNetworkMode() : project.getDockerNetwork();

                    StepExecutionContext previewCtx = new StepExecutionContext(
                            context.getRunId(),
                            i + 1,
                            step.getName(),
                            step.getCmd(),
                            workDir,
                            context.getEnvType(),
                            mode,
                            img,
                            project.getDockerCpuLimit(),
                            project.getDockerMemLimit(),
                            net
                    );
                    // 预编译校验镜像名白名单、Cgroups 配额及宿主机目录防挂载逃逸
                    dockerCommandBuilder.build(previewCtx);
                }
            }
        } catch (IllegalArgumentException ex) {
            context.recordBlock(this, ex.getMessage(), System.currentTimeMillis() - start);
            return;
        }

        if (anyStrictDocker || anyAutoDocker) {
            DockerDaemonProbe.ProbeSnapshot probe = dockerDaemonProbe.probe(false);
            if (!probe.isAvailable() && anyStrictDocker) {
                context.recordBlock(this,
                        "当前配置要求严格容器隔离 [DOCKER]，但本机 Docker Daemon 未就绪，已阻断宿主机裸跑！详情: " + probe.getDetail(),
                        System.currentTimeMillis() - start);
                return;
            }
            String passMsg = probe.isAvailable()
                    ? "Docker Engine v" + probe.getServerVersion() + " 在线，容器 Cgroups 配额与工作区挂载路径安全校验通过"
                    : "容器配额与挂载防逃逸校验通过；本机 Docker 未启动，已授权按 DOCKER_AUTO 策略启用受限工作区沙箱执行";
            context.recordPass(this, passMsg, System.currentTimeMillis() - start);
        } else {
            context.recordPass(this, "HOST 宿主机子进程模式，工作目录合法性校验通过", System.currentTimeMillis() - start);
        }

        chain.proceed(context);
    }
}
