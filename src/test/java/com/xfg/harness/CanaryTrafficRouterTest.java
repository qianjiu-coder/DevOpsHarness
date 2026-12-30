package com.xfg.harness;

import com.xfg.harness.canary.CanaryTrafficRouter;
import com.xfg.harness.common.CanaryStatus;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

/**
 * Week 3 金丝雀 5% 一致性哈希分流路由器单元测试
 */
class CanaryTrafficRouterTest {

    private final CanaryTrafficRouter router = new CanaryTrafficRouter();

    @Test
    void shouldRouteAroundFivePercentAndGuaranteeDeterministicStickiness() {
        int totalUsers = 2000;
        int canaryHits = 0;

        for (int i = 1; i <= totalUsers; i++) {
            String uid = "customer_" + i;
            CanaryTrafficRouter.RouteDecision first = router.decideTarget("order-service", 5, uid, null);
            CanaryTrafficRouter.RouteDecision second = router.decideTarget("order-service", 5, uid, null);

            // 同一用户多次请求必须 100% 粘性命中相同分桶与相同版本，杜绝横跳闪烁
            Assertions.assertEquals(first.bucket(), second.bucket());
            Assertions.assertEquals(first.targetGroup(), second.targetGroup());

            if (CanaryStatus.TARGET_CANARY.equals(first.targetGroup())) {
                canaryHits++;
            }
        }

        double actualPct = (canaryHits * 100.0) / totalUsers;
        // 5% 目标分流在 2000 用户 CRC32 哈希下应稳定落在 3.0% ~ 7.0% 区间
        Assertions.assertTrue(actualPct >= 3.0 && actualPct <= 7.0,
                "Expected ~5% canary traffic, actual=" + actualPct + "%");
    }

    @Test
    void shouldExpandBucketsMonotonicallyWithoutUserRegression() {
        Set<String> canaryAt5 = new HashSet<>();
        for (int i = 1; i <= 500; i++) {
            String uid = "u_" + i;
            if (CanaryStatus.TARGET_CANARY.equals(router.decideTarget("pay-svc", 5, uid, null).targetGroup())) {
                canaryAt5.add(uid);
            }
        }
        Assertions.assertFalse(canaryAt5.isEmpty());

        // 当灰度从 5% 扩量到 25% 和 50% 时，原本命中 5% 金丝雀的老用户必须 100% 留在新版本，绝不退回旧版
        for (String uid : canaryAt5) {
            Assertions.assertEquals(CanaryStatus.TARGET_CANARY,
                    router.decideTarget("pay-svc", 25, uid, null).targetGroup());
            Assertions.assertEquals(CanaryStatus.TARGET_CANARY,
                    router.decideTarget("pay-svc", 50, uid, null).targetGroup());
        }
    }

    @Test
    void shouldHonorCanaryHeaderOnlyBeforeZeroWeightRollback() {
        // 5% 灰度期间：携带 X-Canary-Tag: always 的内部验收请求 100% 命中 CANARY
        CanaryTrafficRouter.RouteDecision activeHeader =
                router.decideTarget("order-service", 5, "qa_tester", "always");
        Assertions.assertEquals(CanaryStatus.TARGET_CANARY, activeHeader.targetGroup());

        // 一旦熔断回滚将权重切为 0%：即使携带染色头也必须强制隔离至 STABLE 基线！
        CanaryTrafficRouter.RouteDecision rolledBackHeader =
                router.decideTarget("order-service", 0, "qa_tester", "always");
        Assertions.assertEquals(CanaryStatus.TARGET_STABLE, rolledBackHeader.targetGroup());
    }

    @Test
    void shouldRouteExactFiveOutOfHundredForAnonymousRequests() {
        int canaryCount = 0;
        for (int i = 0; i < 100; i++) {
            CanaryTrafficRouter.RouteDecision dec = router.decideTarget("order-service", 5, null, null);
            if (CanaryStatus.TARGET_CANARY.equals(dec.targetGroup())) {
                canaryCount++;
            }
        }
        Assertions.assertEquals(5, canaryCount);
    }
}
