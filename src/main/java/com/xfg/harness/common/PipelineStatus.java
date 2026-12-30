package com.xfg.harness.common;

/**
 * 流水线与步骤统一状态常量 (Week 3 扩展金丝雀灰度观测态 CANARY_RUNNING 与自动回滚态 ROLLED_BACK)
 *
 * 完整交付生命周期状态机:
 *   PENDING -> [Stage 0 责任链门禁] -> (BLOCKED | WAITING_APPROVAL -> REJECTED)
 *           -> RUNNING (Stage 1 构建与沙箱测试) -> (FAILED)
 *           -> [若启用金丝雀灰度] CANARY_RUNNING (Stage 2 5% 灰度分流与 SLO 观测)
 *                ├─ 观测期报错率 <= 阈值 -> 阶梯扩量全量转正 -> SUCCESS
 *                └─ 观测期报错率 >  阈值 -> 毫秒级切零止血   -> ROLLED_BACK (+ AI 事故复盘)
 */
public final class PipelineStatus {

    /** 已入库，等待执行 */
    public static final String PENDING = "PENDING";

    /** 正在执行构建步骤中 */
    public static final String RUNNING = "RUNNING";

    /** 人工审批挂起中 (无阻塞持久化挂起，不占用后台执行线程池) */
    public static final String WAITING_APPROVAL = "WAITING_APPROVAL";

    /** 金丝雀灰度分流与健康指标观测中 (默认 5% 灰度流量 vs 95% 基线流量) */
    public static final String CANARY_RUNNING = "CANARY_RUNNING";

    /** 金丝雀灰度期间错误率超标或紧急干预，已自动切回 0% 基线版本完成回滚止血 */
    public static final String ROLLED_BACK = "ROLLED_BACK";

    /** 被责任链发布策略门禁硬性拦截 */
    public static final String BLOCKED = "BLOCKED";

    /** 人工审批驳回或超时关闭 */
    public static final String REJECTED = "REJECTED";

    /** 构建与发布全量成功 */
    public static final String SUCCESS = "SUCCESS";

    /** 构建步骤执行失败 (exitCode != 0、超时或系统异常) */
    public static final String FAILED = "FAILED";

    /** 因前序步骤失败、门禁拦截或审批驳回而跳过执行 */
    public static final String SKIPPED = "SKIPPED";

    private PipelineStatus() {
    }
}
