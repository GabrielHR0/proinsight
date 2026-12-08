package com.prosup.proinsight.api.dto.response;

public record OnboardingResponse(
        TenantResponse tenant,
        LoginResponse auth
) {
}
