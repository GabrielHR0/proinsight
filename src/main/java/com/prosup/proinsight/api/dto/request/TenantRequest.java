package com.prosup.proinsight.api.dto.request;

import com.prosup.proinsight.domain.model.Endereco;
import com.prosup.proinsight.domain.util.DocumentNumberUtils;
import com.prosup.proinsight.infrastructure.persistence.document.TenantType;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record TenantRequest(
        @NotBlank(message = "Nome do tenant é obrigatório")
        @Size(min = 2, max = 120, message = "Nome do tenant deve ter entre 2 e 120 caracteres")
        String name,
        String documentNumber,
        @Size(max = 150, message = "Razão social deve ter no máximo 150 caracteres")
        String razaoSocial,
        TenantType type,
        @Email(message = "E-mail comercial inválido")
        String email,
        @Size(max = 20, message = "Telefone deve ter no máximo 20 caracteres")
        String phone,
        Endereco address,
        @Size(max = 500, message = "URL da logo deve ter no máximo 500 caracteres")
        String logoUrl,
        @Pattern(regexp = "^#([A-Fa-f0-9]{6}|[A-Fa-f0-9]{3})$", message = "Cor primária deve estar em formato hexadecimal (ex: #0066CC)")
        String primaryColor,
        @Size(max = 255, message = "Website deve ter no máximo 255 caracteres")
        String website
) {
    public TenantRequest {
        razaoSocial = normalizeBlank(razaoSocial);
        email = normalizeBlank(email);
        phone = normalizeBlank(phone);
        logoUrl = normalizeBlank(logoUrl);
        primaryColor = normalizeBlank(primaryColor);
        website = normalizeBlank(website);
    }

    public TenantRequest(String name, String documentNumber, String razaoSocial, TenantType type) {
        this(name, documentNumber, razaoSocial, type, null, null, null, null, null, null);
    }

    @AssertTrue(message = "Documento inválido")
    public boolean isDocumentNumberValido() {
        if (documentNumber == null) {
            return true;
        }
        if (documentNumber.isBlank()) {
            return false;
        }
        if (type == null || type == TenantType.PERSONAL_AUTONOMO) {
            return DocumentNumberUtils.isValidCpf(documentNumber)
                    || DocumentNumberUtils.isValidCnpj(documentNumber);
        }
        return DocumentNumberUtils.isValidCnpj(documentNumber);
    }

    @AssertTrue(message = "Endereço inválido (UF deve ter 2 letras e CEP deve ter 8 dígitos)")
    public boolean isAddressValido() {
        if (address == null) {
            return true;
        }
        String estado = address.getEstado();
        if (estado != null && !estado.isBlank() && !estado.trim().matches("^[A-Za-z]{2}$")) {
            return false;
        }
        String cep = address.getCep();
        if (cep != null && !cep.isBlank() && !cep.trim().matches("^\\d{5}-?\\d{3}$")) {
            return false;
        }
        return true;
    }

    private static String normalizeBlank(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
