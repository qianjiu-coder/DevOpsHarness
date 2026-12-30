package com.xfg.harness.sandbox;

import java.util.function.Consumer;

/**
 * 步骤执行隔离策略接口 (策略模式 · Week 2)
 */
public interface StepExecutionStrategy {

    /**
     * 执行构建步骤并返回退出码、日志与沙箱审计元数据
     */
    StepExecutionOutcome execute(StepExecutionContext context, Consumer<String> onLine) throws Exception;
}
