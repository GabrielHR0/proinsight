package com.prosup.proinsight.api.dto.request;

import jakarta.validation.constraints.Size;

public record OnboardingPersonalRequest(
        @Size(min = 2, max = 120, message = "Nome deve ter entre 2 e 120 caracteres")
        String name
) {
    public OnboardingPersonalRequest {
        name = (name == null || name.isBlank()) ? null : name.trim();
    }
}
