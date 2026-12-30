package com.xfg.harness.policy;

/**
 * 责任链发布策略门禁裁决枚举 (按严重等级递增: PASS < REQUIRE_APPROVAL < BLOCK)
 */
public enum PolicyDecision {

    /** 校验通过，自动放行 */
    PASS(0),

    /** 命中风控升级规则，要求挂起进入人工审批后方可继续 */
    REQUIRE_APPROVAL(1),

    /** 命中高危安全红线或强约束违规，一票否决直接阻断流水线 */
    BLOCK(2);

    private final int severity;

    PolicyDecision(int severity) {
        this.severity = severity;
    }

    public int getSeverity() {
        return severity;
    }

    public PolicyDecision escalate(PolicyDecision candidate) {
        if (candidate == null) {
            return this;
        }
        return candidate.severity > this.severity ? candidate : this;
    }
}
