package com.xfg.harness.common;

/**
 * 流水线与步骤统一状态常量
 * 状态流转方向:
 *   PENDING (排队待执行) -> RUNNING (执行中) -> SUCCESS (成功) / FAILED (失败)
 *   若前序步骤失败，后续未执行步骤标记为 SKIPPED (已跳过)
 */
public final class PipelineStatus {

    /** 已入库，等待执行 */
    public static final String PENDING = "PENDING";

    /** 正在执行中 */
    public static final String RUNNING = "RUNNING";

    /** 执行成功 (exitCode == 0) */
    public static final String SUCCESS = "SUCCESS";

    /** 执行失败 (exitCode != 0、超时或系统异常) */
    public static final String FAILED = "FAILED";

    /** 因前序步骤失败而跳过执行 */
    public static final String SKIPPED = "SKIPPED";

    private PipelineStatus() {
    }
}
