package com.prosup.proinsight.api.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record CreateInviteRequest(
        String roleId,
        @Min(value = 1, message = "maxUses deve ser no mínimo 1")
        @Max(value = 1000, message = "maxUses deve ser no máximo 1000")
        Integer maxUses,
        @Min(value = 1, message = "expiresInHours deve ser no mínimo 1")
        @Max(value = 8760, message = "expiresInHours deve ser no máximo 8760")
        Integer expiresInHours
) {
}
