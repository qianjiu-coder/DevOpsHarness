package com.xfg.harness.service;

import com.xfg.harness.canary.CanaryRouteResult;
import com.xfg.harness.deploy.InstanceStatusSnapshot;
import com.xfg.harness.entity.CanaryRelease;
import com.xfg.harness.entity.Project;

import java.util.Map;
import java.util.function.Consumer;

/**
 * 真七层 HTTP 反向代理灰度分流、SLO 实时监控与故障杀进程回滚业务接口
 */
public interface CanaryReleaseService {

    /**
     * 在双实例就绪后启动 Stage 2 真实 HTTP 反代灰度观测：
     * 5% 流量转发至真实 canaryUrl，95% 转发至真实 stableUrl；
     * 若真实 HTTP 5xx/502/504 错误率突破红线则立即切回 0% 并强杀故障金丝雀进程，否则阶梯转正并执行零停机基线滚动交接。
     */
    CanaryRelease runPipelineCanaryStage(Long runId,
                                         Project project,
                                         InstanceStatusSnapshot baselineInstance,
                                         InstanceStatusSnapshot canaryInstance,
                                         Consumer<String> lineLogger);

    /**
     * 真七层 HTTP 反向代理网关转发入口：支持任意 HTTP 方法、子路径、Query 参数、请求头与请求体
     */
    CanaryRouteResult proxyHttpRequest(Long projectId,
                                       String method,
                                       String pathAndQuery,
                                       String userId,
                                       String canaryTagHeader,
                                       Map<String, String> headers,
                                       byte[] requestBody);

    /**
     * 向项目的默认业务路径发起一次真实 HTTP 反代路由探测
     */
    CanaryRouteResult routeGatewayRequest(Long projectId,
                                          String userId,
                                          String canaryTagHeader,
                                          String customPath);

    /**
     * 向真实反向代理网关并发/批量发起 N 次真实 HTTP 请求脉冲，实测双端口流量分摊与异常熔断
     */
    Map<String, Object> sendRealHttpTrafficBatch(Long releaseId, int requestCount, String customPath);

    /**
     * 动态调整金丝雀反向代理分流权重 (1% ~ 99%)
     */
    CanaryRelease adjustCanaryWeight(Long releaseId, int newWeight);

    /**
     * 人工确认灰度指标正常，立即执行 100% 全量转正与基线零停机滚动升级
     */
    CanaryRelease manualPromote(Long releaseId, String operator);

    /**
     * 人工紧急回滚：立即将网关权重清零 (0%) 并强杀下线金丝雀进程
     */
    CanaryRelease manualRollback(Long releaseId, String operator, String reason);

    CanaryRelease getCanaryByRunId(Long runId);

    CanaryRelease getCanaryById(Long releaseId);
}
