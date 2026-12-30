package com.xfg.harness;

import com.xfg.harness.dto.StepConfigItem;
import com.xfg.harness.entity.Project;
import com.xfg.harness.policy.PolicyContext;
import com.xfg.harness.policy.PolicyDecision;
import com.xfg.harness.policy.ReleasePolicyChainEngine;
import com.xfg.harness.policy.handler.ChangeWindowPolicyHandler;
import com.xfg.harness.policy.handler.CommandBlacklistPolicyHandler;
import com.xfg.harness.policy.handler.GitWorkspacePolicyHandler;
import com.xfg.harness.policy.handler.ProdReleaseApprovalPolicyHandler;
import com.xfg.harness.policy.handler.SandboxPreflightPolicyHandler;
import com.xfg.harness.sandbox.DockerCommandBuilder;
import com.xfg.harness.sandbox.DockerDaemonProbe;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Week 2 责任链发布策略门禁引擎单元测试
 */
class ReleasePolicyChainEngineTest {

    @TempDir
    Path tempWorkDir;

    private ChangeWindowPolicyHandler changeWindowHandler;
    private ReleasePolicyChainEngine chainEngine;

    @BeforeEach
    void setUp() {
        DockerCommandBuilder commandBuilder = new DockerCommandBuilder();
        commandBuilder.setMountMavenRepo(false);
        commandBuilder.setPidsLimit(256);

        // 模拟本机无活跃 Docker Daemon 的探针环境
        DockerDaemonProbe offlineProbe = new DockerDaemonProbe() {
            @Override
            public ProbeSnapshot probe(boolean forceRefresh) {
                return new ProbeSnapshot(false, null, "Mock Docker Offline", System.currentTimeMillis());
            }
        };

        changeWindowHandler = new ChangeWindowPolicyHandler();
        GitWorkspacePolicyHandler gitHandler = new GitWorkspacePolicyHandler();

        // 故意打乱构造传入顺序，验证引擎内部按 getOrder() 自动升序编排
        chainEngine = new ReleasePolicyChainEngine(List.of(
                new ProdReleaseApprovalPolicyHandler(),
                changeWindowHandler,
                new SandboxPreflightPolicyHandler(commandBuilder, offlineProbe),
                new CommandBlacklistPolicyHandler(),
                gitHandler
        ));
    }

    @Test
    void shouldShortCircuitAndBlockDangerousCommandAtFirstHandler() {
        Project project = buildSampleProject("PROD", "DOCKER_AUTO");
        List<StepConfigItem> steps = List.of(
                new StepConfigItem("正常编译", "mvn test-compile"),
                new StepConfigItem("违规删根指令", "echo deploy && rm -rf / --no-preserve-root")
        );

        PolicyContext ctx = new PolicyContext(
                101L, project, "PROD", "DOCKER_AUTO", "MANUAL",
                LocalDateTime.of(2026, 12, 30, 14, 0), steps);

        chainEngine.evaluate(ctx);

        Assertions.assertEquals(PolicyDecision.BLOCK, ctx.getFinalDecision());
        // 验证第 1 道门禁 (Order=10) 命中后立即短路，后续 4 道门禁均未执行
        Assertions.assertEquals(1, ctx.getCheckItems().size());
        Assertions.assertEquals("CMD_BLACKLIST", ctx.getCheckItems().get(0).getPolicyCode());
    }

    @Test
    void shouldEscalateProdReleaseToRequireApproval() {
        Project project = buildSampleProject("PROD", "DOCKER_AUTO");
        List<StepConfigItem> steps = List.of(
                new StepConfigItem("容器编译", "java -version")
        );

        // 周三下午 14:00 正常工作日窗口
        PolicyContext ctx = new PolicyContext(
                102L, project, "PROD", "DOCKER_AUTO", "MANUAL",
                LocalDateTime.of(2026, 12, 30, 14, 0), steps);

        chainEngine.evaluate(ctx);

        Assertions.assertEquals(PolicyDecision.REQUIRE_APPROVAL, ctx.getFinalDecision());
        Assertions.assertEquals(5, ctx.getCheckItems().size());
        Assertions.assertTrue(ctx.getMergedApprovalReason().contains("PROD"));
    }

    @Test
    void shouldBlockStrictDockerModeWhenDaemonIsOffline() {
        Project project = buildSampleProject("DEV", "DOCKER");
        List<StepConfigItem> steps = List.of(new StepConfigItem("严格容器构建", "mvn test"));

        PolicyContext ctx = new PolicyContext(
                103L, project, "DEV", "DOCKER", "MANUAL",
                LocalDateTime.of(2026, 12, 30, 14, 0), steps);

        chainEngine.evaluate(ctx);

        Assertions.assertEquals(PolicyDecision.BLOCK, ctx.getFinalDecision());
        // Order=10 通过，Order=20 沙箱预检拦截短路
        Assertions.assertEquals(2, ctx.getCheckItems().size());
        Assertions.assertEquals("SANDBOX_PREFLIGHT", ctx.getCheckItems().get(1).getPolicyCode());
    }

    @Test
    void shouldAllowPreStepsInProdWhenDedicatedStepGateConfigured() {
        Project project = buildSampleProject("PROD", "HOST");
        List<StepConfigItem> steps = List.of(
                new StepConfigItem("前置编译与单元测试", "mvn test", false),
                new StepConfigItem("生产发版确认", "echo deploy-prod", true)
        );

        PolicyContext ctx = new PolicyContext(
                104L, project, "PROD", "HOST", "MANUAL",
                LocalDateTime.of(2026, 12, 30, 15, 0), steps);

        chainEngine.evaluate(ctx);

        // Stage 0 放行前置单测先行运行，由执行器在步骤 #2 的 STEP_GATE 处精准挂起
        Assertions.assertEquals(PolicyDecision.PASS, ctx.getFinalDecision());
    }

    private Project buildSampleProject(String envType, String sandboxMode) {
        Project p = new Project();
        p.setId(1L);
        p.setName("order-service");
        p.setWorkDir(tempWorkDir.toFile().getAbsolutePath());
        p.setEnvType(envType);
        p.setRequireApproval(false);
        p.setSandboxMode(sandboxMode);
        p.setDockerImage("maven:3.9.6-eclipse-temurin-17");
        p.setDockerCpuLimit("1.0");
        p.setDockerMemLimit("512m");
        p.setDockerNetwork("none");
        return p;
    }
}
