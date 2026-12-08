package com.prosup.proinsight.api.dto.request;

import jakarta.validation.constraints.NotBlank;

public record PurchasePlanRequest(
        @NotBlank(message = "planKey é obrigatório")
        String planKey,
        String priceId,
        String couponCode
) {
    public PurchasePlanRequest(String planKey) {
        this(planKey, null, null);
    }
}
