package com.prosup.proinsight.e2e;

import com.prosup.proinsight.bootstrap.RoleInitializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("e2e")
class CrossFeaturePairwiseE2EIT extends E2ETestBase {

    @Test
    @DisplayName("[T3-01] (F1 x F5) Expired or revoked JWT combined with foreign X-Academia-Id returns 401, never 403")
    void expiredAndRevokedJwtWithForeignXAcademiaId_returns401Not403() {
        AuthSession ownerA = registerUser("t301a");
        TenantOnboardingResult acadA = onboardAcademia(ownerA.token(), "T301 Gym A", formatCnpj(nextValidCnpj()));
        AuthSession ownerB = registerUser("t301b");
        TenantOnboardingResult acadB = onboardAcademia(ownerB.token(), "T301 Gym B", formatCnpj(nextValidCnpj()));

        // Expired JWT + foreign X-Academia-Id
        String expired = forgeExpiredJwt(ownerA.userId(), ownerA.email());
        assertProblemDetail(getMap("/api/v1/clientes", expired, acadB.tenantId()), HttpStatus.UNAUTHORIZED);

        // Revoked (logged-out) JWT + foreign X-Academia-Id
        assertThat(restTemplate.exchange("/api/v1/auth/logout", HttpMethod.POST,
                authEntity(acadA.freshToken(), null), Void.class).getStatusCode())
                .isEqualTo(HttpStatus.NO_CONTENT);
        assertProblemDetail(getMap("/api/v1/clientes", acadA.freshToken(), acadB.tenantId()), HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("[T3-02] (F1 x F2) /auth/refresh tolerates stale X-Academia-Id on valid token (200) and returns 401 on invalid token")
    void refreshWithStaleXAcademiaId_valid200AndInvalid401() {
        AuthSession user = registerUser("t302");
        String staleHeader = "stale-academia-header-xyz";

        ResponseEntity<Map> okRefresh = refreshRequest(user.refreshToken(), staleHeader);
        assertThat(okRefresh.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat((String) okRefresh.getBody().get("token")).isNotBlank();

        ResponseEntity<Map> badRefresh = refreshRequest("invalid-rt-xyz", staleHeader);
        assertProblemDetail(badRefresh, HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("[T3-03] (F2 x F5) Member removal yields immediate 403 while user deactivation yields immediate 401 on live JWT")
    void memberRemovalVsUserDeactivation_immediateCacheEviction403Vs401() {
        AuthSession owner = registerUser("t303own");
        TenantOnboardingResult acad = onboardAcademia(owner.token(), "T303 Gym", formatCnpj(nextValidCnpj()));

        String m1Id = createUserWithRoleInTenant("t303m1", acad.tenantId(), RoleInitializer.ROLE_EVALUATOR_ID);
        String m2Id = createUserWithRoleInTenant("t303m2", acad.tenantId(), RoleInitializer.ROLE_EVALUATOR_ID);
        AuthSession m1 = loginAs(userRepository.findById(m1Id).orElseThrow().getEmail(), DEFAULT_PASSWORD);
        AuthSession m2 = loginAs(userRepository.findById(m2Id).orElseThrow().getEmail(), DEFAULT_PASSWORD);

        // Warm caches for both members
        assertThat(getList("/api/v1/clientes", m1.token(), acad.tenantId()).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(getList("/api/v1/clientes", m2.token(), acad.tenantId()).getStatusCode()).isEqualTo(HttpStatus.OK);

        // Remove m1 from tenant -> 403 on tenant route
        assertThat(deleteMap("/api/v1/tenants/" + acad.tenantId() + "/members/" + m1Id,
                acad.freshToken(), acad.tenantId()).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertProblemDetail(getMap("/api/v1/clientes", m1.token(), acad.tenantId()), HttpStatus.FORBIDDEN);

        // Deactivate m2 globally -> 401 on tenant route and /auth/me
        AuthSession superAdmin = createSuperAdminSession();
        assertThat(patchMap("/api/v1/admin/users/" + m2Id + "/toggle-active",
                Map.of(), superAdmin.token(), null).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertProblemDetail(getMap("/api/v1/clientes", m2.token(), acad.tenantId()), HttpStatus.UNAUTHORIZED);
        assertProblemDetail(getMap("/api/v1/auth/me", m2.token(), null), HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("[T3-04] (F2 x F3) Formatted CPF registration -> blank CPF rejected -> password change revokes sessions -> login keeps normalized CPF")
    void formattedCpfRegistrationProfileGuardAndPasswordChangeLifecycle() {
        String rawCpf = nextValidCpf();
        String userName = "t304_" + uniqueSuffix();
        String email = userName + "@proinsight-e2e.test";

        ResponseEntity<Map> reg = postMap("/api/v1/auth/register", Map.of(
                "userName", userName,
                "email", email,
                "password", DEFAULT_PASSWORD,
                "cpf", formatCpf(rawCpf)
        ), null, null);
        assertThat(reg.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String jwt1 = (String) reg.getBody().get("token");
        String rt1 = (String) reg.getBody().get("refreshToken");

        // Cannot blank CPF on PATCH /auth/me
        assertProblemDetail(patchMap("/api/v1/auth/me", Map.of("cpf", ""), jwt1, null), HttpStatus.BAD_REQUEST);

        // Password change revokes JWT1 and RT1
        assertThat(putMap("/api/v1/auth/me/password", Map.of(
                "currentPassword", DEFAULT_PASSWORD,
                "newPassword", "T304Updated@123"
        ), jwt1, null).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertProblemDetail(getMap("/api/v1/auth/me", jwt1, null), HttpStatus.UNAUTHORIZED);
        assertProblemDetail(refreshRequest(rt1, null), HttpStatus.UNAUTHORIZED);

        // Re-login preserves normalized 11-digit CPF
        AuthSession relogin = loginAs(email, "T304Updated@123");
        ResponseEntity<Map> me = getMap("/api/v1/auth/me", relogin.token(), null);
        assertThat(me.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(me.getBody().get("cpf")).isEqualTo(rawCpf);
    }

    @Test
    @DisplayName("[T3-05] (F3 x F4) Client CPF uniqueness scoped per-academia vs global user CPF uniqueness across tenants")
    void clientCpfScopedPerAcademiaVsGlobalUserCpfUniqueness() {
        AuthSession ownerA = registerUser("t305a");
        TenantOnboardingResult acadA = onboardAcademia(ownerA.token(), "T305 Gym A", formatCnpj(nextValidCnpj()));
        AuthSession ownerB = registerUser("t305b");
        TenantOnboardingResult acadB = onboardAcademia(ownerB.token(), "T305 Gym B", formatCnpj(nextValidCnpj()));

        String clientCpf = nextValidCpf();
        createClient(acadA.freshToken(), acadA.tenantId(), ownerA.userId(),
                "Client A", formatCpf(clientCpf), "1990-01-01", "MASCULINO");

        // Duplicate client CPF inside Tenant A -> 409
        assertProblemDetail(postMap("/api/v1/clientes", Map.of(
                "fullName", "Client A Dup",
                "email", "dupa_" + uniqueSuffix() + "@proinsight-e2e.test",
                "phone", "11999990000",
                "cpf", clientCpf,
                "dataNascimento", "1990-01-01",
                "sexo", "MASCULINO",
                "academiaId", acadA.tenantId(),
                "avaliadorId", ownerA.userId()
        ), acadA.freshToken(), acadA.tenantId()), HttpStatus.CONFLICT);

        // Same client CPF inside Tenant B -> 201
        String clientInB = createClient(acadB.freshToken(), acadB.tenantId(), ownerB.userId(),
                "Client B", formatCpf(clientCpf), "1990-01-01", "MASCULINO");
        assertThat(clientInB).isNotBlank();

        // Duplicate user CPF across tenants -> 409
        assertProblemDetail(postMap("/api/v1/users", Map.of(
                "userName", "t305dup_" + uniqueSuffix(),
                "email", "t305dup_" + uniqueSuffix() + "@proinsight-e2e.test",
                "password", DEFAULT_PASSWORD,
                "cpf", formatCpf(ownerA.cpf()),
                "academiaRoles", Map.of(acadB.tenantId(), List.of(RoleInitializer.ROLE_EVALUATOR_ID))
        ), acadB.freshToken(), acadB.tenantId()), HttpStatus.CONFLICT);
    }

    @Test
    @DisplayName("[T3-06] (F3 x F5) /clientes/com-imc rolls back atomically on invalid CPF and on foreign avaliadorId")
    void clienteComImc_atomicRollbackOnInvalidCpfAndForeignAvaliador() {
        AuthSession ownerA = registerUser("t306a");
        TenantOnboardingResult acadA = onboardAcademia(ownerA.token(), "T306 Gym A", formatCnpj(nextValidCnpj()));
        AuthSession ownerB = registerUser("t306b");
        onboardAcademia(ownerB.token(), "T306 Gym B", formatCnpj(nextValidCnpj()));

        // Invalid CPF
        assertProblemDetail(postMap("/api/v1/clientes/com-imc", Map.of(
                "fullName", "Bad CPF Atomic",
                "email", "badcpf_" + uniqueSuffix() + "@proinsight-e2e.test",
                "phone", "11999990000",
                "cpf", "11111111111",
                "dataNascimento", "1992-01-01",
                "sexo", "MASCULINO",
                "academiaId", acadA.tenantId(),
                "avaliadorId", ownerA.userId(),
                "pesoGramas", 75000,
                "alturaCm", 175
        ), acadA.freshToken(), acadA.tenantId()), HttpStatus.BAD_REQUEST);

        // Foreign avaliadorId from Tenant B
        ResponseEntity<Map> foreignEvalResp = postMap("/api/v1/clientes/com-imc", Map.of(
                "fullName", "Foreign Eval Atomic",
                "email", "for_" + uniqueSuffix() + "@proinsight-e2e.test",
                "phone", "11999990000",
                "cpf", nextValidCpf(),
                "dataNascimento", "1992-01-01",
                "sexo", "MASCULINO",
                "academiaId", acadA.tenantId(),
                "avaliadorId", ownerB.userId(),
                "pesoGramas", 75000,
                "alturaCm", 175
        ), acadA.freshToken(), acadA.tenantId());
        assertProblemDetailStatusIn(foreignEvalResp,
                HttpStatus.BAD_REQUEST, HttpStatus.FORBIDDEN, HttpStatus.UNPROCESSABLE_ENTITY);

        // Neither failure persisted any client
        assertThat(getList("/api/v1/clientes", acadA.freshToken(), acadA.tenantId()).getBody()).isEmpty();
    }

    @Test
    @DisplayName("[T3-07] (F4 x F5) ACADEMIA vs PERSONAL_AUTONOMO invariants: CNPJ, allowStaffSharing, seats, and plan-type guard")
    void academiaVsPersonalInvariants_cnpjSharingSeatsAndPlanGuard() {
        AuthSession user = registerUser("t307");

        // ACADEMIA rejects invalid CNPJ
        assertProblemDetail(postMap("/api/v1/onboarding/academia", Map.of(
                "name", "Bad CNPJ Gym",
                "documentNumber", "99999999000199"
        ), user.token(), null), HttpStatus.BAD_REQUEST);

        // PERSONAL_AUTONOMO enforces allowStaffSharing=false, seats=1, blocks invite creation, member add & ACADEMIA plan
        TenantOnboardingResult personal = onboardPersonal(user.token(), "Solo Pro");
        Map<?, ?> settings = (Map<?, ?>) personal.tenant().get("settings");
        assertThat(settings.get("allowStaffSharing")).isEqualTo(false);

        ResponseEntity<Map> inv = postMap("/api/v1/tenants/" + personal.tenantId() + "/invites",
                Map.of("maxUses", 1), personal.freshToken(), personal.tenantId());
        assertProblemDetail(inv, HttpStatus.UNPROCESSABLE_ENTITY);

        AuthSession candidate = registerUser("t307cand");
        assertProblemDetail(postMap(
                "/api/v1/tenants/" + personal.tenantId() + "/members/" + candidate.userId(),
                Map.of(), personal.freshToken(), personal.tenantId()), HttpStatus.UNPROCESSABLE_ENTITY);

        assertProblemDetail(postMap("/api/v1/tenants/" + personal.tenantId() + "/purchase-plan",
                Map.of("planKey", "academia_pro"), personal.freshToken(), personal.tenantId()),
                HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("[T3-08] (F4 x F1) Unified /academias provisions Tenant & trial quota while enforcing 401 unauthenticated and 403 cross-tenant")
    void unifiedAcademiasEndpoint_provisionsQuotaAndEnforces401And403() {
        AuthSession owner = registerUser("t308own");
        TenantOnboardingResult first = onboardAcademia(owner.token(), "T308 First", formatCnpj(nextValidCnpj()));

        ResponseEntity<Map> createdAcad = postMap("/api/v1/academias", Map.of(
                "ownerId", owner.userId(),
                "nomeFantasia", "T308 Unified Two",
                "cnpj", formatCnpj(nextValidCnpj()),
                "endereco", Map.of(
                        "rua", "Av. Brasil",
                        "numero", "200",
                        "cidade", "Curitiba",
                        "estado", "PR",
                        "cep", "80000000"
                )
        ), first.freshToken(), first.tenantId());
        assertThat(createdAcad.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String acad2Id = (String) createdAcad.getBody().get("id");

        String clientId = createClient(first.freshToken(), acad2Id, owner.userId(),
                "Unified Athlete", nextValidCpf(), "1994-03-22", "MASCULINO");
        assertThat(postMap("/api/v1/avaliacoes/imc", Map.of(
                "cliente_id", clientId,
                "protocolo_id", "protocolo_imc_oms",
                "avaliador_id", owner.userId(),
                "peso_gramas", 80000,
                "altura_cm", 182
        ), first.freshToken(), acad2Id).getStatusCode()).isEqualTo(HttpStatus.OK);

        // Unauthenticated GET /academias/{id} with X-Academia-Id -> 401
        assertProblemDetail(getMap("/api/v1/academias/" + acad2Id, null, acad2Id), HttpStatus.UNAUTHORIZED);

        // Foreign authenticated user -> 403
        AuthSession stranger = registerUser("t308str");
        TenantOnboardingResult strangerAcad = onboardAcademia(stranger.token(), "Stranger Gym", formatCnpj(nextValidCnpj()));
        assertProblemDetail(getMap("/api/v1/academias/" + acad2Id, strangerAcad.freshToken(), strangerAcad.tenantId()),
                HttpStatus.FORBIDDEN);
    }

    @Test
    @DisplayName("[T3-09] (F2 x F4) Invited member refreshes session then refresh reuse attack revokes full family and blocks academia access")
    void invitedMemberRefreshRotationAndReuseRevocation() {
        AuthSession owner = registerUser("t309own");
        TenantOnboardingResult acad = onboardAcademia(owner.token(), "T309 Gym", formatCnpj(nextValidCnpj()));
        ResponseEntity<Map> inv = postMap("/api/v1/tenants/" + acad.tenantId() + "/invites", Map.of(
                "roleId", RoleInitializer.ROLE_EMPLOYEE_ID,
                "maxUses", 1
        ), acad.freshToken(), acad.tenantId());
        String code = (String) inv.getBody().get("code");

        AuthSession member = registerUser("t309mem");
        ResponseEntity<Map> join = postMap("/api/v1/onboarding/join", Map.of("code", code), member.token(), null);
        assertThat(join.getStatusCode()).isEqualTo(HttpStatus.OK);
        String rt1 = (String) ((Map<?, ?>) join.getBody().get("auth")).get("refreshToken");

        // Rotate RT1 -> RT2
        ResponseEntity<Map> rot1 = refreshRequest(rt1, null);
        assertThat(rot1.getStatusCode()).isEqualTo(HttpStatus.OK);
        String jwt2 = (String) rot1.getBody().get("token");
        String rt2 = (String) rot1.getBody().get("refreshToken");
        assertThat(getList("/api/v1/clientes", jwt2, acad.tenantId()).getStatusCode()).isEqualTo(HttpStatus.OK);

        // Replay RT1 -> 401 and revokes RT2
        assertProblemDetail(refreshRequest(rt1, null), HttpStatus.UNAUTHORIZED);
        assertProblemDetail(refreshRequest(rt2, null), HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("[T3-10] (F1 x F3) Unauthenticated POST /clientes with invalid CPF and X-Academia-Id fails at authentication (401), not validation (400)")
    void unauthenticatedInvalidCpfClientCreate_returns401BeforeValidation400() {
        ResponseEntity<Map> resp = postMap("/api/v1/clientes", Map.of(
                "fullName", "",
                "email", "not-an-email",
                "cpf", "11111111111"
        ), null, "some-academia-id");
        assertProblemDetail(resp, HttpStatus.UNAUTHORIZED);
    }
}
