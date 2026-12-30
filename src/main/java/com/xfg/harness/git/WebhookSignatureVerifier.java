package com.xfg.harness.git;

import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * Git Webhook 签名与密钥恒定时间校验器
 *
 * 兼容三大主流代码托管平台协议：
 * 1. GitHub / Gitee HMAC-SHA256 签名头: `X-Hub-Signature-256: sha256=<hex>`
 * 2. GitLab Secret Token 头: `X-Gitlab-Token: <secret>`
 * 3. 平台通用 Token 头: `X-Harness-Token: <secret>`
 *
 * 安全细节：全部采用 MessageDigest.isEqual 恒定时间字节比对，杜绝计时侧信道攻击 (Timing Side-Channel Attack)。
 */
@Component
public class WebhookSignatureVerifier {

    private static final String HMAC_SHA256 = "HmacSHA256";

    public void verifyOrThrow(String configuredSecret,
                              byte[] rawBody,
                              String githubSignature256,
                              String gitlabToken,
                              String harnessToken) {
        if (configuredSecret == null || configuredSecret.isBlank()) {
            // 项目未设置密钥时允许免密触发（适用于内网隔离环境）
            return;
        }
        String secret = configuredSecret.trim();

        // 1. 优先校验 GitHub / Gitee 标准 HMAC-SHA256 请求体签名
        if (githubSignature256 != null && !githubSignature256.isBlank()) {
            String header = githubSignature256.trim();
            if (!header.startsWith("sha256=")) {
                throw new SecurityException("Webhook 签名格式错误：缺少 sha256= 前缀");
            }
            String providedHex = header.substring("sha256=".length()).trim().toLowerCase();
            String expectedHex = computeHmacSha256Hex(secret, rawBody != null ? rawBody : new byte[0]);
            if (!constantTimeEquals(expectedHex, providedHex)) {
                throw new SecurityException("Webhook HMAC-SHA256 签名校验不通过，拒绝未授权触发");
            }
            return;
        }

        // 2. 校验 GitLab Token 或通用 Harness Token
        String candidateToken = (gitlabToken != null && !gitlabToken.isBlank())
                ? gitlabToken.trim()
                : (harnessToken != null ? harnessToken.trim() : "");
        if (!candidateToken.isEmpty()) {
            if (!constantTimeEquals(secret, candidateToken)) {
                throw new SecurityException("Webhook Secret Token 校验不通过，拒绝未授权触发");
            }
            return;
        }

        throw new SecurityException("该项目已配置 Webhook 密钥，请求缺少 X-Hub-Signature-256 或 X-Gitlab-Token 鉴权头");
    }

    public String computeHmacSha256Hex(String secret, byte[] payload) {
        try {
            Mac mac = Mac.getInstance(HMAC_SHA256);
            SecretKeySpec keySpec = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_SHA256);
            mac.init(keySpec);
            byte[] digest = mac.doFinal(payload);
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new IllegalStateException("计算 HMAC-SHA256 签名异常", e);
        }
    }

    private boolean constantTimeEquals(String a, String b) {
        byte[] aBytes = a.getBytes(StandardCharsets.UTF_8);
        byte[] bBytes = b.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(aBytes, bBytes);
    }
}
