package com.prosup.proinsight.domain.model;

public record PriceCalculationResult(
        long basePriceCents,
        long discountCentsApplied,
        long finalPriceCents,
        String appliedDiscountRuleId,
        String appliedDiscountRuleName
) {
    public static PriceCalculationResult withoutDiscount(long basePriceCents) {
        return new PriceCalculationResult(basePriceCents, 0L, basePriceCents, null, null);
    }

    public boolean hasDiscount() {
        return discountCentsApplied > 0;
    }
}
