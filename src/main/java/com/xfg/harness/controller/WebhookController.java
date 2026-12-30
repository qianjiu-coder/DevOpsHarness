package com.xfg.harness.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xfg.harness.common.Result;
import com.xfg.harness.entity.Project;
import com.xfg.harness.git.WebhookSignatureVerifier;
import com.xfg.harness.service.PipelineRunService;
import com.xfg.harness.service.ProjectService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 真实 Git Webhook 自动构建触发网关 (兼容 GitHub / GitLab / Gitee Push 事件)
 *
 * 接入地址: POST /api/webhook/git/{projectName}
 */
@RestController
@RequestMapping("/api/webhook")
public class WebhookController {

    private static final Logger log = LoggerFactory.getLogger(WebhookController.class);
    private static final String ZERO_SHA = "0000000000000000000000000000000000000000";

    private final ProjectService projectService;
    private final PipelineRunService pipelineRunService;
    private final WebhookSignatureVerifier signatureVerifier;
    private final ObjectMapper objectMapper;

    public WebhookController(ProjectService projectService,
                             PipelineRunService pipelineRunService,
                             WebhookSignatureVerifier signatureVerifier,
                             ObjectMapper objectMapper) {
        this.projectService = projectService;
        this.pipelineRunService = pipelineRunService;
        this.signatureVerifier = signatureVerifier;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/git/{projectName}")
    public Result<Map<String, Object>> handleGitWebhook(
            @PathVariable String projectName,
            @RequestBody(required = false) byte[] rawBody,
            @RequestHeader(value = "X-GitHub-Event", required = false) String githubEvent,
            @RequestHeader(value = "X-Gitlab-Event", required = false) String gitlabEvent,
            @RequestHeader(value = "X-Hub-Signature-256", required = false) String githubSig256,
            @RequestHeader(value = "X-Gitlab-Token", required = false) String gitlabToken,
            @RequestHeader(value = "X-Harness-Token", required = false) String harnessToken) throws Exception {

        Project project = projectService.getProjectByName(projectName);
        byte[] safeBody = rawBody != null ? rawBody : new byte[0];

        // 1. 恒定时间验签 (HMAC-SHA256 或 Secret Token)
        signatureVerifier.verifyOrThrow(
                project.getWebhookSecret(), safeBody, githubSig256, gitlabToken, harnessToken);

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("project", project.getName());

        // 2. 响应 GitHub 初次配置 Webhook 时的 Ping 连通性握手事件
        if ("ping".equalsIgnoreCase(githubEvent)) {
            resp.put("triggered", false);
            resp.put("action", "PONG");
            resp.put("reason", "GitHub Webhook 连通性与签名校验成功");
            return Result.success(resp);
        }

        JsonNode payload = safeBody.length > 0
                ? objectMapper.readTree(new String(safeBody, StandardCharsets.UTF_8))
                : objectMapper.createObjectNode();

        // 3. 过滤分支删除事件
        String afterSha = firstNonBlank(
                payload.path("after").asText(null),
                payload.path("checkout_sha").asText(null));
        if (payload.path("deleted").asBoolean(false) || ZERO_SHA.equals(afterSha)) {
            resp.put("triggered", false);
            resp.put("reason", "检测到远程分支删除事件，跳过构建触发");
            return Result.success(resp);
        }

        // 4. 解析推送目标分支并比对项目监控分支
        String ref = payload.path("ref").asText("");
        String pushedBranch = ref.startsWith("refs/heads/")
                ? ref.substring("refs/heads/".length())
                : (ref.isBlank() ? project.getGitBranch() : ref);

        String targetBranch = (project.getGitBranch() != null && !project.getGitBranch().isBlank())
                ? project.getGitBranch().trim() : "master";
        if (pushedBranch != null && !pushedBranch.equals(targetBranch)) {
            resp.put("triggered", false);
            resp.put("pushedBranch", pushedBranch);
            resp.put("targetBranch", targetBranch);
            resp.put("reason", String.format("推送分支 [%s] 与项目监控分支 [%s] 不匹配，已自动过滤",
                    pushedBranch, targetBranch));
            return Result.success(resp);
        }

        // 5. 提取 Commit SHA、提交说明与推送人
        String shortSha = (afterSha != null && afterSha.length() > 7)
                ? afterSha.substring(0, 7) : afterSha;
        String commitMsg = extractCommitMessage(payload);
        String pusher = extractPusher(payload);
        String triggerSource = "WEBHOOK:" + pusher;

        Long runId = pipelineRunService.triggerWebhookRun(
                project.getId(), targetBranch, shortSha, commitMsg, triggerSource);

        log.info("[Git Webhook 触发构建] project={}, runId={}, branch={}, sha={}, pusher={}, event={}",
                project.getName(), runId, targetBranch, shortSha, pusher,
                githubEvent != null ? githubEvent : gitlabEvent);

        resp.put("triggered", true);
        resp.put("runId", runId);
        resp.put("branch", targetBranch);
        resp.put("commitSha", shortSha);
        resp.put("commitMessage", commitMsg);
        resp.put("triggerBy", triggerSource);
        return Result.success(resp);
    }

    private String extractCommitMessage(JsonNode payload) {
        String headMsg = payload.path("head_commit").path("message").asText(null);
        if (headMsg != null && !headMsg.isBlank()) {
            return firstLine(headMsg);
        }
        JsonNode commits = payload.path("commits");
        if (commits.isArray() && !commits.isEmpty()) {
            String lastMsg = commits.get(commits.size() - 1).path("message").asText(null);
            if (lastMsg != null && !lastMsg.isBlank()) {
                return firstLine(lastMsg);
            }
        }
        return null;
    }

    private String extractPusher(JsonNode payload) {
        String p = firstNonBlank(
                payload.path("pusher").path("name").asText(null),
                payload.path("user_username").asText(null),
                payload.path("user_name").asText(null),
                payload.path("sender").path("login").asText(null)
        );
        return (p == null || p.isBlank()) ? "git-push" : p.trim();
    }

    private String firstLine(String text) {
        String line = text.split("\r?\n", 2)[0].trim();
        return line.length() > 240 ? line.substring(0, 240) + "..." : line;
    }

    private String firstNonBlank(String... values) {
        if (values == null) return null;
        for (String v : values) {
            if (v != null && !v.isBlank() && !"null".equalsIgnoreCase(v)) {
                return v.trim();
            }
        }
        return null;
    }
}
