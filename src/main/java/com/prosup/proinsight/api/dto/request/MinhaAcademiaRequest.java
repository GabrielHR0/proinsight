package com.prosup.proinsight.api.dto.request;

import com.prosup.proinsight.domain.util.DocumentNumberUtils;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.hibernate.validator.constraints.br.CNPJ;

public class MinhaAcademiaRequest {

    @NotBlank(message = "Nome da academia é obrigatório")
    @Size(min = 2, max = 120, message = "Nome da academia deve ter entre 2 e 120 caracteres")
    private String nomeFantasia;

    @Size(max = 150, message = "Razão social deve ter no máximo 150 caracteres")
    private String razaoSocial;

    @CNPJ(message = "CNPJ inválido")
    private String cnpj;

    @Size(max = 20, message = "Telefone deve ter no máximo 20 caracteres")
    private String telefone;

    @Valid
    private EnderecoRequest endereco;

    public MinhaAcademiaRequest() {}

    @AssertTrue(message = "CNPJ inválido")
    public boolean isCnpjValido() {
        return cnpj == null || DocumentNumberUtils.isValidCnpj(cnpj);
    }

    public String getNomeFantasia() { return nomeFantasia; }
    public void setNomeFantasia(String nomeFantasia) { this.nomeFantasia = nomeFantasia; }
    public String getRazaoSocial() { return razaoSocial; }
    public void setRazaoSocial(String razaoSocial) { this.razaoSocial = razaoSocial; }
    public String getCnpj() { return cnpj; }
    public void setCnpj(String cnpj) { this.cnpj = cnpj; }
    public String getTelefone() { return telefone; }
    public void setTelefone(String telefone) { this.telefone = telefone; }
    public EnderecoRequest getEndereco() { return endereco; }
    public void setEndereco(EnderecoRequest endereco) { this.endereco = endereco; }

    public static class EnderecoRequest {
        @Size(max = 150, message = "Rua deve ter no máximo 150 caracteres")
        private String rua;

        @Size(max = 20, message = "Número deve ter no máximo 20 caracteres")
        private String numero;

        @Size(max = 100, message = "Cidade deve ter no máximo 100 caracteres")
        private String cidade;

        @Pattern(regexp = "^[A-Za-z]{2}$", message = "Estado (UF) deve conter 2 letras")
        private String estado;

        @Pattern(regexp = "^\\d{5}-?\\d{3}$", message = "CEP inválido (use 00000-000 ou 00000000)")
        private String cep;

        public EnderecoRequest() {}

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
