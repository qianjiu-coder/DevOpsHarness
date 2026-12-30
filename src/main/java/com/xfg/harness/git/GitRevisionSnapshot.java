package com.xfg.harness.git;

/**
 * 构建工作区真实 Git 版本快照
 */
public class GitRevisionSnapshot {

    private final boolean gitRepository;
    private final String branch;
    private final String commitSha;
    private final String commitAuthor;
    private final String commitMessage;

    public GitRevisionSnapshot(boolean gitRepository,
                               String branch,
                               String commitSha,
                               String commitAuthor,
                               String commitMessage) {
        this.gitRepository = gitRepository;
        this.branch = branch;
        this.commitSha = commitSha;
        this.commitAuthor = commitAuthor;
        this.commitMessage = commitMessage;
    }

    public static GitRevisionSnapshot nonGit() {
        return new GitRevisionSnapshot(false, null, null, null, null);
    }

    public boolean isGitRepository() {
        return gitRepository;
    }

    public String getBranch() {
        return branch;
    }

    public String getCommitSha() {
        return commitSha;
    }

    public String getCommitAuthor() {
        return commitAuthor;
    }

    public String getCommitMessage() {
        return commitMessage;
    }
}
