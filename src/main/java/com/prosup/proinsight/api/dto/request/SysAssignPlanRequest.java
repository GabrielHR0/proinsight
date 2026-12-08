package com.prosup.proinsight.api.dto.request;

import jakarta.validation.constraints.NotBlank;

public record SysAssignPlanRequest(
        @NotBlank(message = "planKey é obrigatório")
        String planKey,
        String priceId,
        Integer overrideDurationDays,
        String couponCode,
        String reason
) {
}
