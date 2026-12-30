package com.xfg.harness.canary;

import com.xfg.harness.common.CanaryStatus;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.CRC32;

/**
 * 金丝雀灰度分流核心路由器 (Week 3 核心算法组件)
 *
 * 解决工程痛点：为什么生产网关灰度分流不能直接用 Random.nextInt(100) < 5？
 * 答：纯随机路由会导致同一用户连续两次请求在 v1 (Stable) 与 v2 (Canary) 之间反复横跳，引发页面闪烁与数据契约不一致！
 *
 * 本路由器实现企业级三层优先级分流机制：
 * 1. 熔断零权重最高优拦截：当 canaryWeight <= 0（已回滚或未开启）时，无条件 100% 路由至 STABLE 基线版，即使携带染色头也严禁放行至故障实例；
 * 2. Header 染色优先 (X-Canary-Tag: always/canary)：方便 QA 与研发在 5% 灰度期定向命中金丝雀实例做线上验收；
 * 3. 100 桶一致性哈希粘性分流 (CRC32 确定性分桶 0~99)：
 *    - 同一 (projectKey, userId) 恒定映射至同一 bucket；
 *    - 当权重从 5% -> 25% -> 50% -> 100% 阶梯扩量时，原本命中 0..4 号桶的用户单调保留在 CANARY，零抖动回退；
 * 4. 匿名请求无锁原子取模兜底 (AtomicLong % 100)：无 userId 时严格保证小样本下也是精准的 5/100 比例。
 */
@Component
public class CanaryTrafficRouter {

    private final AtomicLong anonymousSequence = new AtomicLong(0L);

    public record RouteDecision(String targetGroup, int bucket, String strategy) {
    }

    public RouteDecision decideTarget(String projectKey,
                                      int canaryWeight,
                                      String userId,
                                      String canaryTagHeader) {
        if (canaryWeight <= 0) {
            int bucket = (userId != null && !userId.isBlank())
                    ? computeStickyBucket(projectKey, userId) : 0;
            return new RouteDecision(CanaryStatus.TARGET_STABLE, bucket, "WEIGHT_ZERO_STABLE");
        }
        if (canaryWeight >= 100) {
            int bucket = (userId != null && !userId.isBlank())
                    ? computeStickyBucket(projectKey, userId) : 0;
            return new RouteDecision(CanaryStatus.TARGET_CANARY, bucket, "FULL_CANARY_100");
        }

        // 1. 内部灰度染色 Header 强路由
        if (canaryTagHeader != null
                && ("always".equalsIgnoreCase(canaryTagHeader.trim())
                || "canary".equalsIgnoreCase(canaryTagHeader.trim()))) {
            return new RouteDecision(CanaryStatus.TARGET_CANARY, 0, "HEADER_FORCE_CANARY");
        }

        // 2. 基于用户标识的 0~99 确定性哈希粘性分桶
        if (userId != null && !userId.isBlank()) {
            int bucket = computeStickyBucket(projectKey, userId.trim());
            String target = bucket < canaryWeight
                    ? CanaryStatus.TARGET_CANARY
                    : CanaryStatus.TARGET_STABLE;
            return new RouteDecision(target, bucket, "CONSISTENT_HASH_BUCKET");
        }

        // 3. 无用户标识请求：无锁原子递增平滑取模
        int bucket = (int) Math.floorMod(anonymousSequence.getAndIncrement(), 100L);
        String target = bucket < canaryWeight
                ? CanaryStatus.TARGET_CANARY
                : CanaryStatus.TARGET_STABLE;
        return new RouteDecision(target, bucket, "ATOMIC_ROUND_ROBIN");
    }

    /**
     * 计算 0 ~ 99 确定性分桶号 (基于硬件加速 CRC32，分布均匀且跨进程稳定)
     */
    public int computeStickyBucket(String projectKey, String userId) {
        String key = (projectKey == null ? "" : projectKey) + ":" + userId;
        CRC32 crc32 = new CRC32();
        byte[] bytes = key.getBytes(StandardCharsets.UTF_8);
        crc32.update(bytes, 0, bytes.length);
        return Math.floorMod((int) crc32.getValue(), 100);
    }
}
