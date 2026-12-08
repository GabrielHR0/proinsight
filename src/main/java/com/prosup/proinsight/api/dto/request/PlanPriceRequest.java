package com.prosup.proinsight.api.dto.request;

import com.prosup.proinsight.domain.enums.BillingCycle;
import com.prosup.proinsight.infrastructure.persistence.document.DiscountRule;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.time.LocalDate;
import java.util.List;

public record PlanPriceRequest(
        @NotBlank(message = "planId é obrigatório")
        String planId,
        @NotBlank(message = "Nome do preço é obrigatório")
        String name,
        @NotNull(message = "billingCycle é obrigatório")
        BillingCycle billingCycle,
        @PositiveOrZero(message = "priceCents deve ser >= 0")
        long priceCents,
        String id,
        String currency,
        Boolean active,
        LocalDate validFrom,
        LocalDate validTo,
        List<DiscountRule> discountRules
) {
    @AssertTrue(message = "validFrom não pode ser posterior a validTo")
    public boolean isValidDateRange() {
        return validFrom == null || validTo == null || !validFrom.isAfter(validTo);
    }
}
