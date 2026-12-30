package com.xfg.harness;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xfg.harness.common.CanaryStatus;
import com.xfg.harness.deploy.InstanceStatusSnapshot;
import com.xfg.harness.deploy.ServiceInstanceManager;
import com.xfg.harness.entity.Project;
import com.xfg.harness.manager.CommandRunner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.net.ServerSocket;
import java.nio.file.Path;

/**
 * Step 3 真双端口 OS 进程拉起、真实 HTTP /health 存活探针、回滚杀进程与零停机滚动转正集成测试
 */
class ServiceInstanceManagerTest {

    @TempDir
    Path tempArtifactsDir;

    private ServiceInstanceManager instanceManager;

    @BeforeEach
    void setUp() {
        instanceManager = new ServiceInstanceManager(new ObjectMapper(), new CommandRunner());
        instanceManager.setArtifactsRootDir(tempArtifactsDir.toFile().getAbsolutePath());
        instanceManager.setReadinessTimeoutSeconds(15);
    }

    @AfterEach
    void tearDown() {
        instanceManager.shutdownAllManagedProcesses();
    }

    @Test
    void shouldSpawnDualRealProcessesKillCanaryPidOnRollbackAndRollingPromoteBaseline() throws Exception {
        File demoJar = new File("D:/xfg/Harness/demo-order-service/target/demo-order-service.jar");
        Assertions.assertTrue(demoJar.exists(), "demo-order-service.jar 必须已预先编译产出");

        int stablePort = findFreeTcpPort();
        int canaryPort = findFreeTcpPort();

        Project proj = new Project();
        proj.setId(99L);
        proj.setName("order-pricing-service");
        proj.setWorkDir("D:/xfg/Harness/demo-order-service");
        proj.setDeployEnabled(true);
        proj.setArtifactPath("target/demo-order-service.jar");
        proj.setStablePort(stablePort);
        proj.setCanaryPort(canaryPort);
        proj.setStableUrl("http://127.0.0.1:" + stablePort);
        proj.setCanaryUrl("http://127.0.0.1:" + canaryPort);
        proj.setHealthCheckPath("/health");
        proj.setStableVersion("v1.0.0");
        proj.setCanaryVersion("v1.1.0-faulty");

        // 1. 拉起真实基线进程 (v1.0.0) 与真实金丝雀进程 (v1.1.0-faulty)，校验真实 TCP /health 与不同 OS PID
        InstanceStatusSnapshot stableSnap = instanceManager.ensureBaselineRunning(proj, line -> {});
        InstanceStatusSnapshot canarySnap = instanceManager.deployCanaryInstance(501L, proj, line -> {});

        Assertions.assertTrue(stableSnap.isAlive());
        Assertions.assertTrue(canarySnap.isAlive());
        Assertions.assertNotNull(stableSnap.getPid());
        Assertions.assertNotNull(canarySnap.getPid());
        Assertions.assertNotEquals(stableSnap.getPid(), canarySnap.getPid());
        Assertions.assertEquals("v1.0.0", stableSnap.getVersion());
        Assertions.assertEquals("v1.1.0-faulty", canarySnap.getVersion());

        long faultyCanaryPid = canarySnap.getPid();
        Assertions.assertTrue(ProcessHandle.of(faultyCanaryPid).map(ProcessHandle::isAlive).orElse(false));

        // 2. 触发真实回滚：验证故障金丝雀 OS 进程被真正强杀退出，端口关闭，而基线进程丝毫无损！
        instanceManager.rollbackAndKillCanary(proj, 501L, line -> {});

        boolean canaryProcessStillAlive = ProcessHandle.of(faultyCanaryPid)
                .map(ProcessHandle::isAlive).orElse(false);
        Assertions.assertFalse(canaryProcessStillAlive, "回滚后故障金丝雀进程 PID 必须已被强杀终止");
        Assertions.assertFalse(instanceManager.probeInstance(proj, CanaryStatus.TARGET_CANARY).isAlive());
        Assertions.assertTrue(instanceManager.probeInstance(proj, CanaryStatus.TARGET_STABLE).isAlive());

        // 3. 重新发布健康新版本 v1.2.0 并执行零停机滚动转正：验证基线端口平滑升级至 v1.2.0，临时金丝雀端口自动回收！
        proj.setCanaryVersion("v1.2.0");
        InstanceStatusSnapshot healthyCanary = instanceManager.deployCanaryInstance(502L, proj, line -> {});
        Assertions.assertTrue(healthyCanary.isAlive());
        Assertions.assertEquals("v1.2.0", healthyCanary.getVersion());

        InstanceStatusSnapshot promotedBaseline = instanceManager.promoteCanaryToBaseline(proj, 502L, line -> {});
        Assertions.assertTrue(promotedBaseline.isAlive());
        Assertions.assertEquals("v1.2.0", promotedBaseline.getVersion());
        Assertions.assertEquals(stablePort, promotedBaseline.getPort());
        Assertions.assertFalse(instanceManager.probeInstance(proj, CanaryStatus.TARGET_CANARY).isAlive(),
                "滚动交接完成后临时金丝雀端口必须已优雅下线回收");
    }

    private int findFreeTcpPort() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }
}
