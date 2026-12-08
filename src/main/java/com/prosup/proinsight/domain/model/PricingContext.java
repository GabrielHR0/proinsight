package com.prosup.proinsight.domain.model;

import java.time.LocalDate;

public record PricingContext(
        boolean isFirstPurchase,
        LocalDate evaluationDate,
        String couponCode
) {
    public PricingContext {
        if (evaluationDate == null) {
            evaluationDate = LocalDate.now();
        }
    }

    public static PricingContext ofStandard() {
        return new PricingContext(false, LocalDate.now(), null);
    }

    public static PricingContext ofFirstPurchase() {
        return new PricingContext(true, LocalDate.now(), null);
    }

    public static PricingContext ofCoupon(String couponCode) {
        return new PricingContext(false, LocalDate.now(), couponCode);
    }

    public static PricingContext of(boolean isFirstPurchase, String couponCode) {
        return new PricingContext(isFirstPurchase, LocalDate.now(), couponCode);
    }
}
