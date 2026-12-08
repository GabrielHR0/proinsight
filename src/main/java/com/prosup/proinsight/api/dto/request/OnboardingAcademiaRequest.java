package com.prosup.proinsight.api.dto.request;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.prosup.proinsight.domain.model.Endereco;
import com.prosup.proinsight.domain.util.DocumentNumberUtils;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.hibernate.validator.constraints.br.CNPJ;

public class OnboardingAcademiaRequest {

    @NotBlank(message = "Nome da academia é obrigatório")
    @Size(min = 2, max = 120, message = "Nome da academia deve ter entre 2 e 120 caracteres")
    private String name;

    @JsonAlias("cnpj")
    @NotBlank(message = "CNPJ é obrigatório")
    @CNPJ(message = "CNPJ inválido")
    @Size(max = 18, message = "CNPJ deve ter entre 14 e 18 caracteres")
    private String documentNumber;

    @Size(max = 150, message = "Razão social deve ter no máximo 150 caracteres")
    private String razaoSocial;

    @Email(message = "E-mail comercial inválido")
    private String email;

    @JsonAlias("phone")
    @Size(max = 20, message = "Telefone deve ter no máximo 20 caracteres")
    private String telefone;

    @JsonDeserialize(using = FlexibleEnderecoDeserializer.class)
    private Endereco endereco;

    public OnboardingAcademiaRequest() {
    }

    @AssertTrue(message = "CNPJ inválido")
    public boolean isDocumentNumberValido() {
        return documentNumber == null || DocumentNumberUtils.isValidCnpj(documentNumber);
    }

    @AssertTrue(message = "Razão social deve ter entre 2 e 150 caracteres")
    public boolean isRazaoSocialValida() {
        return razaoSocial == null || razaoSocial.length() >= 2;
    }

    @AssertTrue(message = "Endereço inválido (UF deve ter 2 letras e CEP deve ter 8 dígitos)")
    public boolean isEnderecoValido() {
        if (endereco == null) {
            return true;
        }
        String estado = endereco.getEstado();
        if (estado != null && !estado.isBlank() && !estado.trim().matches("^[A-Za-z]{2}$")) {
            return false;
        }
        String cep = endereco.getCep();
        if (cep != null && !cep.isBlank() && !cep.trim().matches("^\\d{5}-?\\d{3}$")) {
            return false;
        }
        return true;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = normalizeBlank(name);
    }

    public String getDocumentNumber() {
        return documentNumber;
    }

    public void setDocumentNumber(String documentNumber) {
        this.documentNumber = normalizeBlank(documentNumber);
    }

    public String getRazaoSocial() {
        return razaoSocial;
    }

    public void setRazaoSocial(String razaoSocial) {
        this.razaoSocial = normalizeBlank(razaoSocial);
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = normalizeBlank(email);
    }

    public String getTelefone() {
        return telefone;
    }

    public void setTelefone(String telefone) {
        this.telefone = normalizeBlank(telefone);
    }

    public Endereco getEndereco() {
        return endereco;
    }

    public void setEndereco(Endereco endereco) {
        this.endereco = endereco;
    }

    private static String normalizeBlank(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
