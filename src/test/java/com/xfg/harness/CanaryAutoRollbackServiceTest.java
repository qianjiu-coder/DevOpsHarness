package com.xfg.harness;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xfg.harness.canary.CanaryRouteResult;
import com.xfg.harness.canary.CanaryTrafficRouter;
import com.xfg.harness.canary.HttpReverseProxyClient;
import com.xfg.harness.common.CanaryStatus;
import com.xfg.harness.deploy.InstanceStatusSnapshot;
import com.xfg.harness.deploy.ServiceInstanceManager;
import com.xfg.harness.dto.StepConfigItem;
import com.xfg.harness.entity.CanaryRelease;
import com.xfg.harness.entity.Project;
import com.xfg.harness.manager.CommandRunner;
import com.xfg.harness.manager.SseLogBroadcaster;
import com.xfg.harness.mapper.CanaryReleaseMapper;
import com.xfg.harness.mapper.ProjectMapper;
import com.xfg.harness.policy.PolicyContext;
import com.xfg.harness.policy.PolicyDecision;
import com.xfg.harness.policy.ReleasePolicyChainEngine;
import com.xfg.harness.policy.handler.CanaryConfigPolicyHandler;
import com.xfg.harness.service.impl.CanaryReleaseServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import java.io.File;
import java.net.ServerSocket;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

/**
 * Step 4 真七层 HTTP 反向代理分流 + 真双进程 TCP 通信 + 真实 HTTP 500 触发切零与强杀故障进程集成测试
 * (零假报错字符串、零 Mock HTTP 响应 —— 全程由两个真实运行在不同端口的 JVM 微服务进程承载流量)
 */
class CanaryAutoRollbackServiceTest {

    @TempDir
    Path tempArtifactsDir;

    private ObjectMapper objectMapper;
    private ServiceInstanceManager instanceManager;
    private HttpReverseProxyClient proxyClient;
    private CanaryTrafficRouter router;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        instanceManager = new ServiceInstanceManager(objectMapper, new CommandRunner());
        instanceManager.setArtifactsRootDir(tempArtifactsDir.toFile().getAbsolutePath());
        instanceManager.setReadinessTimeoutSeconds(15);
        proxyClient = new HttpReverseProxyClient(objectMapper);
        router = new CanaryTrafficRouter();
    }

    @AfterEach
    void tearDown() {
        instanceManager.shutdownAllManagedProcesses();
    }

    @Test
    void shouldForwardRealHttpTrafficAndKillFaultyCanaryProcessOnRealHttp500Breach() throws Exception {
        File jar = new File("D:/xfg/Harness/demo-order-service/target/demo-order-service.jar");
        Assertions.assertTrue(jar.exists(), "demo-order-service.jar 必须已真实编译生成");

        int stablePort = findFreePort();
        int canaryPort = findFreePort();

        Project proj = new Project();
        proj.setId(81L);
        proj.setName("order-pricing-service");
        proj.setWorkDir("D:/xfg/Harness/demo-order-service");
        proj.setDeployEnabled(true);
        proj.setArtifactPath("target/demo-order-service.jar");
        // 金丝雀新进程注入真实无优惠券空指针缺陷开关，使其对真实 HTTP GET /api/orders/quote 返回真实 HTTP 500！
        proj.setServiceArgs("-Dorder.bug.nullCoupon=true");
        proj.setStablePort(stablePort);
        proj.setCanaryPort(canaryPort);
        proj.setStableUrl("http://127.0.0.1:" + stablePort);
        proj.setCanaryUrl("http://127.0.0.1:" + canaryPort);
        proj.setHealthCheckPath("/health");
        proj.setCanaryProbePath("/api/orders/quote?sku=SKU_101&qty=2");
        proj.setCanaryEnabled(true);
        proj.setCanaryWeight(5);
        proj.setErrorThresholdPct(10.0);
        proj.setMinSampleSize(5);
        proj.setCanaryObserveSeconds(4);
        proj.setStableVersion("v1.0.0");
        proj.setCanaryVersion("v1.1.0-buggy");

        CanaryReleaseMapper canaryMapper = Mockito.mock(CanaryReleaseMapper.class);
        ProjectMapper projectMapper = Mockito.mock(ProjectMapper.class);
        when(projectMapper.selectById(81L)).thenReturn(proj);

        AtomicReference<CanaryRelease> savedState = new AtomicReference<>();
        doAnswer(inv -> {
            CanaryRelease r = inv.getArgument(0);
            r.setId(601L);
            savedState.set(r);
            return 1;
        }).when(canaryMapper).insert(any(CanaryRelease.class));
        doAnswer(inv -> {
            savedState.set(inv.getArgument(0));
            return 1;
        }).when(canaryMapper).casCompleteRelease(any(CanaryRelease.class));
        when(canaryMapper.selectById(601L)).thenAnswer(inv -> savedState.get());

        // 1. 真正拉起基线 JVM 进程 (v1.0.0) 与带缺陷金丝雀 JVM 进程 (v1.1.0-buggy)
        InstanceStatusSnapshot baselineSnap = instanceManager.ensureBaselineRunning(proj, line -> {});
        InstanceStatusSnapshot canarySnap = instanceManager.deployCanaryInstance(701L, proj, line -> {});
        long faultyCanaryPid = canarySnap.getPid();
        Assertions.assertTrue(baselineSnap.isAlive());
        Assertions.assertTrue(canarySnap.isAlive());

        // 2. 启动真七层 HTTP 反代 5% 灰度阶段
        CanaryReleaseServiceImpl canaryService = new CanaryReleaseServiceImpl(
                router, proxyClient, instanceManager, canaryMapper, projectMapper, new SseLogBroadcaster());

        CanaryRelease result = canaryService.runPipelineCanaryStage(
                701L, proj, baselineSnap, canarySnap, line -> {});

        // 3. 验证：95% 真实基线流量 0 报错，5% 真实金丝雀流量满 5 个样本后触发 100% > 10% 自动回滚！
        Assertions.assertEquals(CanaryStatus.ROLLED_BACK, result.getStatus());
        Assertions.assertEquals(0, result.getCanaryWeight());
        Assertions.assertEquals(0L, result.getStableErrors());
        Assertions.assertTrue(result.getCanaryRequests() >= 5L);
        Assertions.assertTrue(result.getSampleErrorLog().contains("NullPointerException"),
                "必须捕获到上游进程真实返回的 HTTP 500 NullPointerException 响应体");

        // 4. 验证故障金丝雀 OS 进程已被真正强杀终止，且后续网关请求 100% 由真实基线进程返回 HTTP 200！
        Assertions.assertFalse(ProcessHandle.of(faultyCanaryPid).map(ProcessHandle::isAlive).orElse(false),
                "自动回滚必须真正杀死故障金丝雀操作系统进程");

        CanaryRouteResult afterRb = canaryService.routeGatewayRequest(81L, "u_after", "always", null);
        Assertions.assertEquals(CanaryStatus.TARGET_STABLE, afterRb.getTargetGroup());
        Assertions.assertEquals(200, afterRb.getHttpStatus());
        Assertions.assertTrue(afterRb.getResponseBody().contains("\"payableCents\":19800"));
    }

    @Test
    void shouldPromoteHealthyRealCanaryAndZeroDowntimeUpgradeBaselinePort() throws Exception {
        int stablePort = findFreePort();
        int canaryPort = findFreePort();

        Project proj = new Project();
        proj.setId(82L);
        proj.setName("order-pricing-healthy");
        proj.setWorkDir("D:/xfg/Harness/demo-order-service");
        proj.setDeployEnabled(true);
        proj.setArtifactPath("target/demo-order-service.jar");
        proj.setServiceArgs("");
        proj.setStablePort(stablePort);
        proj.setCanaryPort(canaryPort);
        proj.setStableUrl("http://127.0.0.1:" + stablePort);
        proj.setCanaryUrl("http://127.0.0.1:" + canaryPort);
        proj.setHealthCheckPath("/health");
        proj.setCanaryProbePath("/api/orders/quote?sku=SKU_101&qty=2");
        proj.setCanaryEnabled(true);
        proj.setCanaryWeight(5);
        proj.setErrorThresholdPct(10.0);
        proj.setMinSampleSize(5);
        proj.setCanaryObserveSeconds(3);
        proj.setStableVersion("v1.0.0");
        proj.setCanaryVersion("v1.2.0");

        CanaryReleaseMapper canaryMapper = Mockito.mock(CanaryReleaseMapper.class);
        ProjectMapper projectMapper = Mockito.mock(ProjectMapper.class);
        when(projectMapper.selectById(82L)).thenReturn(proj);

        AtomicReference<CanaryRelease> savedState = new AtomicReference<>();
        doAnswer(inv -> {
            CanaryRelease r = inv.getArgument(0);
            r.setId(602L);
            savedState.set(r);
            return 1;
        }).when(canaryMapper).insert(any(CanaryRelease.class));
        doAnswer(inv -> {
            savedState.set(inv.getArgument(0));
            return 1;
        }).when(canaryMapper).casCompleteRelease(any(CanaryRelease.class));
        when(canaryMapper.selectById(602L)).thenAnswer(inv -> savedState.get());

        InstanceStatusSnapshot baselineSnap = instanceManager.ensureBaselineRunning(proj, line -> {});
        InstanceStatusSnapshot canarySnap = instanceManager.deployCanaryInstance(702L, proj, line -> {});

        CanaryReleaseServiceImpl canaryService = new CanaryReleaseServiceImpl(
                router, proxyClient, instanceManager, canaryMapper, projectMapper, new SseLogBroadcaster());

        CanaryRelease promoted = canaryService.runPipelineCanaryStage(
                702L, proj, baselineSnap, canarySnap, line -> {});

        Assertions.assertEquals(CanaryStatus.PROMOTED, promoted.getStatus());
        Assertions.assertEquals(100, promoted.getCanaryWeight());
        Assertions.assertEquals(0L, promoted.getCanaryErrors());

        // 验证基线端口已完成零停机滚动升级，真实返回 v1.2.0 版本号！
        InstanceStatusSnapshot upgradedBaseline = instanceManager.probeInstance(proj, CanaryStatus.TARGET_STABLE);
        Assertions.assertTrue(upgradedBaseline.isAlive());
        Assertions.assertEquals("v1.2.0", upgradedBaseline.getVersion());
    }

    @Test
    void shouldBlockExcessiveInitialCanaryWeightInProdPolicyChain() {
        ReleasePolicyChainEngine engine = new ReleasePolicyChainEngine(List.of(new CanaryConfigPolicyHandler()));

        Project unsafeProd = new Project();
        unsafeProd.setCanaryEnabled(true);
        unsafeProd.setCanaryWeight(80);
        unsafeProd.setErrorThresholdPct(10.0);
        unsafeProd.setMinSampleSize(5);

        PolicyContext blockCtx = new PolicyContext(
                1L, unsafeProd, "PROD", "HOST", "MANUAL", LocalDateTime.now(),
                List.of(new StepConfigItem("build", "java -version")));
        engine.evaluate(blockCtx);
        Assertions.assertEquals(PolicyDecision.BLOCK, blockCtx.getFinalDecision());
    }

    private int findFreePort() throws Exception {
        try (ServerSocket s = new ServerSocket(0)) {
            return s.getLocalPort();
        }
    }
}
