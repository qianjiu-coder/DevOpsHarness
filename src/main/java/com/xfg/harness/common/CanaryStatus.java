package com.xfg.harness.common;

/**
 * 金丝雀灰度发布单生命周期状态常量 (Week 3)
 */
public final class CanaryStatus {

    /** 正在按权重(如 5%)分流并实时监测 5xx 错误率与延迟 */
    public static final String CANARY_RUNNING = "CANARY_RUNNING";

    /** 灰度观测期指标健康达标，已完成 100% 流量切换并晋升为新基线稳定版 */
    public static final String PROMOTED = "PROMOTED";

    /** 灰度错误率突破红线阈值或人工紧急干预，已毫秒级将灰度权重清零切回基线版本 */
    public static final String ROLLED_BACK = "ROLLED_BACK";

    /** 路由目标实例标识：线上基线稳定版 */
    public static final String TARGET_STABLE = "STABLE";

    /** 路由目标实例标识：金丝雀待验证新版 */
    public static final String TARGET_CANARY = "CANARY";

    private CanaryStatus() {
    }
}
