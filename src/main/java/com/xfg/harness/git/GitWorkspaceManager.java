package com.xfg.harness.git;

import com.xfg.harness.entity.Project;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * 真实 Git 代码仓库检出与版本溯源管理器
 *
 * 核心能力：
 * 1. 自动克隆与增量拉取：若项目配置了 gitRepoUrl，首次构建自动执行 `git clone --branch <branch>`，
 *    后续构建自动执行 `git fetch` + `git checkout` + `git pull --ff-only`；
 * 2. 防参数注入与凭据脱敏：严格拦截以 `-` 开头的恶意分支名或 URL（防范 `--upload-pack` 命令注入），日志自动掩码 URL 中的 Token/密码；
 * 3. 真实 Commit 溯源：无论远程克隆还是本地已有 Git 仓库，均自动提取真实分支名、短 Commit SHA、作者与提交信息落盘至 t_pipeline_run。
 */
@Component
public class GitWorkspaceManager {

    private static final Logger log = LoggerFactory.getLogger(GitWorkspaceManager.class);

    private static final Pattern SAFE_BRANCH_PATTERN =
            Pattern.compile("^[a-zA-Z0-9][a-zA-Z0-9._/-]{0,63}$");

    private static final long GIT_NETWORK_TIMEOUT_SECONDS = 120L;
    private static final long GIT_LOCAL_TIMEOUT_SECONDS = 10L;

    public GitRevisionSnapshot prepareAndInspectWorkspace(Project project, Consumer<String> onLine) {
        String rawWorkDir = project.getWorkDir();
        if (rawWorkDir == null || rawWorkDir.isBlank()) {
            throw new IllegalArgumentException("项目工作目录 workDir 不能为空");
        }
        File workDir = new File(rawWorkDir.trim());

        String targetBranch = (project.getGitBranch() != null && !project.getGitBranch().isBlank())
                ? project.getGitBranch().trim() : "master";
        validateSafeBranchName(targetBranch);

        String repoUrl = project.getGitRepoUrl() != null ? project.getGitRepoUrl().trim() : "";
        if (!repoUrl.isEmpty()) {
            validateSafeRepoUrl(repoUrl);
            syncRemoteRepository(repoUrl, targetBranch, workDir, onLine);
        }

        if (!workDir.exists() || !workDir.isDirectory()) {
            return GitRevisionSnapshot.nonGit();
        }

        return inspectLocalRevision(workDir, onLine);
    }

    private void syncRemoteRepository(String repoUrl,
                                      String branch,
                                      File workDir,
                                      Consumer<String> onLine) {
        String maskedUrl = maskUrlCredentials(repoUrl);
        File dotGit = new File(workDir, ".git");

        if (!workDir.exists() || !dotGit.exists()) {
            File parent = workDir.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            emit(onLine, String.format("[GIT-SCM] 正在克隆远程代码仓库: branch=%s | repo=%s -> %s",
                    branch, maskedUrl, workDir.getAbsolutePath()));

            GitCmdResult cloneRes = runGitCommand(
                    parent != null ? parent : new File("."),
                    List.of("git", "clone", "--branch", branch, "--single-branch", repoUrl, workDir.getAbsolutePath()),
                    GIT_NETWORK_TIMEOUT_SECONDS
            );
            if (cloneRes.exitCode() != 0) {
                throw new IllegalStateException("Git 仓库克隆失败 (exitCode=" + cloneRes.exitCode() + "): "
                        + maskUrlCredentials(cloneRes.output()));
            }
            emit(onLine, "[GIT-SCM] 仓库首次克隆完成。");
        } else {
            emit(onLine, String.format("[GIT-SCM] 正在同步仓库最新提交: branch=%s | repo=%s", branch, maskedUrl));

            GitCmdResult fetchRes = runGitCommand(workDir,
                    List.of("git", "fetch", "origin", branch), GIT_NETWORK_TIMEOUT_SECONDS);
            if (fetchRes.exitCode() != 0) {
                throw new IllegalStateException("Git fetch 失败: " + maskUrlCredentials(fetchRes.output()));
            }

            GitCmdResult checkoutRes = runGitCommand(workDir,
                    List.of("git", "checkout", branch), GIT_LOCAL_TIMEOUT_SECONDS);
            if (checkoutRes.exitCode() != 0) {
                throw new IllegalStateException("Git checkout 分支 [" + branch + "] 失败: " + checkoutRes.output());
            }

            GitCmdResult pullRes = runGitCommand(workDir,
                    List.of("git", "pull", "--ff-only", "origin", branch), GIT_NETWORK_TIMEOUT_SECONDS);
            if (pullRes.exitCode() != 0) {
                throw new IllegalStateException("Git pull --ff-only 失败: " + maskUrlCredentials(pullRes.output()));
            }
        }
    }

    public GitRevisionSnapshot inspectLocalRevision(File workDir, Consumer<String> onLine) {
        GitCmdResult shaRes = runGitCommand(workDir,
                List.of("git", "rev-parse", "--short=7", "HEAD"), GIT_LOCAL_TIMEOUT_SECONDS);
        if (shaRes.exitCode() != 0 || shaRes.output().isBlank()) {
            return GitRevisionSnapshot.nonGit();
        }

        String sha = shaRes.output().trim();
        GitCmdResult branchRes = runGitCommand(workDir,
                List.of("git", "rev-parse", "--abbrev-ref", "HEAD"), GIT_LOCAL_TIMEOUT_SECONDS);
        String branch = (branchRes.exitCode() == 0 && !branchRes.output().isBlank())
                ? branchRes.output().trim() : "HEAD";

        String author = "";
        String message = "";
        GitCmdResult logRes = runGitCommand(workDir,
                List.of("git", "log", "-1", "--pretty=format:%an%n%s"), GIT_LOCAL_TIMEOUT_SECONDS);
        if (logRes.exitCode() == 0 && !logRes.output().isBlank()) {
            String[] parts = logRes.output().split("\r?\n", 2);
            author = parts[0].trim();
            if (parts.length > 1) {
                message = truncate(parts[1].trim(), 240);
            }
        }

        emit(onLine, String.format("[GIT-SCM] 代码版本快照锁定: branch=%s | commit=%s | author=%s | msg=\"%s\"",
                branch, sha, author.isEmpty() ? "-" : author, message));
        log.info("[Git版本采集] dir={}, branch={}, sha={}, msg={}", workDir, branch, sha, message);
        return new GitRevisionSnapshot(true, branch, sha, author, message);
    }

    public void validateSafeBranchName(String branch) {
        if (branch == null || branch.isBlank() || branch.startsWith("-")
                || branch.contains("..") || !SAFE_BRANCH_PATTERN.matcher(branch).matches()) {
            throw new IllegalArgumentException("非法的 Git 分支名称: " + branch);
        }
    }

    public void validateSafeRepoUrl(String repoUrl) {
        if (repoUrl == null || repoUrl.isBlank() || repoUrl.startsWith("-")) {
            throw new IllegalArgumentException("非法的 Git 仓库地址: " + repoUrl);
        }
    }

    public static String maskUrlCredentials(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        return text.replaceAll("(https?://)([^/@\\s]+)@", "$1***@");
    }

    private record GitCmdResult(int exitCode, String output) {
    }

    private GitCmdResult runGitCommand(File dir, List<String> command, long timeoutSeconds) {
        try {
            ProcessBuilder pb = new ProcessBuilder(command);
            pb.directory(dir);
            pb.redirectErrorStream(true);
            // 禁用终端交互式密码弹窗，避免无人值守构建线程永久挂死
            pb.environment().put("GIT_TERMINAL_PROMPT", "0");

            Process process = pb.start();
            StringBuilder sb = new StringBuilder();
            Thread reader = new Thread(() -> {
                try (BufferedReader br = new BufferedReader(
                        new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        sb.append(line).append("\n");
                    }
                } catch (Exception ignored) {
                }
            }, "git-scm-reader");
            reader.setDaemon(true);
            reader.start();

            boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            if (!finished) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
                return new GitCmdResult(-1, "Git 命令执行超时 (" + timeoutSeconds + "s)");
            }
            reader.join(2000L);
            return new GitCmdResult(process.exitValue(), sb.toString().trim());
        } catch (Exception e) {
            return new GitCmdResult(-1, e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
        }
    }

    private String truncate(String s, int maxLen) {
        if (s == null || s.length() <= maxLen) {
            return s;
        }
        return s.substring(0, maxLen) + "...";
    }

    private void emit(Consumer<String> onLine, String msg) {
        if (onLine != null) {
            onLine.accept(msg);
        }
    }
}
