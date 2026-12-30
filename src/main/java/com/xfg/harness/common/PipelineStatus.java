package com.xfg.harness.common;

/**
 * 流水线与步骤统一状态常量 (Week 2 扩展策略拦截、人工审批挂起与驳回状态)
 *
 * 主状态机流转:
 *   PENDING -> [责任链策略门禁]
 *     ├─ BLOCK   -> BLOCKED (高危指令/不满足门禁，零进程启动直接拦截)
 *     ├─ REQUIRE_APPROVAL -> WAITING_APPROVAL (释放工作线程挂起等待人工裁决)
 *     │                        ├─ 批准(CAS) -> RUNNING (从挂起 stepOrder 断点续跑)
 *     │                        └─ 驳回/超时(CAS) -> REJECTED
 *     └─ PASS    -> RUNNING -> [遇到步骤级审批卡点?] -> WAITING_APPROVAL -> ... -> SUCCESS / FAILED
 */
public final class PipelineStatus {

    /** 已入库，等待执行 */
    public static final String PENDING = "PENDING";

    /** 正在执行中 */
    public static final String RUNNING = "RUNNING";

    /** 人工审批挂起中 (无阻塞持久化挂起，不占用后台执行线程池) */
    public static final String WAITING_APPROVAL = "WAITING_APPROVAL";

    /** 被责任链发布策略门禁硬性拦截 */
    public static final String BLOCKED = "BLOCKED";

    /** 人工审批驳回或超时关闭 */
    public static final String REJECTED = "REJECTED";

    /** 执行成功 (exitCode == 0) */
    public static final String SUCCESS = "SUCCESS";

    /** 执行失败 (exitCode != 0、超时或系统异常) */
    public static final String FAILED = "FAILED";

    /** 因前序步骤失败、门禁拦截或审批驳回而跳过执行 */
    public static final String SKIPPED = "SKIPPED";

    private PipelineStatus() {
    }
}
