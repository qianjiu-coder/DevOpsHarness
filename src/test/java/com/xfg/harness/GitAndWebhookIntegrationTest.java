package com.xfg.harness;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xfg.harness.common.Result;
import com.xfg.harness.controller.WebhookController;
import com.xfg.harness.entity.Project;
import com.xfg.harness.git.GitRevisionSnapshot;
import com.xfg.harness.git.GitWorkspaceManager;
import com.xfg.harness.git.WebhookSignatureVerifier;
import com.xfg.harness.service.PipelineRunService;
import com.xfg.harness.service.ProjectService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 真 Git 仓库克隆/增量拉取、Commit SHA 采集与 GitHub/GitLab Webhook HMAC 验签触发集成测试
 */
class GitAndWebhookIntegrationTest {

    @TempDir
    Path tempRoot;

    private final GitWorkspaceManager gitManager = new GitWorkspaceManager();
    private final WebhookSignatureVerifier verifier = new WebhookSignatureVerifier();

    @Test
    void shouldCloneAndIncrementalPullRealGitRepositoryAndCaptureCommitSha() throws Exception {
        Path originDir = tempRoot.resolve("origin-repo");
        Path cloneWorkDir = tempRoot.resolve("workspace-checkout");
        Files.createDirectories(originDir);

        // 1. 初始化真实的源 Git 仓库并提交第 1 个版本
        execGit(originDir.toFile(), List.of("git", "init", "-b", "master"));
        execGit(originDir.toFile(), List.of("git", "config", "user.name", "ci-bot"));
        execGit(originDir.toFile(), List.of("git", "config", "user.email", "ci@harness.local"));
        Files.writeString(originDir.resolve("README.md"), "v1.0.0 initial", StandardCharsets.UTF_8);
        execGit(originDir.toFile(), List.of("git", "add", "."));
        execGit(originDir.toFile(), List.of("git", "commit", "-m", "feat: init order pricing v1"));

        Project proj = new Project();
        proj.setName("order-pricing-service");
        proj.setGitRepoUrl(originDir.toFile().getAbsolutePath());
        proj.setGitBranch("master");
        proj.setWorkDir(cloneWorkDir.toFile().getAbsolutePath());

        // 2. 首次执行：真实触发 git clone 并提取 Commit SHA
        GitRevisionSnapshot firstSnap = gitManager.prepareAndInspectWorkspace(proj, line -> {});
        Assertions.assertTrue(firstSnap.isGitRepository());
        Assertions.assertEquals("master", firstSnap.getBranch());
        Assertions.assertNotNull(firstSnap.getCommitSha());
        Assertions.assertEquals(7, firstSnap.getCommitSha().length());
        Assertions.assertEquals("feat: init order pricing v1", firstSnap.getCommitMessage());
        Assertions.assertTrue(Files.exists(cloneWorkDir.resolve("README.md")));

        // 3. 在源仓库提交第 2 个版本，验证第二次构建自动执行增量 git pull --ff-only 更新工作区
        Files.writeString(originDir.resolve("README.md"), "v1.1.0 updated", StandardCharsets.UTF_8);
        execGit(originDir.toFile(), List.of("git", "add", "."));
        execGit(originDir.toFile(), List.of("git", "commit", "-m", "fix: null coupon npe guard"));

        GitRevisionSnapshot secondSnap = gitManager.prepareAndInspectWorkspace(proj, line -> {});
        Assertions.assertNotEquals(firstSnap.getCommitSha(), secondSnap.getCommitSha());
        Assertions.assertEquals("fix: null coupon npe guard", secondSnap.getCommitMessage());
        Assertions.assertEquals("v1.1.0 updated",
                Files.readString(cloneWorkDir.resolve("README.md"), StandardCharsets.UTF_8));
    }

    @Test
    void shouldRejectGitOptionInjectionAndMaskCredentials() {
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> gitManager.validateSafeBranchName("--upload-pack=evil"));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> gitManager.validateSafeRepoUrl("--upload-pack=evil"));

        String masked = GitWorkspaceManager.maskUrlCredentials("https://ghp_secretToken123@github.com/xfg/demo.git");
        Assertions.assertEquals("https://***@github.com/xfg/demo.git", masked);
    }

    @Test
    void shouldVerifyGithubHmacSignatureFilterBranchAndTriggerWebhookRun() throws Exception {
        ProjectService projectService = Mockito.mock(ProjectService.class);
        PipelineRunService runService = Mockito.mock(PipelineRunService.class);
        WebhookController controller =
                new WebhookController(projectService, runService, verifier, new ObjectMapper());

        Project proj = new Project();
        proj.setId(11L);
        proj.setName("order-pricing-service");
        proj.setGitBranch("master");
        proj.setWebhookSecret("my-hmac-secret-2026");

        when(projectService.getProjectByName("order-pricing-service")).thenReturn(proj);
        when(runService.triggerWebhookRun(eq(11L), eq("master"), eq("9f8e7d6"),
                eq("feat: release v1.1.0"), eq("WEBHOOK:qianjiu-coder"))).thenReturn(205L);

        String pushPayload = """
                {
                  "ref": "refs/heads/master",
                  "after": "9f8e7d6c5b4a32109876543210abcdef12345678",
                  "pusher": { "name": "qianjiu-coder" },
                  "head_commit": { "message": "feat: release v1.1.0\\ndetailed body" }
                }
                """;
        byte[] rawBytes = pushPayload.getBytes(StandardCharsets.UTF_8);
        String validSig = "sha256=" + verifier.computeHmacSha256Hex("my-hmac-secret-2026", rawBytes);

        // 1. 合法 HMAC-SHA256 签名 + 匹配分支 -> 自动触发流水线
        Result<Map<String, Object>> okRes = controller.handleGitWebhook(
                "order-pricing-service", rawBytes, "push", null, validSig, null, null);
        Assertions.assertEquals(200, okRes.getCode());
        Assertions.assertEquals(true, okRes.getData().get("triggered"));
        Assertions.assertEquals(205L, okRes.getData().get("runId"));
        Assertions.assertEquals("9f8e7d6", okRes.getData().get("commitSha"));

        // 2. 篡改请求体或错误签名 -> 立即抛出 SecurityException 拦截
        Assertions.assertThrows(SecurityException.class, () -> controller.handleGitWebhook(
                "order-pricing-service", rawBytes, "push", null, "sha256=deadbeef", null, null));

        // 3. 非目标分支 (feature/dev) Push -> 验签通过但自动跳过构建
        String devPayload = """
                { "ref": "refs/heads/feature/dev", "after": "1234567890abcdef" }
                """;
        byte[] devBytes = devPayload.getBytes(StandardCharsets.UTF_8);
        String devSig = "sha256=" + verifier.computeHmacSha256Hex("my-hmac-secret-2026", devBytes);
        Result<Map<String, Object>> skipRes = controller.handleGitWebhook(
                "order-pricing-service", devBytes, "push", null, devSig, null, null);
        Assertions.assertEquals(false, skipRes.getData().get("triggered"));
        verify(runService, times(1)).triggerWebhookRun(any(), any(), any(), any(), any());
        verify(runService, never()).triggerWebhookRun(eq(11L), eq("feature/dev"), any(), any(), any());
    }

    private void execGit(File dir, List<String> cmd) throws Exception {
        Process p = new ProcessBuilder(cmd).directory(dir).redirectErrorStream(true).start();
        Assertions.assertTrue(p.waitFor(10, TimeUnit.SECONDS));
        Assertions.assertEquals(0, p.exitValue());
    }
}
