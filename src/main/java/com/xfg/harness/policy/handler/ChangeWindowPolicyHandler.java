package com.xfg.harness.policy.handler;

import com.xfg.harness.policy.PolicyChain;
import com.xfg.harness.policy.PolicyContext;
import com.xfg.harness.policy.ReleasePolicyHandler;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.DayOfWeek;
import java.time.LocalDateTime;

/**
 * [门禁节点 4 · Order=40] 发布变更时间窗与封网门禁
 *
 * 1. 若平台处于大促/重大保障全局封网期 (harness.policy.freeze-window-active=true)，直接 BLOCK 所有 PROD 生产变更；
 * 2. 若在凌晨高风险窗口 (00:00~05:59) 或周末触发 PROD 变更，自动升级为 REQUIRE_APPROVAL 强制值班技术负责人审批。
 */
@Component
public class ChangeWindowPolicyHandler implements ReleasePolicyHandler {

    @Value("${harness.policy.freeze-window-active:false}")
    private boolean freezeWindowActive;

    @Override
    public int getOrder() {
        return 40;
    }

    @Override
    public String getPolicyCode() {
        return "CHANGE_WINDOW";
    }

    @Override
    public String getPolicyName() {
        return "发布变更时间窗校验";
    }

    @Override
    public void handle(PolicyContext context, PolicyChain chain) {
        long start = System.currentTimeMillis();
        LocalDateTime now = context.getTriggerTime();
        boolean isProd = "PROD".equalsIgnoreCase(context.getEnvType());

        if (isProd && freezeWindowActive) {
            context.recordBlock(this,
                    "当前处于平台全局封网禁发期 (freeze-window-active=true)，已拦截 PROD 生产发布请求",
                    System.currentTimeMillis() - start);
            return;
        }

        if (isProd) {
            int hour = now.getHour();
            DayOfWeek day = now.getDayOfWeek();
            if (hour < 6) {
                context.recordRequireApproval(this,
                        String.format("当前时间 (%02d:%02d) 处于凌晨高风险变更窗口 (00:00~06:00)，需值班负责人审批",
                                hour, now.getMinute()),
                        System.currentTimeMillis() - start);
                chain.proceed(context);
                return;
            }
            if (day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY) {
                context.recordRequireApproval(this,
                        "当前处于周末非标准发布日 (" + day + ")，生产变更需负责人额外审批",
                        System.currentTimeMillis() - start);
                chain.proceed(context);
                return;
            }
        }

        context.recordPass(this, "当前处于正常研发交付变更窗口", System.currentTimeMillis() - start);
        chain.proceed(context);
    }

    public void setFreezeWindowActive(boolean freezeWindowActive) {
        this.freezeWindowActive = freezeWindowActive;
    }
}
