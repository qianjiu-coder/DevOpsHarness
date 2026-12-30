package com.xfg.demo;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executors;

/**
 * 真实独立运行的订单计费微服务进程
 *
 * 启动示例：
 *   稳定基线实例 (9081): java -jar target/demo-order-service.jar --port=9081 --version=v1.0.0
 *   金丝雀新实例 (9082): java -jar target/demo-order-service.jar --port=9082 --version=v1.1.0
 *   带缺陷金丝雀 (9082): java -Dorder.bug.nullCoupon=true -jar target/demo-order-service.jar --port=9082 --version=v1.1.0-rc1
 */
public class OrderServiceMain {

    public static void main(String[] args) throws Exception {
        Map<String, String> argMap = parseArgs(args);
        int port = Integer.parseInt(argMap.getOrDefault("port",
                System.getProperty("server.port", "9081")));
        String version = argMap.getOrDefault("version",
                System.getProperty("app.version", "v1.0.0"));
        boolean nullCouponBug = Boolean.parseBoolean(argMap.getOrDefault("nullCouponBug",
                System.getProperty("order.bug.nullCoupon", "false")));

        long pid = ProcessHandle.current().pid();
        long startTimeMs = System.currentTimeMillis();
        OrderPricingCalculator calculator = new OrderPricingCalculator();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 128);
        server.setExecutor(Executors.newFixedThreadPool(8));

        // 1. 真实健康存活探针接口: GET /health
        server.createContext("/health", exchange -> {
            long uptimeMs = System.currentTimeMillis() - startTimeMs;
            String json = String.format(
                    "{\"status\":\"UP\",\"service\":\"demo-order-service\",\"version\":\"%s\",\"pid\":%d,\"port\":%d,\"uptimeMs\":%d}",
                    escapeJson(version), pid, port, uptimeMs);
            writeResponse(exchange, 200, json);
        });

        // 2. 真实业务计费接口: GET /api/orders/quote?sku=SKU_101&qty=2&coupon=VIP90
        server.createContext("/api/orders/quote", exchange -> {
            try {
                Map<String, String> query = parseQuery(exchange.getRequestURI().getRawQuery());
                String sku = query.getOrDefault("sku", "SKU_101");
                int qty = Integer.parseInt(query.getOrDefault("qty", "2"));
                String coupon = query.get("coupon");

                int payableCents = calculator.calculatePayableCents(sku, qty, coupon, nullCouponBug);
                String json = String.format(
                        "{\"code\":200,\"sku\":\"%s\",\"qty\":%d,\"payableCents\":%d,\"version\":\"%s\",\"pid\":%d,\"port\":%d,\"timestamp\":\"%s\"}",
                        escapeJson(sku), qty, payableCents, escapeJson(version), pid, port, Instant.now());
                writeResponse(exchange, 200, json);
            } catch (IllegalArgumentException badReq) {
                String json = String.format("{\"code\":400,\"error\":\"%s\",\"version\":\"%s\",\"pid\":%d,\"port\":%d}",
                        escapeJson(badReq.getMessage()), escapeJson(version), pid, port);
                writeResponse(exchange, 400, json);
            } catch (Throwable ex) {
                ex.printStackTrace(System.err);
                String stackFirstLines = extractTopStack(ex, 4);
                String json = String.format(
                        "{\"code\":500,\"error\":\"Internal Server Error\",\"exception\":\"%s\",\"version\":\"%s\",\"pid\":%d,\"port\":%d}",
                        escapeJson(stackFirstLines), escapeJson(version), pid, port);
                writeResponse(exchange, 500, json);
            }
        });

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            System.out.println("[demo-order-service] Shutting down PID=" + pid + " on port=" + port);
            server.stop(0);
        }));

        server.start();
        System.out.printf("[demo-order-service] Started version=%s pid=%d listening on http://127.0.0.1:%d (nullCouponBug=%s)%n",
                version, pid, port, nullCouponBug);
    }

    private static void writeResponse(HttpExchange exchange, int status, String jsonBody) throws IOException {
        byte[] bytes = jsonBody.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static Map<String, String> parseArgs(String[] args) {
        Map<String, String> map = new HashMap<>();
        if (args == null) return map;
        for (String arg : args) {
            if (arg != null && arg.startsWith("--") && arg.contains("=")) {
                int idx = arg.indexOf('=');
                map.put(arg.substring(2, idx).trim(), arg.substring(idx + 1).trim());
            }
        }
        return map;
    }

    private static Map<String, String> parseQuery(String rawQuery) {
        Map<String, String> map = new HashMap<>();
        if (rawQuery == null || rawQuery.isBlank()) return map;
        for (String pair : rawQuery.split("&")) {
            int idx = pair.indexOf('=');
            if (idx > 0) {
                String k = URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8);
                String v = URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8);
                map.put(k, v);
            }
        }
        return map;
    }

    private static String extractTopStack(Throwable ex, int maxFrames) {
        StringWriter sw = new StringWriter();
        ex.printStackTrace(new PrintWriter(sw));
        String[] lines = sw.toString().split("\r?\n");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(lines.length, maxFrames); i++) {
            if (i > 0) sb.append(" | ");
            sb.append(lines[i].trim());
        }
        return sb.toString();
    }

    private static String escapeJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", " ")
                .replace("\r", "");
    }
}
