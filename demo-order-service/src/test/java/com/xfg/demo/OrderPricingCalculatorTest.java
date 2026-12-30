package com.xfg.demo;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * 订单计费微服务单元测试（注意：单元测试只覆盖了带 VIP90 优惠券的正常路径，
 * 当开启了 unsafeNullHandling=true 时单测仍能绿灯通过，从而在生产/预发 5% 真实 HTTP 灰度流量下暴露无券用户 NPE 500 故障！）
 */
class OrderPricingCalculatorTest {

    private final OrderPricingCalculator calculator = new OrderPricingCalculator();

    @Test
    void shouldCalculateDiscountedPriceWithVipCoupon() {
        int cents = calculator.calculatePayableCents("SKU_101", 2, "VIP90", false);
        Assertions.assertEquals(17820, cents);
    }

    @Test
    void shouldCalculateRegularPriceWithoutCouponInSafeVersion() {
        int cents = calculator.calculatePayableCents("SKU_101", 1, null, false);
        Assertions.assertEquals(9900, cents);
    }
}
