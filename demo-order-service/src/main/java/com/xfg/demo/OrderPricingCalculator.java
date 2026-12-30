package com.xfg.demo;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;

/**
 * 真实订单计费核心领域服务
 */
public class OrderPricingCalculator {

    private static final Map<String, Integer> SKU_UNIT_PRICE_CENTS = Map.of(
            "SKU_101", 9900,
            "SKU_102", 15900,
            "SKU_201", 29900
    );

    private static final Map<String, BigDecimal> COUPON_RATES = Map.of(
            "VIP90", new BigDecimal("0.90"),
            "VIP80", new BigDecimal("0.80")
    );

    /**
     * 计算订单应付总金额（分）
     *
     * @param sku                商品编码
     * @param qty                购买数量
     * @param couponCode         优惠券码（普通用户下单未传券时为 null）
     * @param unsafeNullHandling 当版本存在线上缺陷（未对缺失优惠券做判空兜底）时触发真实 NullPointerException
     */
    public int calculatePayableCents(String sku, int qty, String couponCode, boolean unsafeNullHandling) {
        if (qty <= 0) {
            throw new IllegalArgumentException("商品数量 qty 必须大于 0");
        }
        int unitPrice = SKU_UNIT_PRICE_CENTS.getOrDefault(sku, 10000);
        BigDecimal rawTotal = BigDecimal.valueOf((long) unitPrice * qty);

        BigDecimal discountRate = (couponCode == null || couponCode.isBlank())
                ? null
                : COUPON_RATES.get(couponCode.trim().toUpperCase());

        if (!unsafeNullHandling && discountRate == null) {
            discountRate = BigDecimal.ONE;
        }

        // 当 unsafeNullHandling=true 且普通用户未传优惠券 (discountRate == null) 时，此处抛出真实 NullPointerException！
        return rawTotal.multiply(discountRate)
                .setScale(0, RoundingMode.HALF_UP)
                .intValueExact();
    }
}
