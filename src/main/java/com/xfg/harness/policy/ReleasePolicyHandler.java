package com.xfg.harness.policy;

/**
 * 发布策略门禁责任链节点统一 SPI 接口 (Week 2 核心设计模式)
 *
 * 新增一条企业级治理规则时，只需新建一个实现本接口的 @Component，完全符合开闭原则 (OCP)！
 */
public interface ReleasePolicyHandler {

    /**
     * 节点执行优先级，数值越小越靠前执行（例如高危黑名单指令校验固定排在最前短路阻断）
     */
    int getOrder();

    /**
     * 策略唯一编码，如 CMD_BLACKLIST
     */
    String getPolicyCode();

    /**
     * 策略中文展示名称，如 高危指令红线校验
     */
    String getPolicyName();

    /**
     * 执行当前节点的门禁逻辑，决定短路阻断还是调用 chain.proceed(context) 放行至下一节点
     */
    void handle(PolicyContext context, PolicyChain chain);
}
