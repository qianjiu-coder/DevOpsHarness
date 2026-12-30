package com.xfg.harness;

import com.xfg.harness.sandbox.DockerCommandBuilder;
import com.xfg.harness.sandbox.StepExecutionContext;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Path;
import java.util.List;

/**
 * Week 2 Docker 容器沙箱隔离参数构建与防挂载逃逸单元测试
 */
class DockerCommandBuilderTest {

    @TempDir
    Path safeProjectDir;

    private DockerCommandBuilder builder;

    @BeforeEach
    void setUp() {
        builder = new DockerCommandBuilder();
        builder.setMountMavenRepo(false);
        builder.setPidsLimit(256);
    }

    @Test
    void shouldBuildHardenedDockerRunArgumentsCorrectly() {
        StepExecutionContext ctx = new StepExecutionContext(
                88L, 2, "核心单测", "mvn test -B",
                safeProjectDir.toFile(), "PROD", "DOCKER",
                "maven:3.9.6-eclipse-temurin-17", "1.5", "512m", "none"
        );

        DockerCommandBuilder.DockerCommandSpec spec = builder.build(ctx);
        List<String> args = spec.getCommandArgs();

        Assertions.assertTrue(spec.getContainerName().startsWith("harness-run-88-s2-"));
        Assertions.assertTrue(args.contains("--rm"));
        Assertions.assertTrue(args.contains("--cpus=1.5"));
        Assertions.assertTrue(args.contains("--memory=512m"));
        Assertions.assertTrue(args.contains("--pids-limit=256"));
        Assertions.assertTrue(args.contains("--network=none"));
        Assertions.assertTrue(args.contains("--security-opt=no-new-privileges"));
        Assertions.assertEquals("mvn test -B", args.get(args.size() - 1));
    }

    @Test
    void shouldRejectParameterInjectionInDockerImageOrHostNetwork() {
        StepExecutionContext badImageCtx = new StepExecutionContext(
                1L, 1, "注入测试", "echo ok",
                safeProjectDir.toFile(), "DEV", "DOCKER",
                "alpine:3.19 --privileged", "1.0", "512m", "bridge"
        );
        Assertions.assertThrows(IllegalArgumentException.class, () -> builder.build(badImageCtx));

        StepExecutionContext hostNetCtx = new StepExecutionContext(
                1L, 1, "主机网络越权测试", "echo ok",
                safeProjectDir.toFile(), "DEV", "DOCKER",
                "alpine:3.19", "1.0", "512m", "host"
        );
        Assertions.assertThrows(IllegalArgumentException.class, () -> builder.build(hostNetCtx));
    }

    @Test
    void shouldBlockDockerSocketAndSystemRootVolumeEscape() {
        StepExecutionContext sockEscapeCtx = new StepExecutionContext(
                1L, 1, "逃逸测试", "echo ok",
                new File("/var/run/docker.sock"), "DEV", "DOCKER",
                "alpine:3.19", "1.0", "512m", "bridge"
        );
        IllegalArgumentException ex = Assertions.assertThrows(
                IllegalArgumentException.class, () -> builder.build(sockEscapeCtx));
        Assertions.assertTrue(ex.getMessage().contains("docker.sock"));
    }
}
