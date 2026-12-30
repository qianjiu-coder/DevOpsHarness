package com.xfg.harness.controller;

import com.xfg.harness.canary.CanaryRouteResult;
import com.xfg.harness.service.CanaryReleaseService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 真七层 HTTP 反向代理透明网关入口
 *
 * 业务调用方直接请求: ANY http://localhost:8080/api/proxy/{projectId}/**
 * 示例:
 *   curl -i -H "X-User-Id: user_88" "http://localhost:8080/api/proxy/11/api/orders/quote?sku=SKU_101&qty=2"
 *
 * 网关自动按当前活跃灰度权重 + CRC32 一致性哈希分桶转发至真实上游 :9081 或 :9082 端口，
 * 原样透传上游真实 HTTP 状态码与响应体，并在响应头附带路由命中信息与熔断状态！
 */
@RestController
@RequestMapping("/api/proxy")
public class CanaryReverseProxyController {

    private final CanaryReleaseService canaryReleaseService;

    public CanaryReverseProxyController(CanaryReleaseService canaryReleaseService) {
        this.canaryReleaseService = canaryReleaseService;
    }

    @RequestMapping("/{projectId}/**")
    public ResponseEntity<String> proxyTraffic(
            @PathVariable Long projectId,
            @RequestBody(required = false) byte[] requestBody,
            HttpServletRequest request) {

        String prefix = "/api/proxy/" + projectId;
        String rawUri = request.getRequestURI();
        String subPath = rawUri.length() > prefix.length() ? rawUri.substring(prefix.length()) : "/";
        if (subPath.isEmpty()) {
            subPath = "/";
        }
        String query = request.getQueryString();
        String pathAndQuery = (query != null && !query.isBlank()) ? (subPath + "?" + query) : subPath;

        Map<String, String> forwardHeaders = new LinkedHashMap<>();
        Enumeration<String> headerNames = request.getHeaderNames();
        while (headerNames != null && headerNames.hasMoreElements()) {
            String name = headerNames.nextElement();
            forwardHeaders.put(name, request.getHeader(name));
        }

        String userId = request.getHeader("X-User-Id");
        if (userId == null || userId.isBlank()) {
            userId = request.getParameter("userId");
        }
        String canaryTag = request.getHeader("X-Canary-Tag");

        CanaryRouteResult routed = canaryReleaseService.proxyHttpRequest(
                projectId, request.getMethod(), pathAndQuery, userId, canaryTag, forwardHeaders, requestBody);

        HttpHeaders respHeaders = new HttpHeaders();
        String ct = (routed.getContentType() != null && !routed.getContentType().isBlank())
                ? routed.getContentType() : MediaType.APPLICATION_JSON_VALUE;
        try {
            respHeaders.setContentType(MediaType.parseMediaType(ct));
        } catch (Exception e) {
            respHeaders.setContentType(MediaType.APPLICATION_JSON);
        }
        respHeaders.set("X-Harness-Target-Group", routed.getTargetGroup());
        respHeaders.set("X-Harness-Upstream-Url", routed.getUpstreamUrl());
        respHeaders.set("X-Harness-Served-Version", routed.getServedVersion() != null ? routed.getServedVersion() : "-");
        if (routed.getServedPid() != null) {
            respHeaders.set("X-Harness-Served-Pid", String.valueOf(routed.getServedPid()));
        }
        respHeaders.set("X-Harness-Hash-Bucket", String.valueOf(routed.getHashBucket()));
        respHeaders.set("X-Harness-Canary-Weight", String.valueOf(routed.getActiveCanaryWeight()));
        respHeaders.set("X-Harness-Latency-Ms", String.valueOf(routed.getLatencyMs()));
        respHeaders.set("X-Harness-Auto-Rollback", String.valueOf(routed.isAutoRollbackTriggered()));

        return ResponseEntity
                .status(routed.getHttpStatus() > 0 ? routed.getHttpStatus() : 502)
                .headers(respHeaders)
                .body(routed.getResponseBody());
    }
}
