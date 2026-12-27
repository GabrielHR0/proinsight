package com.prosup.proinsight.api.dto.request;

import com.prosup.proinsight.domain.enums.Protocolo;
import com.prosup.proinsight.domain.model.Endereco;
import com.prosup.proinsight.infrastructure.persistence.document.TenantType;
import com.prosup.proinsight.testutil.TestDocumentGenerator;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class DocumentDtoValidationTest {

    private static Validator validator;

    @BeforeAll
    static void initValidator() {
        validator = Validation.buildDefaultValidatorFactory().getValidator();
    }

    @Test
    @DisplayName("RegisterRequest: exige CPF válido; ACADEMIA exige CNPJ válido; PERSONAL/tenantless permite sem CNPJ")
    void registerRequest_validationMatrix() {
        RegisterRequest validSimple = new RegisterRequest();
        validSimple.setEmail("a@test.com");
        validSimple.setPassword("Senha@123");
        validSimple.setUserName("user_ok");
        validSimple.setCpf(TestDocumentGenerator.formatCpf(TestDocumentGenerator.nextValidCpf()));
        assertThat(validator.validate(validSimple)).isEmpty();

        // Missing, blank, repeated, invalid CPF rejected
        for (String badCpf : new String[]{null, "", "   ", "11111111111", "12345"}) {
            RegisterRequest bad = new RegisterRequest();
            bad.setEmail("a@test.com");
            bad.setPassword("Senha@123");
            bad.setUserName("user_ok");
            bad.setCpf(badCpf);
            assertThat(validator.validate(bad)).isNotEmpty();
        }

        // ACADEMIA without CNPJ or with all-zero CNPJ rejected
        RegisterRequest acadNoCnpj = new RegisterRequest();
        acadNoCnpj.setEmail("a@test.com");
        acadNoCnpj.setPassword("Senha@123");
        acadNoCnpj.setUserName("owner_ok");
        acadNoCnpj.setCpf(TestDocumentGenerator.nextValidCpf());
        acadNoCnpj.setTenantType(TenantType.ACADEMIA);
        acadNoCnpj.setTenantName("Academia Teste");
        assertThat(validator.validate(acadNoCnpj)).isNotEmpty();

        acadNoCnpj.setCnpj("00000000000000");
        assertThat(validator.validate(acadNoCnpj)).isNotEmpty();

        acadNoCnpj.setCnpj(TestDocumentGenerator.formatCnpj(TestDocumentGenerator.nextValidCnpj()));
        assertThat(validator.validate(acadNoCnpj)).isEmpty();

        // Endereco UF & CEP validation
        RegisterRequest.EnderecoRequest end = new RegisterRequest.EnderecoRequest();
        end.setEstado("1A");
        end.setCep("1234");
        acadNoCnpj.setEndereco(end);
        assertThat(validator.validate(acadNoCnpj)).isNotEmpty();

        end.setEstado("SP");
        end.setCep("01305-000");
        assertThat(validator.validate(acadNoCnpj)).isEmpty();
    }

    @Test
    @DisplayName("UserRequest: exige @NotBlank e @CPF válido sem converter vazio para null")
    void userRequest_validation() {
        UserRequest req = new UserRequest("u1", "u1@test.com", "Senha@123", Map.of());
        req.setCpf(" " + TestDocumentGenerator.formatCpf(TestDocumentGenerator.nextValidCpf()) + " ");
        assertThat(validator.validate(req)).isEmpty();

        for (String badCpf : new String[]{null, "", "   ", "00000000000", "12345678901"}) {
            UserRequest bad = new UserRequest("u1", "u1@test.com", "Senha@123", Map.of());
            bad.setCpf(badCpf);
            Set<ConstraintViolation<UserRequest>> violations = validator.validate(bad);
            assertThat(violations).isNotEmpty();
        }
    }

    @Test
    @DisplayName("UpdateProfileRequest: null preserva CPF; vazio/espaços/inválido rejeitados; CPF válido aceito")
    void updateProfileRequest_validation() {
        assertThat(validator.validate(new UpdateProfileRequest("novo_nome", null, null))).isEmpty();
        assertThat(validator.validate(new UpdateProfileRequest(null, "", null))).isEmpty();
        assertThat(validator.validate(new UpdateProfileRequest(null, null,
                " " + TestDocumentGenerator.formatCpf(TestDocumentGenerator.nextValidCpf()) + " "))).isEmpty();

        assertThat(validator.validate(new UpdateProfileRequest(null, null, ""))).isNotEmpty();
        assertThat(validator.validate(new UpdateProfileRequest(null, null, "   "))).isNotEmpty();
        assertThat(validator.validate(new UpdateProfileRequest(null, null, "11111111111"))).isNotEmpty();
        assertThat(validator.validate(new UpdateProfileRequest(null, null, "123"))).isNotEmpty();
    }

    @Test
    @DisplayName("OnboardingAcademiaRequest: exige @NotBlank/@CNPJ (rejeita 00000000000000) e valida UF/CEP")
    void onboardingAcademiaRequest_validation() {
        OnboardingAcademiaRequest req = new OnboardingAcademiaRequest();
        req.setName("Academia Fit");
        req.setDocumentNumber(TestDocumentGenerator.formatCnpj(TestDocumentGenerator.nextValidCnpj()));
        req.setEndereco(new Endereco("Rua A", "10", "São Paulo", "SP", "01000-000"));
        assertThat(validator.validate(req)).isEmpty();

        req.setDocumentNumber("");
        assertThat(validator.validate(req)).isNotEmpty();

        req.setDocumentNumber("00000000000000");
        assertThat(validator.validate(req)).isNotEmpty();

        req.setDocumentNumber("12345678000100");
        assertThat(validator.validate(req)).isNotEmpty();

        req.setDocumentNumber(TestDocumentGenerator.nextValidCnpj());
        req.setEndereco(new Endereco("Rua A", "10", "São Paulo", "S1", "abc"));
        assertThat(validator.validate(req)).isNotEmpty();
    }

    @Test
    @DisplayName("TenantRequest: permite documentNumber nulo (partial PUT / PERSONAL), rejeita vazio/inválido")
    void tenantRequest_validation() {
        TenantRequest partialPut = new TenantRequest("Beta Switched Personal", null, null, TenantType.PERSONAL_AUTONOMO);
        assertThat(validator.validate(partialPut)).isEmpty();

        TenantRequest blankDoc = new TenantRequest("Tenant", "   ", null, TenantType.ACADEMIA);
        assertThat(validator.validate(blankDoc)).isNotEmpty();

        TenantRequest zeroCnpj = new TenantRequest("Tenant", "00000000000000", null, TenantType.ACADEMIA);
        assertThat(validator.validate(zeroCnpj)).isNotEmpty();

        TenantRequest personalCpf = new TenantRequest("Personal", TestDocumentGenerator.nextValidCpf(), null, TenantType.PERSONAL_AUTONOMO);
        assertThat(validator.validate(personalCpf)).isEmpty();

        TenantRequest partialPersonalCpf = new TenantRequest("Personal", TestDocumentGenerator.nextValidCpf(), null, null);
        assertThat(validator.validate(partialPersonalCpf)).isEmpty();

        TenantRequest badColor = new TenantRequest(
                "Tenant", TestDocumentGenerator.nextValidCnpj(), null, TenantType.ACADEMIA,
                "bad-email", null, new Endereco("Rua", "1", "Cidade", "S1", "999"),
                null, "red", null);
        assertThat(validator.validate(badColor)).hasSizeGreaterThanOrEqualTo(3);
    }

    @Test
    @DisplayName("MinhaAcademiaRequest: permite cnpj nulo (partial PUT) e rejeita cnpj inválido ou zeros")
    void minhaAcademiaRequest_validation() {
        MinhaAcademiaRequest partial = new MinhaAcademiaRequest();
        partial.setNomeFantasia("Seed Gym Updated");
        partial.setTelefone("11988887777");
        assertThat(validator.validate(partial)).isEmpty();

        partial.setCnpj("");
        assertThat(validator.validate(partial)).isNotEmpty();

        partial.setCnpj("123");
        assertThat(validator.validate(partial)).isNotEmpty();

        partial.setCnpj("00000000000000");
        assertThat(validator.validate(partial)).isNotEmpty();

        partial.setCnpj(TestDocumentGenerator.formatCnpj(TestDocumentGenerator.nextValidCnpj()));
        assertThat(validator.validate(partial)).isEmpty();
    }

    @Test
    @DisplayName("DTOs de VO2 max validam resultado, FC, peso, inclinacao e amostras de FC")
    void dtosVo2Max_validation() {
        var teste = new TesteVo2MaxDto(Protocolo.COOPER, 0.0);
        teste.setFrequenciaCardiaca(120);
        teste.setPesoKg(70.0);
        teste.setInclinacaoPercent(0.0);
        assertThat(validator.validate(teste)).isEmpty();

        var testeInvalido = new TesteVo2MaxDto(null, null);
        testeInvalido.setFrequenciaCardiaca(0);
        testeInvalido.setPesoKg(0.0);
        testeInvalido.setInclinacaoPercent(-0.1);
        assertThat(validator.validate(testeInvalido))
            .extracting(violation -> violation.getPropertyPath().toString())
            .containsExactlyInAnyOrder(
                "protocolo", "resultado", "frequenciaCardiaca", "pesoKg", "inclinacaoPercent");

        var amostra = new MedicaoFrequenciaCardiacaDto(0, 100);
        assertThat(validator.validate(amostra)).isEmpty();

        var amostraInvalida = new MedicaoFrequenciaCardiacaDto(null, null);
        assertThat(validator.validate(amostraInvalida)).hasSize(2);

        amostra.setTempoDecorridoSegundos(-1);
        amostra.setFcBpm(0);
        assertThat(validator.validate(amostra)).hasSize(2);
    }

    @Test
    @DisplayName("AcademiaRequest: exige @NotBlank + @CNPJ válido e valida endereco quando presente")
    void academiaRequest_validation() {
        AcademiaRequest valid = new AcademiaRequest(
                "owner-1", "Gym Test", null,
                TestDocumentGenerator.formatCnpj(TestDocumentGenerator.nextValidCnpj()),
                null, "11999999999");
        assertThat(validator.validate(valid)).isEmpty();

        AcademiaRequest zeroCnpj = new AcademiaRequest(
                "owner-1", "Gym Test", null, "00000000000000", null, null);
        assertThat(validator.validate(zeroCnpj)).isNotEmpty();

        AcademiaRequest badEndereco = new AcademiaRequest(
                "owner-1", "Gym Test", null, TestDocumentGenerator.nextValidCnpj(),
                new AcademiaRequest.EnderecoRequest("Rua", "1", "SP", "1", "123"), null);
        assertThat(validator.validate(badEndereco)).isNotEmpty();
    }
}
