package com.xfg.harness.policy.handler;

import com.xfg.harness.policy.PolicyChain;
import com.xfg.harness.policy.PolicyContext;
import com.xfg.harness.policy.ReleasePolicyHandler;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * [门禁节点 3 · Order=30] Git 工作区合规与洁净度门禁
 *
 * 检查工作区是否存在未提交的本地修改：
 * - DEV / STAGING 环境允许本地热改调试，自动放行；
 * - PROD 生产环境若开启 prod-strict-clean-git=true 则硬性 BLOCK，否则自动升级 REQUIRE_APPROVAL 由审批人确认。
 */
@Component
public class GitWorkspacePolicyHandler implements ReleasePolicyHandler {

    @Value("${harness.policy.prod-strict-clean-git:false}")
    private boolean prodStrictCleanGit;

    @Override
    public int getOrder() {
        return 30;
    }

    @Override
    public String getPolicyCode() {
        return "GIT_WORKSPACE";
    }

    @Override
    public String getPolicyName() {
        return "Git工作区合规校验";
    }

    @Override
    public void handle(PolicyContext context, PolicyChain chain) {
        long start = System.currentTimeMillis();
        File workDir = new File(context.getProject().getWorkDir());
        int dirtyCount = countGitDirtyFiles(workDir);
        long cost = System.currentTimeMillis() - start;

        if (dirtyCount < 0) {
            context.recordPass(this, "当前目录非 Git 仓库或未安装 Git，跳过版本树洁净度检查", cost);
            chain.proceed(context);
            return;
        }

        if (dirtyCount == 0) {
            context.recordPass(this, "Git 工作区干净 (0 个未提交修改文件)", cost);
            chain.proceed(context);
            return;
        }

        if ("PROD".equalsIgnoreCase(context.getEnvType())) {
            if (prodStrictCleanGit) {
                context.recordBlock(this,
                        "PROD 生产发布检测到工作区存在 " + dirtyCount + " 个未提交脏修改文件，严格模式已阻断发布",
                        cost);
                return;
            }
            context.recordRequireApproval(this,
                    "PROD 生产工作区检测到 " + dirtyCount + " 个未提交改动文件，需人工复核确认后放行",
                    cost);
            chain.proceed(context);
            return;
        }

        context.recordPass(this,
                context.getEnvType() + " 环境构建，检测到 " + dirtyCount + " 个本地未提交改动，允许继续验证",
                cost);
        chain.proceed(context);
    }

    private int countGitDirtyFiles(File workDir) {
        try {
            Process p = new ProcessBuilder(List.of("git", "status", "--porcelain"))
                    .directory(workDir)
                    .redirectErrorStream(true)
                    .start();
            int count = 0;
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!line.isBlank()) {
                        count++;
                    }
                }
            }
            if (!p.waitFor(3, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return -1;
            }
            return p.exitValue() == 0 ? count : -1;
        } catch (Exception e) {
            return -1;
        }
    }

    public void setProdStrictCleanGit(boolean prodStrictCleanGit) {
        this.prodStrictCleanGit = prodStrictCleanGit;
    }
}
