package com.xfg.harness;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * 订单均摊单价计算器单元测试 (用于 Day 6 真实 JUnit 故障演练)
 *
 * - 平时正常执行 `mvn test` 时，所有用例 100% 通过；
 * - 当演练流水线传入 `-Ddrill.divzero=true` 时，模拟新人上线代码未校验订单商品总件数为 0，
 *   触发真实的 `java.lang.ArithmeticException: / by zero` 堆栈，供平台测试实时红字告警与 AI 自动排障！
 */
class DemoOrderPriceCalculatorTest {

    @Test
    void shouldCalculateAverageItemPriceCorrectly() {
        int totalPayCents = 9900;
        int itemCount = 3;
        int avgPrice = calculateAveragePrice(totalPayCents, itemCount);
        Assertions.assertEquals(3300, avgPrice);
    }

    @Test
    void shouldVerifyZeroItemBoundaryInFaultDrill() {
        boolean drillEnabled = "true".equalsIgnoreCase(System.getProperty("drill.divzero"));
        int itemCount = drillEnabled ? 0 : 2;
        // 当 drillEnabled=true 时，此处 itemCount=0，将抛出真实的 ArithmeticException: / by zero
        int avgPrice = calculateAveragePrice(10000, itemCount);
        Assertions.assertTrue(avgPrice > 0);
    }

    private int calculateAveragePrice(int totalPayCents, int itemCount) {
        return totalPayCents / itemCount;
    }
}
