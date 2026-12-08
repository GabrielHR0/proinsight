package com.prosup.proinsight.e2e;

import com.prosup.proinsight.bootstrap.RoleInitializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("e2e")
class MandatoryCpfModelingE2EIT extends E2ETestBase {

    @Test
    @DisplayName("[T1-F3-01] Registration with formatted valid CPF normalizes to 11 digits in /auth/me")
    void registerWithFormattedCpf_normalizesTo11DigitsInMe() {
        String rawCpf = nextValidCpf();
        ResponseEntity<Map> regResp = postMap("/api/v1/auth/register", Map.of(
                "userName", "cpf_reg_" + uniqueSuffix(),
                "email", "cpf_reg_" + uniqueSuffix() + "@proinsight-e2e.test",
                "password", DEFAULT_PASSWORD,
                "cpf", formatCpf(rawCpf)
        ), null, null);
        assertThat(regResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        String token = (String) regResp.getBody().get("token");
        ResponseEntity<Map> meResp = getMap("/api/v1/auth/me", token, null);
        assertThat(meResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(meResp.getBody().get("cpf")).isEqualTo(rawCpf);
    }

    @Test
    @DisplayName("[T1-F3-02] Admin user creation via POST /users with formatted CPF normalizes to 11 digits")
    @SuppressWarnings("unchecked")
    void adminCreateUserWithFormattedCpf_normalizesTo11Digits() {
        AuthSession owner = registerUser("f3own");
        TenantOnboardingResult acad = onboardAcademia(owner.token(), "F3 Users Gym", formatCnpj(nextValidCnpj()));

        String rawCpf = nextValidCpf();
        ResponseEntity<Map> createResp = postMap("/api/v1/users", Map.of(
                "userName", "staff_" + uniqueSuffix(),
                "email", "staff_" + uniqueSuffix() + "@proinsight-e2e.test",
                "password", DEFAULT_PASSWORD,
                "cpf", formatCpf(rawCpf),
                "academiaRoles", Map.of(acad.tenantId(), List.of(RoleInitializer.ROLE_EVALUATOR_ID))
        ), acad.freshToken(), acad.tenantId());

        assertThat(createResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(createResp.getBody().get("cpf")).isEqualTo(rawCpf);
        assertThat((List<String>) createResp.getBody().get("academiaIds")).contains(acad.tenantId());
    }

    @Test
    @DisplayName("[T1-F3-03] Client creation and update via /clientes and /clientes/com-imc normalize formatted CPF and set ativo=true")
    void createClientAndCreateClientWithImc_normalizeFormattedCpf() {
        AuthSession owner = registerUser("f3cli");
        TenantOnboardingResult acad = onboardAcademia(owner.token(), "F3 Client Gym", formatCnpj(nextValidCnpj()));

        String cpf1 = nextValidCpf();
        ResponseEntity<Map> c1Resp = postMap("/api/v1/clientes", Map.of(
                "fullName", "Client Plain",
                "email", "cp1_" + uniqueSuffix() + "@proinsight-e2e.test",
                "phone", "11999990001",
                "cpf", formatCpf(cpf1),
                "dataNascimento", "1990-05-10",
                "sexo", "MASCULINO",
                "academiaId", acad.tenantId(),
                "avaliadorId", owner.userId()
        ), acad.freshToken(), acad.tenantId());
        assertThat(c1Resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(c1Resp.getBody().get("cpf")).isEqualTo(cpf1);
        assertThat(c1Resp.getBody().get("ativo")).isEqualTo(true);

        String c1Id = (String) c1Resp.getBody().get("id");
        ResponseEntity<Map> getC1 = getMap("/api/v1/clientes/" + c1Id, acad.freshToken(), acad.tenantId());
        assertThat(getC1.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(getC1.getBody().get("cpf")).isEqualTo(cpf1);

        // PUT /api/v1/clientes/{id} with formatted CPF normalizes to 11 digits
        String updatedCpf1 = nextValidCpf();
        ResponseEntity<Map> putC1 = putMap("/api/v1/clientes/" + c1Id, Map.of(
                "fullName", "Client Plain Updated",
                "email", "cp1upd_" + uniqueSuffix() + "@proinsight-e2e.test",
                "phone", "11999990009",
                "cpf", formatCpf(updatedCpf1),
                "dataNascimento", "1990-05-10",
                "sexo", "MASCULINO",
                "academiaId", acad.tenantId(),
                "avaliadorId", owner.userId()
        ), acad.freshToken(), acad.tenantId());
        assertThat(putC1.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(putC1.getBody().get("cpf")).isEqualTo(updatedCpf1);
        assertThat(getMap("/api/v1/clientes/" + c1Id, acad.freshToken(), acad.tenantId()).getBody().get("cpf"))
                .isEqualTo(updatedCpf1);

        String cpf2 = nextValidCpf();
        ResponseEntity<Map> c2Resp = postMap("/api/v1/clientes/com-imc", Map.of(
                "fullName", "Client With IMC",
                "email", "cp2_" + uniqueSuffix() + "@proinsight-e2e.test",
                "phone", "11999990002",
                "cpf", formatCpf(cpf2),
                "dataNascimento", "1992-07-20",
                "sexo", "FEMININO",
                "academiaId", acad.tenantId(),
                "avaliadorId", owner.userId(),
                "pesoGramas", 62000,
                "alturaCm", 168
        ), acad.freshToken(), acad.tenantId());
        assertThat(c2Resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        Map<?, ?> c2 = (Map<?, ?>) c2Resp.getBody().get("cliente");
        assertThat(c2.get("cpf")).isEqualTo(cpf2);
        assertThat(c2.get("ativo")).isEqualTo(true);
        assertThat(c2Resp.getBody().get("avaliacao")).isNotNull();
    }

    @Test
    @DisplayName("[T1-F3-04] Same client CPF is allowed across two distinct academias (per-academia uniqueness)")
    void sameClientCpfAllowedAcrossDistinctAcademias() {
        AuthSession ownerA = registerUser("f3ownA");
        TenantOnboardingResult acadA = onboardAcademia(ownerA.token(), "F3 Gym A", formatCnpj(nextValidCnpj()));

        AuthSession ownerB = registerUser("f3ownB");
        TenantOnboardingResult acadB = onboardAcademia(ownerB.token(), "F3 Gym B", formatCnpj(nextValidCnpj()));

        String sharedCpf = nextValidCpf();
        String idA = createClient(acadA.freshToken(), acadA.tenantId(), ownerA.userId(),
                "Client In A", sharedCpf, "1988-02-14", "MASCULINO");
        String idB = createClient(acadB.freshToken(), acadB.tenantId(), ownerB.userId(),
                "Client In B", formatCpf(sharedCpf), "1988-02-14", "MASCULINO");

        assertThat(idA).isNotBlank();
        assertThat(idB).isNotBlank().isNotEqualTo(idA);
    }

    @Test
    @DisplayName("[T1-F3-05] PATCH /auth/me with valid formatted CPF updates and normalizes to 11 digits")
    void updateProfileValidFormattedCpf_updatesAndNormalizesTo11Digits() {
        AuthSession user = registerUser("f3patch");
        String updatedCpf = nextValidCpf();

        ResponseEntity<Map> patchResp = patchMap("/api/v1/auth/me", Map.of(
                "userName", "upd_" + uniqueSuffix(),
                "cpf", formatCpf(updatedCpf)
        ), user.token(), null);
        assertThat(patchResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(patchResp.getBody().get("cpf")).isEqualTo(updatedCpf);

        ResponseEntity<Map> meResp = getMap("/api/v1/auth/me", user.token(), null);
        assertThat(meResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(meResp.getBody().get("cpf")).isEqualTo(updatedCpf);
    }

    @Test
    @DisplayName("[T2-F3-01] Reject omitted, null, empty, and whitespace-only CPF across /auth/register, /users, /clientes, /clientes/com-imc, and PUT /clientes/{id}")
    void registerAndCreateUser_rejectNullBlankMissingCpf() {
        AuthSession owner = registerUser("f3blank");
        TenantOnboardingResult acad = onboardAcademia(owner.token(), "F3 Blank Gym", formatCnpj(nextValidCnpj()));
        String existingClientId = createClient(acad.freshToken(), acad.tenantId(), owner.userId(),
                "Existing Blank Guard", nextValidCpf(), "1990-01-01", "MASCULINO");

        List<String> blankValues = java.util.Arrays.asList(null, "", "   ");

        // Omitted CPF on /auth/register
        resetRateLimiters();
        ResponseEntity<Map> regOmitted = postMap("/api/v1/auth/register", Map.of(
                "userName", "nocpf_" + uniqueSuffix(),
                "email", "nocpf_" + uniqueSuffix() + "@proinsight-e2e.test",
                "password", DEFAULT_PASSWORD
        ), null, null);
        assertProblemDetail(regOmitted, HttpStatus.BAD_REQUEST);

        // Omitted CPF on POST /clientes, POST /clientes/com-imc, and PUT /clientes/{id}
        assertProblemDetail(postMap("/api/v1/clientes", Map.of(
                "fullName", "No CPF Client",
                "email", "nocpfc_" + uniqueSuffix() + "@proinsight-e2e.test",
                "phone", "11999990000",
                "dataNascimento", "1990-01-01",
                "sexo", "MASCULINO",
                "academiaId", acad.tenantId(),
                "avaliadorId", owner.userId()
        ), acad.freshToken(), acad.tenantId()), HttpStatus.BAD_REQUEST);

        assertProblemDetail(postMap("/api/v1/clientes/com-imc", Map.of(
                "fullName", "No CPF Client IMC",
                "email", "nocpfcimc_" + uniqueSuffix() + "@proinsight-e2e.test",
                "phone", "11999990000",
                "dataNascimento", "1990-01-01",
                "sexo", "FEMININO",
                "academiaId", acad.tenantId(),
                "avaliadorId", owner.userId(),
                "pesoGramas", 65000,
                "alturaCm", 170
        ), acad.freshToken(), acad.tenantId()), HttpStatus.BAD_REQUEST);

        assertProblemDetail(putMap("/api/v1/clientes/" + existingClientId, Map.of(
                "fullName", "No CPF Put Client",
                "email", "nocpfput_" + uniqueSuffix() + "@proinsight-e2e.test",
                "phone", "11999990000",
                "dataNascimento", "1990-01-01",
                "sexo", "MASCULINO",
                "academiaId", acad.tenantId(),
                "avaliadorId", owner.userId()
        ), acad.freshToken(), acad.tenantId()), HttpStatus.BAD_REQUEST);

        for (String val : blankValues) {
            resetRateLimiters();
            Map<String, Object> regBody = new HashMap<>();
            regBody.put("userName", "blank_" + uniqueSuffix());
            regBody.put("email", "blank_" + uniqueSuffix() + "@proinsight-e2e.test");
            regBody.put("password", DEFAULT_PASSWORD);
            regBody.put("cpf", val);
            assertProblemDetail(postMap("/api/v1/auth/register", regBody, null, null), HttpStatus.BAD_REQUEST);

            Map<String, Object> userBody = new HashMap<>();
            userBody.put("userName", "ublank_" + uniqueSuffix());
            userBody.put("email", "ublank_" + uniqueSuffix() + "@proinsight-e2e.test");
            userBody.put("password", DEFAULT_PASSWORD);
            userBody.put("cpf", val);
            userBody.put("academiaRoles", Map.of(acad.tenantId(), List.of(RoleInitializer.ROLE_EVALUATOR_ID)));
            assertProblemDetail(postMap("/api/v1/users", userBody, acad.freshToken(), acad.tenantId()), HttpStatus.BAD_REQUEST);

            Map<String, Object> clientBody = new HashMap<>();
            clientBody.put("fullName", "Blank Client");
            clientBody.put("email", "cblank_" + uniqueSuffix() + "@proinsight-e2e.test");
            clientBody.put("phone", "11999990000");
            clientBody.put("cpf", val);
            clientBody.put("dataNascimento", "1990-01-01");
            clientBody.put("sexo", "MASCULINO");
            clientBody.put("academiaId", acad.tenantId());
            clientBody.put("avaliadorId", owner.userId());
            assertProblemDetail(postMap("/api/v1/clientes", clientBody, acad.freshToken(), acad.tenantId()), HttpStatus.BAD_REQUEST);

            Map<String, Object> clientImcBody = new HashMap<>(clientBody);
            clientImcBody.put("email", "cblankimc_" + uniqueSuffix() + "@proinsight-e2e.test");
            clientImcBody.put("pesoGramas", 70000);
            clientImcBody.put("alturaCm", 175);
            assertProblemDetail(postMap("/api/v1/clientes/com-imc", clientImcBody, acad.freshToken(), acad.tenantId()), HttpStatus.BAD_REQUEST);

            Map<String, Object> clientPutBody = new HashMap<>(clientBody);
            clientPutBody.put("email", "cblankput_" + uniqueSuffix() + "@proinsight-e2e.test");
            assertProblemDetail(putMap("/api/v1/clientes/" + existingClientId, clientPutBody, acad.freshToken(), acad.tenantId()),
                    HttpStatus.BAD_REQUEST);
        }
    }

    @Test
    @DisplayName("[T2-F3-02] Reject invalid check digits and repeated-digit CPFs across /auth/register, /users, /clientes, /clientes/com-imc, and PUT /clientes/{id}")
    void invalidCheckDigitsAndRepeatedDigitsCpf_rejectedAcrossAllEntrypoints() {
        AuthSession owner = registerUser("f3inv");
        TenantOnboardingResult acad = onboardAcademia(owner.token(), "F3 Invalid CPF Gym", formatCnpj(nextValidCnpj()));
        String existingClientId = createClient(acad.freshToken(), acad.tenantId(), owner.userId(),
                "Existing Inv Guard", nextValidCpf(), "1990-01-01", "MASCULINO");

        String valid = nextValidCpf();
        int flippedLast = ((valid.charAt(10) - '0') + 1) % 10;
        String badCheckDigit = valid.substring(0, 10) + flippedLast;

        List<String> invalidCpfs = List.of("11111111111", "00000000000", badCheckDigit, "12345");
        for (String badCpf : invalidCpfs) {
            resetRateLimiters();
            assertProblemDetail(postMap("/api/v1/auth/register", Map.of(
                    "userName", "invreg_" + uniqueSuffix(),
                    "email", "invreg_" + uniqueSuffix() + "@proinsight-e2e.test",
                    "password", DEFAULT_PASSWORD,
                    "cpf", badCpf
            ), null, null), HttpStatus.BAD_REQUEST);

            assertProblemDetail(postMap("/api/v1/users", Map.of(
                    "userName", "invusr_" + uniqueSuffix(),
                    "email", "invusr_" + uniqueSuffix() + "@proinsight-e2e.test",
                    "password", DEFAULT_PASSWORD,
                    "cpf", badCpf,
                    "academiaRoles", Map.of(acad.tenantId(), List.of(RoleInitializer.ROLE_EVALUATOR_ID))
            ), acad.freshToken(), acad.tenantId()), HttpStatus.BAD_REQUEST);

            assertProblemDetail(postMap("/api/v1/clientes", Map.of(
                    "fullName", "Invalid Client",
                    "email", "invc_" + uniqueSuffix() + "@proinsight-e2e.test",
                    "phone", "11999990000",
                    "cpf", badCpf,
                    "dataNascimento", "1990-01-01",
                    "sexo", "MASCULINO",
                    "academiaId", acad.tenantId(),
                    "avaliadorId", owner.userId()
            ), acad.freshToken(), acad.tenantId()), HttpStatus.BAD_REQUEST);

            assertProblemDetail(postMap("/api/v1/clientes/com-imc", Map.of(
                    "fullName", "Invalid Client IMC",
                    "email", "invcimc_" + uniqueSuffix() + "@proinsight-e2e.test",
                    "phone", "11999990000",
                    "cpf", badCpf,
                    "dataNascimento", "1990-01-01",
                    "sexo", "FEMININO",
                    "academiaId", acad.tenantId(),
                    "avaliadorId", owner.userId(),
                    "pesoGramas", 65000,
                    "alturaCm", 170
            ), acad.freshToken(), acad.tenantId()), HttpStatus.BAD_REQUEST);

            assertProblemDetail(putMap("/api/v1/clientes/" + existingClientId, Map.of(
                    "fullName", "Invalid Client PUT",
                    "email", "invput_" + uniqueSuffix() + "@proinsight-e2e.test",
                    "phone", "11999990000",
                    "cpf", badCpf,
                    "dataNascimento", "1990-01-01",
                    "sexo", "MASCULINO",
                    "academiaId", acad.tenantId(),
                    "avaliadorId", owner.userId()
            ), acad.freshToken(), acad.tenantId()), HttpStatus.BAD_REQUEST);
        }
    }

    @Test
    @DisplayName("[T2-F3-03] PATCH /auth/me rejects blanking or setting invalid CPF and preserves original CPF when omitted")
    void updateProfile_rejectsClearingOrInvalidCpf_andPreservesOriginal() {
        AuthSession user = registerUser("f3keep");

        assertProblemDetail(patchMap("/api/v1/auth/me", Map.of("cpf", ""), user.token(), null), HttpStatus.BAD_REQUEST);
        assertProblemDetail(patchMap("/api/v1/auth/me", Map.of("cpf", "   "), user.token(), null), HttpStatus.BAD_REQUEST);
        assertProblemDetail(patchMap("/api/v1/auth/me", Map.of("cpf", "11111111111"), user.token(), null), HttpStatus.BAD_REQUEST);

        // Updating only userName (omitting cpf) must preserve existing CPF
        String newUserName = "kept_" + uniqueSuffix();
        ResponseEntity<Map> patchNameOnly = patchMap("/api/v1/auth/me", Map.of(
                "userName", newUserName
        ), user.token(), null);
        assertThat(patchNameOnly.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(patchNameOnly.getBody().get("userName")).isEqualTo(newUserName);
        assertThat(patchNameOnly.getBody().get("cpf")).isEqualTo(user.cpf());

        ResponseEntity<Map> meResp = getMap("/api/v1/auth/me", user.token(), null);
        assertThat(meResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(meResp.getBody().get("userName")).isEqualTo(newUserName);
        assertThat(meResp.getBody().get("cpf")).isEqualTo(user.cpf());
    }

    @Test
    @DisplayName("[T2-F3-04] Global duplicate user CPF rejected across formatted and unformatted inputs (409 Conflict), including PATCH /auth/me")
    void duplicateUserCpf_rejectedGloballyAcrossFormattedAndRaw() {
        AuthSession owner = registerUser("f3dupown");
        TenantOnboardingResult acad = onboardAcademia(owner.token(), "F3 Dup User Gym", formatCnpj(nextValidCnpj()));

        String rawCpf = owner.cpf();
        resetRateLimiters();
        ResponseEntity<Map> dupReg = postMap("/api/v1/auth/register", Map.of(
                "userName", "dup_reg_" + uniqueSuffix(),
                "email", "dup_reg_" + uniqueSuffix() + "@proinsight-e2e.test",
                "password", DEFAULT_PASSWORD,
                "cpf", formatCpf(rawCpf)
        ), null, null);
        assertProblemDetail(dupReg, HttpStatus.CONFLICT);

        ResponseEntity<Map> dupUser = postMap("/api/v1/users", Map.of(
                "userName", "dup_usr_" + uniqueSuffix(),
                "email", "dup_usr_" + uniqueSuffix() + "@proinsight-e2e.test",
                "password", DEFAULT_PASSWORD,
                "cpf", rawCpf,
                "academiaRoles", Map.of(acad.tenantId(), List.of(RoleInitializer.ROLE_EVALUATOR_ID))
        ), acad.freshToken(), acad.tenantId());
        assertProblemDetail(dupUser, HttpStatus.CONFLICT);

        // PATCH /api/v1/auth/me attempting to change own CPF to another user's CPF -> 409 Conflict
        AuthSession otherUser = registerUser("f3dupother");
        ResponseEntity<Map> dupPatch = patchMap("/api/v1/auth/me", Map.of(
                "cpf", formatCpf(rawCpf)
        ), otherUser.token(), null);
        assertProblemDetail(dupPatch, HttpStatus.CONFLICT);
        assertThat(getMap("/api/v1/auth/me", otherUser.token(), null).getBody().get("cpf"))
                .isEqualTo(otherUser.cpf());
    }

    @Test
    @DisplayName("[T2-F3-05] Per-academia duplicate client CPF rejected across formatted/unformatted (/clientes, /clientes/com-imc, PUT /clientes/{id})")
    void duplicateClientCpfWithinSameAcademia_rejectedWith409() {
        AuthSession owner = registerUser("f3dupcli");
        TenantOnboardingResult acad = onboardAcademia(owner.token(), "F3 Dup Client Gym", formatCnpj(nextValidCnpj()));

        String rawCpf = nextValidCpf();
        createClient(acad.freshToken(), acad.tenantId(), owner.userId(),
                "Original Client", rawCpf, "1991-04-12", "MASCULINO");

        ResponseEntity<Map> dupPlain = postMap("/api/v1/clientes", Map.of(
                "fullName", "Dup Client Plain",
                "email", "dup1_" + uniqueSuffix() + "@proinsight-e2e.test",
                "phone", "11999990001",
                "cpf", formatCpf(rawCpf),
                "dataNascimento", "1991-04-12",
                "sexo", "MASCULINO",
                "academiaId", acad.tenantId(),
                "avaliadorId", owner.userId()
        ), acad.freshToken(), acad.tenantId());
        assertProblemDetail(dupPlain, HttpStatus.CONFLICT);

        ResponseEntity<Map> dupImc = postMap("/api/v1/clientes/com-imc", Map.of(
                "fullName", "Dup Client IMC",
                "email", "dup2_" + uniqueSuffix() + "@proinsight-e2e.test",
                "phone", "11999990002",
                "cpf", formatCpf(rawCpf),
                "dataNascimento", "1991-04-12",
                "sexo", "MASCULINO",
                "academiaId", acad.tenantId(),
                "avaliadorId", owner.userId(),
                "pesoGramas", 78000,
                "alturaCm", 180
        ), acad.freshToken(), acad.tenantId());
        assertProblemDetail(dupImc, HttpStatus.CONFLICT);

        // Second legitimate client cannot be updated to collide with rawCpf in same academia
        String otherCpf = nextValidCpf();
        String client2Id = createClient(acad.freshToken(), acad.tenantId(), owner.userId(),
                "Second Client", otherCpf, "1991-04-12", "MASCULINO");
        ResponseEntity<Map> dupPut = putMap("/api/v1/clientes/" + client2Id, Map.of(
                "fullName", "Second Client Collide",
                "email", "dupput_" + uniqueSuffix() + "@proinsight-e2e.test",
                "phone", "11999990003",
                "cpf", formatCpf(rawCpf),
                "dataNascimento", "1991-04-12",
                "sexo", "MASCULINO",
                "academiaId", acad.tenantId(),
                "avaliadorId", owner.userId()
        ), acad.freshToken(), acad.tenantId());
        assertProblemDetail(dupPut, HttpStatus.CONFLICT);

        ResponseEntity<List> listResp = getList("/api/v1/clientes", acad.freshToken(), acad.tenantId());
        assertThat(listResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(listResp.getBody()).hasSize(2);
    }
}
