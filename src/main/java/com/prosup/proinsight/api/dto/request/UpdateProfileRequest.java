package com.prosup.proinsight.api.dto.request;

import com.prosup.proinsight.domain.util.DocumentNumberUtils;
import jakarta.validation.constraints.AssertTrue;
import org.hibernate.validator.constraints.br.CPF;

public record UpdateProfileRequest(
        String userName,
        String cref,
        @CPF(message = "CPF inválido")
        String cpf
) {
    public UpdateProfileRequest {
        if (cpf != null && !cpf.isBlank()) {
            cpf = cpf.trim();
        }
    }

    @AssertTrue(message = "Nome de usuário deve ter entre 2 e 100 caracteres")
    public boolean isUserNameValido() {
        if (userName == null) {
            return true;
        }
        String trimmed = userName.trim();
        return trimmed.length() >= 2 && trimmed.length() <= 100;
    }

    @AssertTrue(message = "CREF deve ter no máximo 60 caracteres")
    public boolean isCrefValido() {
        if (cref == null || cref.isBlank()) {
            return true;
        }
        return cref.trim().length() <= 60;
    }

    @AssertTrue(message = "CPF inválido")
    public boolean isCpfValido() {
        return cpf == null || (!cpf.isBlank() && DocumentNumberUtils.isValidCpf(cpf));
    }
}
