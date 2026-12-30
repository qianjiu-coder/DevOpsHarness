package com.xfg.harness.controller;

import com.xfg.harness.canary.CanaryRouteResult;
import com.xfg.harness.common.Result;
import com.xfg.harness.entity.CanaryRelease;
import com.xfg.harness.service.CanaryReleaseService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 金丝雀反向代理管控、真实流量拨测与动态调权/转正/回滚 Controller
 */
@RestController
@RequestMapping("/api/canary")
public class CanaryController {

    private final CanaryReleaseService canaryReleaseService;

    public CanaryController(CanaryReleaseService canaryReleaseService) {
        this.canaryReleaseService = canaryReleaseService;
    }

    /**
     * 结构化网关路由探测接口（底层走真实 HttpClient 反向代理请求上游实例，返回完整路由元数据与真实上游响应体）
     */
    @GetMapping("/gateway/{projectId}")
    public Result<CanaryRouteResult> gatewayInspect(
            @PathVariable Long projectId,
            @RequestParam(required = false) String userId,
            @RequestParam(required = false) String path,
            @RequestHeader(value = "X-Canary-Tag", required = false) String canaryTagHeader) {
        return Result.success(
                canaryReleaseService.routeGatewayRequest(projectId, userId, canaryTagHeader, path));
    }

    @GetMapping("/runs/{runId}")
    public Result<CanaryRelease> getByRunId(@PathVariable Long runId) {
        return Result.success(canaryReleaseService.getCanaryByRunId(runId));
    }

    /**
     * 向真实反向代理网关注入一批真实 HTTP 请求，验证双端口分流与真实 5xx 熔断回滚
     */
    @PostMapping("/releases/{releaseId}/inject")
    public Result<Map<String, Object>> injectRealTraffic(
            @PathVariable Long releaseId,
            @RequestParam(defaultValue = "50") int requests,
            @RequestParam(required = false) String path) {
        return Result.success(canaryReleaseService.sendRealHttpTrafficBatch(releaseId, requests, path));
    }

    @PostMapping("/releases/{releaseId}/weight")
    public Result<CanaryRelease> adjustWeight(@PathVariable Long releaseId,
                                              @RequestParam int weight) {
        return Result.success(canaryReleaseService.adjustCanaryWeight(releaseId, weight));
    }

    @PostMapping("/releases/{releaseId}/promote")
    public Result<CanaryRelease> promote(@PathVariable Long releaseId,
                                         @RequestParam(defaultValue = "架构师-张工") String operator) {
        return Result.success(canaryReleaseService.manualPromote(releaseId, operator));
    }

    @PostMapping("/releases/{releaseId}/rollback")
    public Result<CanaryRelease> rollback(@PathVariable Long releaseId,
                                          @RequestParam(defaultValue = "值班SRE-王工") String operator,
                                          @RequestParam(required = false) String reason) {
        return Result.success(canaryReleaseService.manualRollback(releaseId, operator, reason));
    }
}
