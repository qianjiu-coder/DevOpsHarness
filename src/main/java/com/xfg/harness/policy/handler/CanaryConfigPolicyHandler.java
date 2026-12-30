package com.xfg.harness.policy.handler;

import com.xfg.harness.entity.Project;
import com.xfg.harness.policy.PolicyChain;
import com.xfg.harness.policy.PolicyContext;
import com.xfg.harness.policy.ReleasePolicyHandler;
import org.springframework.stereotype.Component;

/**
 * [门禁节点 · Order=25] 金丝雀灰度分流配额与 SLO 阈值合规门禁 (Week 3 无缝嵌入 Week 2 责任链)
 *
 * 防止研发在生产环境开启灰度发布时误将初始灰度权重配成 > 50%（失去小流量灰度止损意义）或错误率阈值配得过高。
 */
@Component
public class CanaryConfigPolicyHandler implements ReleasePolicyHandler {

    @Override
    public int getOrder() {
        return 25;
    }

    @Override
    public String getPolicyCode() {
        return "CANARY_SLO_GUARD";
    }

    @Override
    public String getPolicyName() {
        return "灰度分流与SLO红线预检";
    }

    @Override
    public void handle(PolicyContext context, PolicyChain chain) {
        long start = System.currentTimeMillis();
        Project project = context.getProject();

        if (!Boolean.TRUE.equals(project.getCanaryEnabled())) {
            context.recordPass(this, "当前项目未开启金丝雀分流，构建完成后直接交付",
                    System.currentTimeMillis() - start);
            chain.proceed(context);
            return;
        }

        int weight = project.getCanaryWeight() != null ? project.getCanaryWeight() : 5;
        double threshold = project.getErrorThresholdPct() != null ? project.getErrorThresholdPct() : 10.0;
        int minSample = project.getMinSampleSize() != null ? project.getMinSampleSize() : 5;
        boolean isProd = "PROD".equalsIgnoreCase(context.getEnvType());

        if (isProd && weight > 50) {
            context.recordBlock(this,
                    String.format("PROD 生产环境初始灰度权重 (%d%%) 超过 50%% 安全红线，已阻断大流量裸发风险（建议 1%%~10%%）", weight),
                    System.currentTimeMillis() - start);
            return;
        }

        if (threshold <= 0.0 || (isProd && threshold > 50.0)) {
            context.recordBlock(this,
                    String.format("灰度错误率自动回滚阈值 (%.1f%%) 不符合生产 SLO 风控规范（要求 0 < 阈值 <= 50%%）", threshold),
                    System.currentTimeMillis() - start);
            return;
        }

        String msg = String.format("已挂载金丝雀保护：初始分流 %d%% (%s -> %s)，错误率 > %.1f%% (样本 >= %d) 自动秒级回滚",
                weight,
                project.getStableVersion() != null ? project.getStableVersion() : "v1.0.0-stable",
                project.getCanaryVersion() != null ? project.getCanaryVersion() : "v1.1.0-canary",
                threshold, minSample);
        context.recordPass(this, msg, System.currentTimeMillis() - start);
        chain.proceed(context);
    }
}
