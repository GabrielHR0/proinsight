package com.prosup.proinsight.api.dto.request;

import com.prosup.proinsight.domain.model.Endereco;
import com.prosup.proinsight.domain.util.DocumentNumberUtils;
import com.prosup.proinsight.infrastructure.persistence.document.TenantBranding;
import com.prosup.proinsight.infrastructure.persistence.document.TenantContact;
import com.prosup.proinsight.infrastructure.persistence.document.TenantType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.hibernate.validator.constraints.br.CPF;

public class RegisterRequest {

    // ── Dados do Usuário (Owner) ──────────────────────────────────────────
    @NotBlank(message = "E-mail é obrigatório")
    @Email(message = "E-mail inválido")
    private String email;

    @NotBlank(message = "Senha é obrigatória")
    @Size(min = 8, max = 100, message = "Senha deve ter entre 8 e 100 caracteres")
    private String password;

    @NotBlank(message = "Nome de usuário é obrigatório")
    @Size(min = 2, max = 100, message = "Nome de usuário deve ter entre 2 e 100 caracteres")
    private String userName;

    @Size(max = 60, message = "CREF deve ter no máximo 60 caracteres")
    private String cref;

    @NotBlank(message = "CPF é obrigatório")
    @CPF(message = "CPF inválido")
    private String cpf;

    // ── Dados do Tenant (Academia ou Personal Autônomo) ───────────────────
    private TenantType tenantType;

    @Size(min = 2, max = 120, message = "Nome da academia deve ter entre 2 e 120 caracteres")
    private String tenantName;

    @Size(max = 18, message = "CNPJ deve ter no máximo 18 caracteres")
    private String documentNumber;

    @Size(min = 2, max = 150, message = "Razão social deve ter entre 2 e 150 caracteres")
    private String razaoSocial;

    // ── Contato e Endereço do Tenant ──────────────────────────────────────
    @Email(message = "E-mail comercial do tenant inválido")
    private String tenantEmail;

    @Size(max = 20, message = "Telefone deve ter no máximo 20 caracteres")
    private String telefone;

    @Valid
    private EnderecoRequest endereco;

    // ── Branding do Tenant (Laudos A4 e Identidade Visual) ────────────────
    @Size(max = 500, message = "URL da logo deve ter no máximo 500 caracteres")
    private String logoUrl;

    @Pattern(regexp = "^#([A-Fa-f0-9]{6}|[A-Fa-f0-9]{3})$", message = "Cor primária deve estar em formato hexadecimal (ex: #0066CC)")
    private String primaryColor;

    @Size(max = 255, message = "Website deve ter no máximo 255 caracteres")
    private String website;

    // ── Campos Gerados/Administrados Automaticamente pelo Service ─────────
    // O slug é gerado automaticamente pelo Service a partir do nome do tenant/usuário.
    // private String slug;

    // As configurações (settings) de compartilhamento de equipe são definidas
    // automaticamente pelo Service com base no TenantType (ACADEMIA vs PERSONAL_AUTONOMO).
    // private Boolean allowStaffSharing;
    // private Boolean allowStaffCreateProtocols;

    // Os entitlements (limites do plano inicial/trial) e usageCounters são
    // inicializados exclusivamente pelo Service no momento do registro.
    // private Set<TenantEntitlement> tenantEntitlements;
    // private Map<String, UsageCounter> usageCounters;

    public RegisterRequest() {
    }

    // ── Regras de Validação Condicional para Academia ─────────────────────
    @AssertTrue(message = "Para cadastro de ACADEMIA, o nome da academia e um CNPJ válido são obrigatórios")
    public boolean isDadosAcademiaValidos() {
        if (!hasAcademia()) {
            return true;
        }
        boolean nomeValido = tenantName != null && !tenantName.isBlank() && tenantName.trim().length() >= 2;
        boolean cnpjValido = documentNumber != null && !documentNumber.isBlank()
                && DocumentNumberUtils.isValidCnpj(documentNumber);
        return nomeValido && cnpjValido;
    }

    // ── Getters e Setters de Usuário ──────────────────────────────────────
    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getUserName() {
        return userName;
    }

    public void setUserName(String userName) {
        this.userName = userName;
    }

    public String getCref() {
        return cref;
    }

    public void setCref(String cref) {
        this.cref = normalizeBlank(cref);
    }

    public String getCpf() {
        return cpf;
    }

    public void setCpf(String cpf) {
        this.cpf = cpf == null ? null : cpf.trim();
    }

    // ── Getters e Setters do Tenant ───────────────────────────────────────
    public TenantType getTenantType() {
        return tenantType;
    }

    public void setTenantType(TenantType tenantType) {
        this.tenantType = tenantType;
    }

    public String getTenantName() {
        return tenantName;
    }

    public void setTenantName(String tenantName) {
        this.tenantName = normalizeBlank(tenantName);
    }

    public String getAcademiaNome() {
        return tenantName;
    }

    public void setAcademiaNome(String academiaNome) {
        this.tenantName = normalizeBlank(academiaNome);
    }

    public String getDocumentNumber() {
        return documentNumber;
    }

    public void setDocumentNumber(String documentNumber) {
        this.documentNumber = normalizeBlank(documentNumber);
    }

    public String getCnpj() {
        return documentNumber;
    }

    public void setCnpj(String cnpj) {
        this.documentNumber = normalizeBlank(cnpj);
    }

    public String getRazaoSocial() {
        return razaoSocial;
    }

    public void setRazaoSocial(String razaoSocial) {
        this.razaoSocial = normalizeBlank(razaoSocial);
    }

    public String getTenantEmail() {
        return tenantEmail != null && !tenantEmail.isBlank() ? tenantEmail : email;
    }

    public void setTenantEmail(String tenantEmail) {
        this.tenantEmail = normalizeBlank(tenantEmail);
    }

    public String getTelefone() {
        return telefone;
    }

    public void setTelefone(String telefone) {
        this.telefone = normalizeBlank(telefone);
    }

    public String getPhone() {
        return telefone;
    }

    public void setPhone(String phone) {
        this.telefone = normalizeBlank(phone);
    }

    public EnderecoRequest getEndereco() {
        return endereco;
    }

    public void setEndereco(EnderecoRequest endereco) {
        this.endereco = endereco;
    }

    public String getLogoUrl() {
        return logoUrl;
    }

    public void setLogoUrl(String logoUrl) {
        this.logoUrl = normalizeBlank(logoUrl);
    }

    public String getPrimaryColor() {
        return primaryColor;
    }

    public void setPrimaryColor(String primaryColor) {
        this.primaryColor = normalizeBlank(primaryColor);
    }

    public String getWebsite() {
        return website;
    }

    public void setWebsite(String website) {
        this.website = normalizeBlank(website);
    }

    // ── Helpers de Construção de Subdocumentos ────────────────────────────
    public boolean hasTenant() {
        return tenantType != null || (tenantName != null && !tenantName.isBlank());
    }

    public boolean hasAcademia() {
        if (tenantType != null) {
            return tenantType == TenantType.ACADEMIA;
        }
        return tenantName != null && !tenantName.isBlank();
    }

    private static String normalizeBlank(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public TenantBranding toTenantBranding() {
        return new TenantBranding(logoUrl, primaryColor, website);
    }

    public TenantContact toTenantContact() {
        Endereco domainAddress = endereco != null ? endereco.toDomain() : null;
        return new TenantContact(getTenantEmail(), telefone, domainAddress);
    }

    public static class EnderecoRequest {
        @Size(max = 150, message = "Rua deve ter no máximo 150 caracteres")
        private String rua;

        @Size(max = 20, message = "Número deve ter no máximo 20 caracteres")
        private String numero;

        @Size(max = 100, message = "Cidade deve ter no máximo 100 caracteres")
        private String cidade;

        @Size(min = 2, max = 2, message = "Estado (UF) deve ter 2 caracteres")
        @Pattern(regexp = "^[A-Za-z]{2}$", message = "Estado (UF) deve conter 2 letras")
        private String estado;

        @Size(min = 8, max = 9, message = "CEP deve ter entre 8 e 9 caracteres")
        @Pattern(regexp = "^\\d{5}-?\\d{3}$", message = "CEP inválido (use 00000-000 ou 00000000)")
        private String cep;

        public EnderecoRequest() {
        }

        public Endereco toDomain() {
            return new Endereco(rua, numero, cidade, estado, cep);
        }

        public String getRua() {
            return rua;
        }

        public void setRua(String rua) {
            this.rua = normalizeBlank(rua);
        }

        public String getNumero() {
            return numero;
        }

        public void setNumero(String numero) {
            this.numero = normalizeBlank(numero);
        }

        public String getCidade() {
            return cidade;
        }

        public void setCidade(String cidade) {
            this.cidade = normalizeBlank(cidade);
        }

        public String getEstado() {
            return estado;
        }

        public void setEstado(String estado) {
            this.estado = normalizeBlank(estado);
        }

        public String getCep() {
            return cep;
        }

        public void setCep(String cep) {
            this.cep = normalizeBlank(cep);
        }
    }
}
