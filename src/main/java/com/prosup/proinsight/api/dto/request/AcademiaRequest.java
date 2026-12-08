package com.prosup.proinsight.api.dto.request;

import com.prosup.proinsight.domain.util.DocumentNumberUtils;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.hibernate.validator.constraints.br.CNPJ;

public class AcademiaRequest {

    @NotBlank(message = "ownerId é obrigatório")
    private String ownerId;

    @NotBlank(message = "nomeFantasia é obrigatório")
    @Size(min = 2, max = 120, message = "nomeFantasia deve ter entre 2 e 120 caracteres")
    private String nomeFantasia;

    @Size(max = 150, message = "razaoSocial deve ter no máximo 150 caracteres")
    private String razaoSocial;

    @NotBlank(message = "cnpj é obrigatório")
    @CNPJ(message = "CNPJ inválido")
    private String cnpj;

    @Valid
    private EnderecoRequest endereco;

    @Size(max = 20, message = "telefone deve ter no máximo 20 caracteres")
    private String telefone;

    public AcademiaRequest() {
    }

    public AcademiaRequest(String ownerId, String nomeFantasia, String razaoSocial, String cnpj, EnderecoRequest endereco, String telefone) {
        this.ownerId = ownerId;
        this.nomeFantasia = nomeFantasia;
        this.razaoSocial = razaoSocial;
        this.cnpj = cnpj;
        this.endereco = endereco;
        this.telefone = telefone;
    }

    @AssertTrue(message = "CNPJ inválido")
    public boolean isCnpjValido() {
        return cnpj == null || cnpj.isBlank() || DocumentNumberUtils.isValidCnpj(cnpj);
    }

    public String getOwnerId() { return ownerId; }
    public void setOwnerId(String ownerId) { this.ownerId = ownerId; }
    public String getNomeFantasia() { return nomeFantasia; }
    public void setNomeFantasia(String nomeFantasia) { this.nomeFantasia = nomeFantasia; }
    public String getRazaoSocial() { return razaoSocial; }
    public void setRazaoSocial(String razaoSocial) { this.razaoSocial = razaoSocial; }
    public String getCnpj() { return cnpj; }
    public void setCnpj(String cnpj) { this.cnpj = cnpj; }
    public EnderecoRequest getEndereco() { return endereco; }
    public void setEndereco(EnderecoRequest endereco) { this.endereco = endereco; }
    public String getTelefone() { return telefone; }
    public void setTelefone(String telefone) { this.telefone = telefone; }

    public static class EnderecoRequest {
        @NotBlank(message = "rua é obrigatório")
        @Size(max = 150, message = "rua deve ter no máximo 150 caracteres")
        private String rua;
        @Size(max = 20, message = "numero deve ter no máximo 20 caracteres")
        private String numero;
        @NotBlank(message = "cidade é obrigatório")
        @Size(max = 100, message = "cidade deve ter no máximo 100 caracteres")
        private String cidade;
        @NotBlank(message = "estado é obrigatório")
        @Pattern(regexp = "^[A-Za-z]{2}$", message = "estado (UF) deve conter 2 letras")
        private String estado;
        @NotBlank(message = "cep é obrigatório")
        @Pattern(regexp = "^\\d{5}-?\\d{3}$", message = "CEP inválido (use 00000-000 ou 00000000)")
        private String cep;

        public EnderecoRequest() {}
        public EnderecoRequest(String rua, String numero, String cidade, String estado, String cep) {
            this.rua = rua; this.numero = numero; this.cidade = cidade;
            this.estado = estado; this.cep = cep;
        }

        public String getRua() { return rua; }
        public void setRua(String rua) { this.rua = rua; }
        public String getNumero() { return numero; }
        public void setNumero(String numero) { this.numero = numero; }
        public String getCidade() { return cidade; }
        public void setCidade(String cidade) { this.cidade = cidade; }
        public String getEstado() { return estado; }
        public void setEstado(String estado) { this.estado = estado; }
        public String getCep() { return cep; }
        public void setCep(String cep) { this.cep = cep; }
    }
}
