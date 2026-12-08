package com.prosup.proinsight.api.dto.request;

import com.prosup.proinsight.infrastructure.persistence.document.TenantType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.util.Map;

public record PlanRequest(
        @NotBlank(message = "id (planKey) é obrigatório")
        String id,
        @NotBlank(message = "Nome do plano é obrigatório")
        String name,
        String description,
        @NotNull(message = "targetType (ACADEMIA ou PERSONAL_AUTONOMO) é obrigatório")
        TenantType targetType,
        @PositiveOrZero(message = "priceCents deve ser maior ou igual a zero")
        long priceCents,
        @PositiveOrZero(message = "durationDays deve ser maior ou igual a zero")
        int durationDays,
        boolean active,
        Map<String, Long> grants
) {
}
