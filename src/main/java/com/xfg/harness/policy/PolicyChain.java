package com.xfg.harness.policy;

/**
 * 责任链推进器接口（类似 Servlet FilterChain / Netty ChannelPipeline）
 * - 当前策略节点校验为 PASS 或 REQUIRE_APPROVAL 时调用 proceed(context) 继续向下传递；
 * - 当前策略节点判定为 BLOCK 时直接返回，不再调用 proceed(context)，实现硬门禁短路拦截！
 */
public interface PolicyChain {

    void proceed(PolicyContext context);
}
