package com.prosup.proinsight.api.dto.request;

import jakarta.validation.constraints.NotBlank;

public record JoinInviteRequest(
        @NotBlank(message = "Código de convite é obrigatório")
        String code
) {
}
