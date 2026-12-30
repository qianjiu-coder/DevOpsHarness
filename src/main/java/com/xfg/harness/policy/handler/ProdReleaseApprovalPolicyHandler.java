package com.xfg.harness.policy.handler;

import com.xfg.harness.dto.StepConfigItem;
import com.xfg.harness.policy.PolicyChain;
import com.xfg.harness.policy.PolicyContext;
import com.xfg.harness.policy.ReleasePolicyHandler;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.regex.Pattern;

/**
 * [门禁节点 5 · Order=50] 生产环境与高危发版人工审批门禁
 *
 * 满足下列任一条件时，将门禁裁决升级为 REQUIRE_APPROVAL（若步骤本身已配置专属 STEP_GATE 卡点则在日志中说明）：
 * 1. 项目显式开启了 requireApproval = true；
 * 2. 本次运行目标环境为 PROD 生产环境（且未在后续具体部署步骤单独打 STEP_GATE 卡点）；
 * 3. 构建命令包含高敏感线上发布动作（如 kubectl apply / helm upgrade / docker push / flyway migrate）。
 */
@Component
public class ProdReleaseApprovalPolicyHandler implements ReleasePolicyHandler {

    private static final Pattern SENSITIVE_RELEASE_CMD = Pattern.compile(
            "(?i)\\b(kubectl\\s+apply|helm\\s+(upgrade|install)|docker\\s+push|flyway\\s+migrate|liquibase\\s+update)\\b"
    );

    @Override
    public int getOrder() {
        return 50;
    }

    @Override
    public String getPolicyCode() {
        return "PROD_APPROVAL_GATE";
    }

    @Override
    public String getPolicyName() {
        return "生产与高危变更审批门禁";
    }

    @Override
    public void handle(PolicyContext context, PolicyChain chain) {
        long start = System.currentTimeMillis();

        if (Boolean.TRUE.equals(context.getProject().getRequireApproval())) {
            context.recordRequireApproval(this,
                    "项目已开启强制人工审批策略 (requireApproval=true)，需审批放行后启动构建",
                    System.currentTimeMillis() - start);
            chain.proceed(context);
            return;
        }

        List<StepConfigItem> steps = context.getSteps();
        boolean hasDedicatedStepGate = steps.stream()
                .anyMatch(s -> Boolean.TRUE.equals(s.getRequireApproval()));

        if ("PROD".equalsIgnoreCase(context.getEnvType())) {
            if (hasDedicatedStepGate) {
                // 允许前置编译/单测步骤先跑出质量结果，在标记了 requireApproval=true 的关键部署步骤前再精准挂起！
                context.recordPass(this,
                        "PROD 生产流水线已配置步骤级精准人工审批卡点 (STEP_GATE)，允许前置编译单测先行验证",
                        System.currentTimeMillis() - start);
            } else {
                context.recordRequireApproval(this,
                        "命中 PROD 生产环境发布保护策略，执行前须经人工审批确认放行",
                        System.currentTimeMillis() - start);
            }
            chain.proceed(context);
            return;
        }

        for (int i = 0; i < steps.size(); i++) {
            StepConfigItem step = steps.get(i);
            String cmd = step.getCmd() != null ? step.getCmd() : "";
            if (SENSITIVE_RELEASE_CMD.matcher(cmd).find() && !Boolean.TRUE.equals(step.getRequireApproval())) {
                context.recordRequireApproval(this,
                        String.format("步骤 #%d [%s] 含敏感线上发布指令，自动升级为需人工审批", i + 1, step.getName()),
                        System.currentTimeMillis() - start);
                chain.proceed(context);
                return;
            }
        }

        context.recordPass(this,
                context.getEnvType() + " 环境常规构建流水线，无需前置人工审批",
                System.currentTimeMillis() - start);
        chain.proceed(context);
    }
}
