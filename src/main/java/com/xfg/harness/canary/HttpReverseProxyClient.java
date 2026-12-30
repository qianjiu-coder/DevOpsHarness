package com.xfg.harness.canary;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 真实七层 HTTP 反向代理转发客户端 (基于 JDK 17 标准 HttpClient 转发真实 TCP 请求至上游实例)
 *
 * 网关错误分类准则（对齐 Nginx / Envoy 生产网关语义）：
 * - HTTP 200 ~ 499：正常返回或客户端业务参数错误 (4xx)，不计入上游服务实例崩溃/5xx 故障率；
 * - HTTP 500 ~ 599：上游服务抛出未捕获异常或内部故障，计入服务端 5xx 错误；
 * - ConnectException / IOException：上游进程崩溃退出或端口未监听，映射为 HTTP 502 Bad Gateway 并计入服务端错误；
 * - HttpTimeoutException：上游响应超阈值，映射为 HTTP 504 Gateway Timeout 并计入服务端错误。
 */
@Component
public class HttpReverseProxyClient {

    /** RFC 7230 规定反向代理禁止直接透传的逐跳头 (Hop-by-Hop Headers) */
    private static final Set<String> RESTRICTED_HOP_HEADERS = Set.of(
            "host", "connection", "content-length", "transfer-encoding",
            "keep-alive", "upgrade", "expect", "te", "trailer", "proxy-authenticate", "proxy-authorization"
    );

    @Value("${harness.canary.proxy-timeout-ms:3000}")
    private long proxyTimeoutMs = 3000L;

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    public HttpReverseProxyClient(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(1500))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    public record UpstreamResponse(
            String fullUrl,
            int statusCode,
            String body,
            String contentType,
            long latencyMs,
            boolean serverError,
            String errorSummary,
            Long reportedPid,
            String reportedVersion
    ) {
    }

    public UpstreamResponse forward(String baseUpstreamUrl,
                                    String method,
                                    String pathAndQuery,
                                    Map<String, String> headers,
                                    byte[] requestBody) {
        String cleanBase = baseUpstreamUrl.trim();
        while (cleanBase.endsWith("/")) {
            cleanBase = cleanBase.substring(0, cleanBase.length() - 1);
        }
        String cleanPath = (pathAndQuery == null || pathAndQuery.isBlank()) ? "/" : pathAndQuery.trim();
        if (!cleanPath.startsWith("/")) {
            cleanPath = "/" + cleanPath;
        }
        String targetUrl = cleanBase + cleanPath;
        String httpMethod = (method == null || method.isBlank()) ? "GET" : method.trim().toUpperCase();

        long startNs = System.nanoTime();
        try {
            HttpRequest.BodyPublisher publisher = (requestBody != null && requestBody.length > 0
                    && !"GET".equals(httpMethod) && !"HEAD".equals(httpMethod))
                    ? HttpRequest.BodyPublishers.ofByteArray(requestBody)
                    : HttpRequest.BodyPublishers.noBody();

            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(targetUrl))
                    .timeout(Duration.ofMillis(Math.max(500L, proxyTimeoutMs)))
                    .method(httpMethod, publisher)
                    .header("X-Forwarded-By", "MiniHarness-L7-Gateway");

            if (headers != null) {
                headers.forEach((k, v) -> {
                    if (k != null && v != null && !RESTRICTED_HOP_HEADERS.contains(k.toLowerCase())) {
                        try {
                            builder.header(k, v);
                        } catch (IllegalArgumentException ignored) {
                        }
                    }
                });
            }

            HttpResponse<String> resp = httpClient.send(
                    builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            long latencyMs = Math.max(1L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs));
            int status = resp.statusCode();
            String body = resp.body() != null ? resp.body() : "";
            String contentType = resp.headers().firstValue("Content-Type")
                    .orElse("application/json; charset=UTF-8");

            Long pid = null;
            String ver = null;
            if (body.trim().startsWith("{")) {
                try {
                    JsonNode json = objectMapper.readTree(body);
                    if (json.hasNonNull("pid")) pid = json.get("pid").asLong();
                    if (json.hasNonNull("version")) ver = json.get("version").asText();
                } catch (Exception ignored) {
                }
            }

            boolean is5xx = status >= 500;
            String errSummary = is5xx
                    ? String.format("上游真实 HTTP %d [%s] -> %s", status, targetUrl, body)
                    : null;

            return new UpstreamResponse(
                    targetUrl, status, body, contentType, latencyMs, is5xx, errSummary, pid, ver);

        } catch (HttpTimeoutException te) {
            long latencyMs = Math.max(1L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs));
            String msg = String.format("HTTP 504 Gateway Timeout: 上游实例 [%s] 响应超过 %dms", targetUrl, proxyTimeoutMs);
            return new UpstreamResponse(targetUrl, 504,
                    "{\"code\":504,\"error\":\"" + msg + "\"}",
                    "application/json; charset=UTF-8", latencyMs, true, msg, null, null);
        } catch (ConnectException ce) {
            long latencyMs = Math.max(1L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs));
            String msg = String.format("HTTP 502 Bad Gateway: 无法连接上游实例 [%s]（连接被拒绝或进程已退出）", targetUrl);
            return new UpstreamResponse(targetUrl, 502,
                    "{\"code\":502,\"error\":\"" + msg + "\"}",
                    "application/json; charset=UTF-8", latencyMs, true, msg, null, null);
        } catch (Exception ex) {
            long latencyMs = Math.max(1L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs));
            String msg = String.format("HTTP 502 Bad Gateway: 转发至 [%s] 发生网络异常 (%s: %s)",
                    targetUrl, ex.getClass().getSimpleName(), ex.getMessage());
            return new UpstreamResponse(targetUrl, 502,
                    "{\"code\":502,\"error\":\"Upstream IO Error\"}",
                    "application/json; charset=UTF-8", latencyMs, true, msg, null, null);
        }
    }
}
