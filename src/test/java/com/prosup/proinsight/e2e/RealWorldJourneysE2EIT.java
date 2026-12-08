package com.prosup.proinsight.e2e;

import com.prosup.proinsight.bootstrap.RoleInitializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("e2e")
@ExtendWith(OutputCaptureExtension.class)
class RealWorldJourneysE2EIT extends E2ETestBase {

    private static final Pattern RESET_TOKEN_PATTERN =
            Pattern.compile("Password reset link for ([^:]+): [^\\s?]+\\?token=([A-Za-z0-9_\\-]+)");

    private String extractLastResetToken(CapturedOutput output, String email) {
        Matcher matcher = RESET_TOKEN_PATTERN.matcher(output.getOut() + "\n" + output.getErr());
        String found = null;
        while (matcher.find()) {
            if (email.equalsIgnoreCase(matcher.group(1).trim())) {
                found = matcher.group(2).trim();
            }
        }
        assertThat(found).as("Expected password reset log token for %s", email).isNotBlank();
        return found;
    }

    @Test
    @DisplayName("[T4-J1] Academia onboarding, staff invites, seat=5 limit, shared 70yo client IMC + Cooper + Fullerton Funcional")
    @SuppressWarnings("unchecked")
    void journey1_academiaOnboardingStaffSharingEvaluationsAndSeatLimit() {
        AuthSession owner = registerUser("j1own");
        ResponseEntity<Map> ownerMe = getMap("/api/v1/auth/me", owner.token(), null);
        assertThat(ownerMe.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(ownerMe.getBody().get("cpf")).isEqualTo(owner.cpf());

        TenantOnboardingResult acad = onboardAcademia(owner.token(), "Jornada Academia Pro", formatCnpj(nextValidCnpj()));
        String acadId = acad.tenantId();
        assertThat(((Map<?, ?>) acad.tenant().get("settings")).get("allowStaffSharing")).isEqualTo(true);

        // Invite Employee (seat 2) and Evaluator (seat 3)
        ResponseEntity<Map> empInv = postMap("/api/v1/tenants/" + acadId + "/invites", Map.of(
                "roleId", RoleInitializer.ROLE_EMPLOYEE_ID,
                "maxUses", 1
        ), acad.freshToken(), acadId);
        ResponseEntity<Map> evalInv = postMap("/api/v1/tenants/" + acadId + "/invites", Map.of(
                "roleId", RoleInitializer.ROLE_EVALUATOR_ID,
                "maxUses", 1
        ), acad.freshToken(), acadId);

        AuthSession empReg = registerUser("j1emp");
        ResponseEntity<Map> empJoin = postMap("/api/v1/onboarding/join",
                Map.of("code", empInv.getBody().get("code")), empReg.token(), null);
        assertThat(empJoin.getStatusCode()).isEqualTo(HttpStatus.OK);
        String empToken = (String) ((Map<?, ?>) empJoin.getBody().get("auth")).get("token");

        AuthSession evalReg = registerUser("j1eval");
        ResponseEntity<Map> evalJoin = postMap("/api/v1/onboarding/join",
                Map.of("code", evalInv.getBody().get("code")), evalReg.token(), null);
        assertThat(evalJoin.getStatusCode()).isEqualTo(HttpStatus.OK);
        String evalToken = (String) ((Map<?, ?>) evalJoin.getBody().get("auth")).get("token");

        // Fill seats 4 and 5 via POST /users; 6th seat must fail with 422
        for (int s = 4; s <= 5; s++) {
            assertThat(postMap("/api/v1/users", Map.of(
                    "userName", "j1s" + s + "_" + uniqueSuffix(),
                    "email", "j1s" + s + "_" + uniqueSuffix() + "@proinsight-e2e.test",
                    "password", DEFAULT_PASSWORD,
                    "cpf", nextValidCpf(),
                    "academiaRoles", Map.of(acadId, List.of(RoleInitializer.ROLE_EVALUATOR_ID))
            ), acad.freshToken(), acadId).getStatusCode()).isEqualTo(HttpStatus.CREATED);
        }
        assertProblemDetail(postMap("/api/v1/users", Map.of(
                "userName", "j1s6_" + uniqueSuffix(),
                "email", "j1s6_" + uniqueSuffix() + "@proinsight-e2e.test",
                "password", DEFAULT_PASSWORD,
                "cpf", nextValidCpf(),
                "academiaRoles", Map.of(acadId, List.of(RoleInitializer.ROLE_EVALUATOR_ID))
        ), acad.freshToken(), acadId), HttpStatus.UNPROCESSABLE_ENTITY);

        // Employee registers a 70-year-old female client with initial IMC
        String birth70 = LocalDate.now().minusYears(70).toString();
        ResponseEntity<Map> clientWithImc = postMap("/api/v1/clientes/com-imc", Map.of(
                "fullName", "Dona Maria Senior",
                "email", "maria_" + uniqueSuffix() + "@proinsight-e2e.test",
                "phone", "11977776666",
                "cpf", formatCpf(nextValidCpf()),
                "dataNascimento", birth70,
                "sexo", "FEMININO",
                "academiaId", acadId,
                "avaliadorId", empReg.userId(),
                "pesoGramas", 64000,
                "alturaCm", 160
        ), empToken, acadId);
        assertThat(clientWithImc.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        Map<?, ?> clientMap = (Map<?, ?>) clientWithImc.getBody().get("cliente");
        assertThat(clientMap.get("ativo")).isEqualTo(true);
        String clientId = (String) clientMap.get("id");

        // Evaluator reads shared client and pre-evaluation data (allowStaffSharing=true)
        ResponseEntity<Map> preEval = getMap(
                "/api/v1/avaliacoes/protocolo_vo2max_cooper/dados-pre-avaliacao/" + clientId,
                evalToken, acadId);
        assertThat(preEval.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(((Number) preEval.getBody().get("idade")).intValue()).isEqualTo(70);
        assertThat(((Number) preEval.getBody().get("peso_kg")).doubleValue()).isEqualTo(64.0);
        assertThat(((Number) preEval.getBody().get("altura_cm")).intValue()).isEqualTo(160);

        // Evaluator performs Cooper VO2Max
        ResponseEntity<Map> cooperResp = postMap("/api/v1/avaliacoes/vo2max", Map.of(
                "cliente_id", clientId,
                "protocolo_id", "protocolo_vo2max_cooper",
                "avaliador_id", evalReg.userId(),
                "resultado", 1850.0
        ), evalToken, acadId);
        assertThat(cooperResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(cooperResp.getBody().get("classificacao")).isNotNull();

        // Evaluator performs full 6-test Fullerton Funcional battery
        ResponseEntity<Map> funcionalResp = postMap("/api/v1/avaliacoes/funcional", Map.of(
                "cliente_id", clientId,
                "protocolo_id", "protocolo_avaliacao_funcional_idoso",
                "avaliador_id", evalReg.userId(),
                "testes", List.of(
                        Map.of("teste", "SENTAR_LEVANTAR_30S", "valor", 14.0),
                        Map.of("teste", "FLEXAO_COTOVELO_30S", "valor", 12.0),
                        Map.of("teste", "MARCHA_ESTACIONARIA_2MIN", "valor", 110.0),
                        Map.of("teste", "SENTAR_ALCANCAR_PES", "valor", 5.0),
                        Map.of("teste", "ALCANCAR_COSTAS", "valor", -2.0),
                        Map.of("teste", "LEVANTAR_CAMINHAR_2M5", "valor", 6.5)
                )
        ), evalToken, acadId);
        assertThat(funcionalResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat((List<?>) funcionalResp.getBody().get("resultados")).hasSize(6);

        // Unified history shows all 3 evaluations (FUNCIONAL, VO2_MAX, IMC)
        ResponseEntity<List> history = getList("/api/v1/clientes/" + clientId + "/avaliacoes", evalToken, acadId);
        assertThat(history.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(history.getBody()).hasSize(3);
    }

    @Test
    @DisplayName("[T4-J2] Personal Autonomo workflow: catalog explore, seats=1, allowStaffSharing=false, Esteira VO2Max + IMC, refresh reuse family revocation")
    void journey2_personalAutonomoClinicalWorkflowEsteiraAndRefreshReuseAttack() {
        AuthSession personalUser = registerUser("j2pers");

        // 0-tenant catalog exploration & favorites
        assertThat(getList("/api/v1/avaliacoes/protocolos", personalUser.token(), null).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(getMap("/api/v1/avaliacoes/hub?userId=" + personalUser.userId(), personalUser.token(), null).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(getList("/api/v1/tabelas_classificacao", personalUser.token(), null).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(postMap("/api/v1/avaliacoes/favoritos?userId=" + personalUser.userId()
                + "&protocoloId=protocolo_vo2max_esteira_incremental", Map.of(), personalUser.token(), null).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertProblemDetail(getMap("/api/v1/clientes", personalUser.token(), null), HttpStatus.FORBIDDEN);

        // Onboard Personal Autonomo
        TenantOnboardingResult personal = onboardPersonal(personalUser.token(), "Studio Personal J2");
        String tenantId = personal.tenantId();
        assertThat(((Map<?, ?>) personal.tenant().get("settings")).get("allowStaffSharing")).isEqualTo(false);

        // Purchase personal_pro with VIP coupon PRO2026
        ResponseEntity<Map> buyPro = postMap("/api/v1/tenants/" + tenantId + "/purchase-plan", Map.of(
                "planKey", "personal_pro",
                "priceId", "price_personal_pro_mensal",
                "couponCode", "PRO2026"
        ), personal.freshToken(), tenantId);
        assertThat(buyPro.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(buyPro.getBody().get("activePlanKey")).isEqualTo("personal_pro");

        // Cannot add second member (seats=1 / no staff seats)
        AuthSession stranger = registerUser("j2str");
        assertProblemDetail(postMap("/api/v1/tenants/" + tenantId + "/members/" + stranger.userId(),
                Map.of(), personal.freshToken(), tenantId), HttpStatus.UNPROCESSABLE_ENTITY);

        // Create 30yo client + IMC + Esteira Incremental VO2Max
        String clientId = createClient(personal.freshToken(), tenantId, personalUser.userId(),
                "Carlos Atleta", formatCpf(nextValidCpf()), LocalDate.now().minusYears(30).toString(), "MASCULINO");

        assertThat(postMap("/api/v1/avaliacoes/imc", Map.of(
                "cliente_id", clientId,
                "protocolo_id", "protocolo_imc_oms",
                "avaliador_id", personalUser.userId(),
                "peso_gramas", 78500,
                "altura_cm", 179
        ), personal.freshToken(), tenantId).getStatusCode()).isEqualTo(HttpStatus.OK);

        ResponseEntity<Map> esteiraResp = postMap("/api/v1/avaliacoes/vo2max", Map.of(
                "cliente_id", clientId,
                "protocolo_id", "protocolo_vo2max_esteira_incremental",
                "avaliador_id", personalUser.userId(),
                "resultado", 12.5,
                "inclinacao_percent", 2.0,
                "frequencias_cardiacas", List.of(
                        Map.of("tempo_decorrido_segundos", 60, "fc_bpm", 135),
                        Map.of("tempo_decorrido_segundos", 120, "fc_bpm", 152)
                )
        ), personal.freshToken(), tenantId);
        assertThat(esteiraResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(getList("/api/v1/clientes/" + clientId + "/avaliacoes", personal.freshToken(), tenantId).getBody())
                .hasSize(2);

        // Refresh rotation then reuse attack -> entire token family revoked
        String rt1 = personal.refreshToken();
        ResponseEntity<Map> rot = refreshRequest(rt1, null);
        assertThat(rot.getStatusCode()).isEqualTo(HttpStatus.OK);
        String rt2 = (String) rot.getBody().get("refreshToken");

        assertProblemDetail(refreshRequest(rt1, null), HttpStatus.UNAUTHORIZED);
        assertProblemDetail(refreshRequest(rt2, null), HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("[T4-J3] Multi-tenant user switching (role_admin in A, role_evaluator in B) enforces cross-tenant isolation & blocks SUPER_ADMIN injection")
    void journey3_multiTenantMultiRoleSwitchingIsolationAndRoleInjectionGuard() {
        ensureSuperAdminRole();
        AuthSession ownerA = registerUser("j3ownA");
        TenantOnboardingResult acadA = onboardAcademia(ownerA.token(), "J3 Academia A", formatCnpj(nextValidCnpj()));
        AuthSession ownerB = registerUser("j3ownB");
        TenantOnboardingResult acadB = onboardAcademia(ownerB.token(), "J3 Academia B", formatCnpj(nextValidCnpj()));

        // Multi-user M joins A as admin and B as evaluator
        ResponseEntity<Map> invA = postMap("/api/v1/tenants/" + acadA.tenantId() + "/invites",
                Map.of("roleId", RoleInitializer.ROLE_ADMIN_ID, "maxUses", 1), acadA.freshToken(), acadA.tenantId());
        ResponseEntity<Map> invB = postMap("/api/v1/tenants/" + acadB.tenantId() + "/invites",
                Map.of("roleId", RoleInitializer.ROLE_EVALUATOR_ID, "maxUses", 1), acadB.freshToken(), acadB.tenantId());

        AuthSession multi = registerUser("j3multi");
        assertThat(postMap("/api/v1/onboarding/join", Map.of("code", invA.getBody().get("code")),
                multi.token(), null).getStatusCode()).isEqualTo(HttpStatus.OK);
        ResponseEntity<Map> joinB = postMap("/api/v1/onboarding/join", Map.of("code", invB.getBody().get("code")),
                multi.token(), null);
        assertThat(joinB.getStatusCode()).isEqualTo(HttpStatus.OK);
        String multiToken = (String) ((Map<?, ?>) joinB.getBody().get("auth")).get("token");

        assertThat(getList("/api/v1/tenants/my", multiToken, null).getBody()).hasSize(2);

        // In A (role_admin): can create client, cannot inject super_admin_role
        String clientA = createClient(multiToken, acadA.tenantId(), multi.userId(),
                "Cliente A", nextValidCpf(), "1991-01-01", "MASCULINO");
        assertProblemDetail(postMap("/api/v1/users", Map.of(
                "userName", "inj_" + uniqueSuffix(),
                "email", "inj_" + uniqueSuffix() + "@proinsight-e2e.test",
                "password", DEFAULT_PASSWORD,
                "cpf", nextValidCpf(),
                "academiaRoles", Map.of(acadA.tenantId(), List.of(SUPER_ADMIN_ROLE_ID))
        ), multiToken, acadA.tenantId()), HttpStatus.BAD_REQUEST);

        // Switch to X-Academia-Id: B (role_evaluator): cannot create client, cannot read clientA
        String clientB = createClient(acadB.freshToken(), acadB.tenantId(), ownerB.userId(),
                "Cliente B", nextValidCpf(), "1992-02-02", "FEMININO");
        assertProblemDetail(postMap("/api/v1/clientes", Map.of(
                "fullName", "Blocked in B",
                "email", "blkb_" + uniqueSuffix() + "@proinsight-e2e.test",
                "phone", "11999990000",
                "cpf", nextValidCpf(),
                "dataNascimento", "1992-02-02",
                "sexo", "FEMININO",
                "academiaId", acadB.tenantId(),
                "avaliadorId", multi.userId()
        ), multiToken, acadB.tenantId()), HttpStatus.FORBIDDEN);
        assertProblemDetailStatusIn(getMap("/api/v1/clientes/" + clientA, multiToken, acadB.tenantId()),
                HttpStatus.FORBIDDEN, HttpStatus.NOT_FOUND);

        // Spoofing X-Academia-Id: A to act on B fails with 403
        assertProblemDetail(getMap("/api/v1/clientes/por-academia/" + acadB.tenantId(),
                multiToken, acadA.tenantId()), HttpStatus.FORBIDDEN);

        // As evaluator in B, can evaluate clientB but cannot move clientB to A
        assertThat(postMap("/api/v1/avaliacoes/imc", Map.of(
                "cliente_id", clientB,
                "protocolo_id", "protocolo_imc_oms",
                "avaliador_id", multi.userId(),
                "peso_gramas", 60000,
                "altura_cm", 165
        ), multiToken, acadB.tenantId()).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertProblemDetail(putMap("/api/v1/clientes/" + clientB, Map.of(
                "fullName", "Move Attempt",
                "email", "move_" + uniqueSuffix() + "@proinsight-e2e.test",
                "phone", "11999990000",
                "cpf", nextValidCpf(),
                "dataNascimento", "1992-02-02",
                "sexo", "FEMININO",
                "academiaId", acadA.tenantId(),
                "avaliadorId", multi.userId()
        ), multiToken, acadB.tenantId()), HttpStatus.FORBIDDEN);
    }

    @Test
    @DisplayName("[T4-J4] Frontend SPA auth journey: unauthenticated & expired JWT -> 401 (with stale X-Academia-Id), /auth/refresh recovers -> 200, unauthorized -> 403")
    void journey4_frontendUnauthenticatedExpiredRefreshAndAuthorized403Handling() {
        AuthSession owner = registerUser("j4own");
        TenantOnboardingResult acad = onboardAcademia(owner.token(), "J4 SPA Gym", formatCnpj(nextValidCnpj()));
        String evalId = createUserWithRoleInTenant("j4eval", acad.tenantId(), RoleInitializer.ROLE_EVALUATOR_ID);
        AuthSession eval = loginAs(userRepository.findById(evalId).orElseThrow().getEmail(), DEFAULT_PASSWORD);

        String staleAcadHeader = "stale-localstorage-acad-id";

        // 1. Unauthenticated SPA calls with stale X-Academia-Id -> 401 ProblemDetail (never 403)
        assertProblemDetail(getMap("/api/v1/auth/me", null, staleAcadHeader), HttpStatus.UNAUTHORIZED);
        assertProblemDetail(getMap("/api/v1/clientes", null, staleAcadHeader), HttpStatus.UNAUTHORIZED);
        assertProblemDetail(getMap("/api/v1/sys-mgmt/v1/overview", null, staleAcadHeader), HttpStatus.UNAUTHORIZED);

        // 2. Expired access JWT with stale X-Academia-Id -> 401 ProblemDetail
        String expiredJwt = forgeExpiredJwt(eval.userId(), eval.email());
        assertProblemDetail(getMap("/api/v1/clientes", expiredJwt, staleAcadHeader), HttpStatus.UNAUTHORIZED);

        // 3. SPA recovers session via /auth/refresh even if stale X-Academia-Id is attached
        ResponseEntity<Map> refreshed = refreshRequest(eval.refreshToken(), staleAcadHeader);
        assertThat(refreshed.getStatusCode()).isEqualTo(HttpStatus.OK);
        String newToken = (String) refreshed.getBody().get("token");

        // 4. Authenticated evaluator can read clientes in their academia (200), gets 403 on admin actions, 404 on stealth console
        assertThat(getList("/api/v1/clientes", newToken, acad.tenantId()).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertProblemDetail(postMap("/api/v1/clientes", Map.of(
                "fullName", "Blocked",
                "email", "blk_" + uniqueSuffix() + "@proinsight-e2e.test",
                "phone", "11999990000",
                "cpf", nextValidCpf(),
                "dataNascimento", "1990-01-01",
                "sexo", "MASCULINO",
                "academiaId", acad.tenantId(),
                "avaliadorId", evalId
        ), newToken, acad.tenantId()), HttpStatus.FORBIDDEN);
        assertProblemDetail(getMap("/api/v1/admin/users", newToken, acad.tenantId()), HttpStatus.FORBIDDEN);
        assertProblemDetail(getMap("/api/v1/sys-mgmt/v1/overview", newToken, acad.tenantId()), HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("[T4-J5] Security incident lifecycle: deactivation, cache eviction, reactivation, lockout, password reset recovery & profile CPF guard")
    void journey5_securityIncidentDeactivationLockoutAndPasswordResetRecovery(CapturedOutput output) {
        AuthSession user = registerUser("j5sec");
        TenantOnboardingResult personal = onboardPersonal(user.token(), "J5 Security Personal");
        assertThat(getMap("/api/v1/auth/me", personal.freshToken(), null).getStatusCode()).isEqualTo(HttpStatus.OK);

        // 1. Deactivate user -> immediate cache eviction + session invalidation
        AuthSession superAdmin = createSuperAdminSession();
        assertThat(patchMap("/api/v1/admin/users/" + user.userId() + "/toggle-active",
                Map.of(), superAdmin.token(), null).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertProblemDetail(getMap("/api/v1/auth/me", personal.freshToken(), null), HttpStatus.UNAUTHORIZED);
        assertProblemDetail(refreshRequest(personal.refreshToken(), null), HttpStatus.UNAUTHORIZED);
        assertThat(loginRequest(user.email(), DEFAULT_PASSWORD, null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        // 2. Reactivate -> login succeeds -> trigger 10 failed logins -> captcha required (428), account not time-locked
        assertThat(patchMap("/api/v1/admin/users/" + user.userId() + "/toggle-active",
                Map.of(), superAdmin.token(), null).getStatusCode()).isEqualTo(HttpStatus.OK);
        AuthSession activeSession = loginAs(user.email(), DEFAULT_PASSWORD);

        int max = com.prosup.proinsight.service.RateLimitService.MAX_ATTEMPTS;
        for (int i = 0; i < max; i++) {
            resetRateLimiters();
            assertThat(loginRequest(user.email(), "WrongAttempt@" + i, null).getStatusCode())
                    .isEqualTo(HttpStatus.UNAUTHORIZED);
        }
        resetRateLimiters();
        ResponseEntity<Map> captchaLogin = loginRequest(user.email(), DEFAULT_PASSWORD, null);
        assertProblemDetail(captchaLogin, HttpStatus.PRECONDITION_REQUIRED);
        assertThat(captchaLogin.getHeaders().getFirst("X-Captcha-Required")).isEqualTo("true");
        // No time-based lock: an existing session can still refresh.
        resetRateLimiters();
        assertThat(refreshRequest(activeSession.refreshToken(), null).getStatusCode()).isEqualTo(HttpStatus.OK);

        // 3. Recover via forgot-password + reset-password
        resetRateLimiters();
        assertThat(postString("/api/v1/auth/forgot-password", Map.of("email", user.email()), null, null).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        String resetToken = extractLastResetToken(output, user.email());

        assertThat(postMap("/api/v1/auth/reset-password", Map.of(
                "token", resetToken,
                "newPassword", "J5Recovered@999"
        ), null, null).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        AuthSession recovered = loginAs(user.email(), "J5Recovered@999");

        // 4. Profile CPF guard still blocks blanking CPF after recovery
        assertProblemDetail(patchMap("/api/v1/auth/me", Map.of("cpf", "  "), recovered.token(), null),
                HttpStatus.BAD_REQUEST);
        assertThat(getMap("/api/v1/auth/me", recovered.token(), null).getBody().get("cpf")).isEqualTo(user.cpf());
    }
}
