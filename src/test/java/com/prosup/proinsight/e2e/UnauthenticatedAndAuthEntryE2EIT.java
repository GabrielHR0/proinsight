package com.prosup.proinsight.e2e;

import com.prosup.proinsight.bootstrap.RoleInitializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("e2e")
class UnauthenticatedAndAuthEntryE2EIT extends E2ETestBase {

    @Test
    @DisplayName("[T1-F1-01] Unauthenticated requests to protected endpoints without X-Academia-Id return 401 ProblemDetail with no-store headers")
    void unauthenticatedProtectedEndpoints_return401ProblemJsonWithoutXAcademiaId() {
        assertProblemWithNoStore(getMap("/api/v1/auth/me", null, null), HttpStatus.UNAUTHORIZED);
        assertProblemWithNoStore(getMap("/api/v1/clientes", null, null), HttpStatus.UNAUTHORIZED);
        assertProblemWithNoStore(getMap("/api/v1/admin/users", null, null), HttpStatus.UNAUTHORIZED);
        assertProblemWithNoStore(getMap("/api/v1/avaliacoes/protocolos", null, null), HttpStatus.UNAUTHORIZED);
        assertProblemWithNoStore(postMap("/api/v1/clientes", Map.of("fullName", "Anon"), null, null), HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("[T1-F1-02] Unauthenticated requests with X-Academia-Id return 401 ProblemDetail, never 403")
    void unauthenticatedProtectedEndpoints_withXAcademiaId_return401Not403() {
        assertProblemDetail(getMap("/api/v1/clientes", null, "stale-academia-1"), HttpStatus.UNAUTHORIZED);
        assertProblemDetail(getMap("/api/v1/tenants/my", null, "stale-academia-1"), HttpStatus.UNAUTHORIZED);
        assertProblemDetail(postMap("/api/v1/avaliacoes/imc", Map.of(
                "cliente_id", "c1",
                "protocolo_id", "protocolo_imc_oms",
                "avaliador_id", "u1",
                "peso_gramas", 70000,
                "altura_cm", 175
        ), null, "stale-academia-1"), HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("[T1-F1-03] Expired, wrong-key, alg=none, missing-jti, unknown-user, malformed, and revoked JWTs return 401 ProblemDetail")
    void invalidExpiredTamperedRevokedJwt_return401ProblemJson() {
        AuthSession session = registerUser("f1jwt");
        TenantOnboardingResult acad = onboardAcademia(session.token(), "F1 JWT Gym", formatCnpj(nextValidCnpj()));

        // Logout current token to blacklist its jti
        ResponseEntity<Void> logoutResp = restTemplate.exchange(
                "/api/v1/auth/logout", HttpMethod.POST, authEntity(acad.freshToken(), null), Void.class);
        assertThat(logoutResp.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        assertProblemDetail(getMap("/api/v1/clientes", forgeExpiredJwt(session.userId(), session.email()), acad.tenantId()), HttpStatus.UNAUTHORIZED);
        assertProblemDetail(getMap("/api/v1/clientes", forgeWrongKeyJwt(session.userId(), session.email()), acad.tenantId()), HttpStatus.UNAUTHORIZED);
        assertProblemDetail(getMap("/api/v1/clientes", forgeAlgNoneJwt(session.userId(), session.email()), acad.tenantId()), HttpStatus.UNAUTHORIZED);
        assertProblemDetail(getMap("/api/v1/clientes", forgeMissingJtiJwt(session.userId(), session.email()), acad.tenantId()), HttpStatus.UNAUTHORIZED);
        assertProblemDetail(getMap("/api/v1/clientes", forgeUnknownUserJwt("nonexistent-user-id", acad.tenantId()), acad.tenantId()), HttpStatus.UNAUTHORIZED);
        assertProblemDetail(getMap("/api/v1/clientes", "not.a.jwt", acad.tenantId()), HttpStatus.UNAUTHORIZED);
        assertProblemDetail(getMap("/api/v1/clientes", acad.freshToken(), acad.tenantId()), HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("[T1-F1-04] Nonexistent, expired, and inactive pk_* API keys return 401 ProblemDetail")
    void invalidExpiredInactiveApiKeys_return401ProblemJson() {
        String academiaId = "f1-apikey-acad-" + UUID.randomUUID();
        String nonexistentKey = "pk_" + UUID.randomUUID().toString().replace("-", "");
        String expiredKey = createApiKey(academiaId, Set.of("CLIENTES_LER"), Instant.now().minus(Duration.ofHours(1)), true);
        String inactiveKey = createApiKey(academiaId, Set.of("CLIENTES_LER"), Instant.now().plus(Duration.ofDays(10)), false);

        assertProblemDetail(getMap("/api/v1/clientes", nonexistentKey, academiaId), HttpStatus.UNAUTHORIZED);
        assertProblemDetail(getMap("/api/v1/clientes", expiredKey, academiaId), HttpStatus.UNAUTHORIZED);
        assertProblemDetail(getMap("/api/v1/clientes", inactiveKey, academiaId), HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("[T1-F1-05] Authenticated user lacking required permission receives 403 ProblemDetail")
    void authenticatedLackingPermission_returns403ProblemJson() {
        AuthSession owner = registerUser("f1owner");
        TenantOnboardingResult acad = onboardAcademia(owner.token(), "F1 AuthZ Gym", formatCnpj(nextValidCnpj()));

        String evaluatorId = createUserWithRoleInTenant("f1eval", acad.tenantId(), RoleInitializer.ROLE_EVALUATOR_ID);
        String evaluatorEmail = userRepository.findById(evaluatorId).orElseThrow().getEmail();
        AuthSession evalSession = loginAs(evaluatorEmail, DEFAULT_PASSWORD);

        Map<String, Object> clientBody = Map.of(
                "fullName", "Blocked Client",
                "email", "blocked_" + uniqueSuffix() + "@proinsight-e2e.test",
                "phone", "11999998888",
                "cpf", nextValidCpf(),
                "dataNascimento", "1992-03-10",
                "sexo", "MASCULINO",
                "academiaId", acad.tenantId(),
                "avaliadorId", evaluatorId
        );
        assertProblemDetail(postMap("/api/v1/clientes", clientBody, evalSession.token(), acad.tenantId()), HttpStatus.FORBIDDEN);
        assertProblemDetail(postMap("/api/v1/tenants/" + acad.tenantId() + "/invites", Map.of("maxUses", 1), evalSession.token(), acad.tenantId()), HttpStatus.FORBIDDEN);
        assertProblemDetail(getMap("/api/v1/admin/users", evalSession.token(), acad.tenantId()), HttpStatus.FORBIDDEN);
    }

    @Test
    @DisplayName("[T1-F1-06] Authenticated user with foreign or missing X-Academia-Id receives 403 ProblemDetail with no-store headers")
    void authenticatedLackingTenantAccess_returns403ProblemJson() {
        AuthSession ownerA = registerUser("f1ownA");
        TenantOnboardingResult acadA = onboardAcademia(ownerA.token(), "F1 Gym A", formatCnpj(nextValidCnpj()));

        AuthSession ownerB = registerUser("f1ownB");
        TenantOnboardingResult acadB = onboardAcademia(ownerB.token(), "F1 Gym B", formatCnpj(nextValidCnpj()));

        assertProblemWithNoStore(getMap("/api/v1/clientes", acadA.freshToken(), acadB.tenantId()), HttpStatus.FORBIDDEN);
        assertProblemWithNoStore(getMap("/api/v1/clientes", acadA.freshToken(), null), HttpStatus.FORBIDDEN);
    }

    @Test
    @DisplayName("[T2-F1-01] Public permitAll endpoints with stale X-Academia-Id are never blocked with 403")
    void publicEndpointsWithStaleXAcademiaId_areNotBlockedWith403() {
        String staleHeader = "stale-tenant-" + UUID.randomUUID();

        ResponseEntity<Map> regResp = postMap("/api/v1/auth/register", Map.of(
                "userName", "stale_" + uniqueSuffix(),
                "email", "stale_" + uniqueSuffix() + "@proinsight-e2e.test",
                "password", DEFAULT_PASSWORD,
                "cpf", nextValidCpf()
        ), null, staleHeader);
        assertThat(regResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String email = (String) regResp.getBody().get("email");
        String refreshToken = (String) regResp.getBody().get("refreshToken");

        ResponseEntity<Map> loginOk = loginRequest(email, DEFAULT_PASSWORD, staleHeader);
        assertThat(loginOk.getStatusCode()).isEqualTo(HttpStatus.OK);

        ResponseEntity<Map> loginBad = loginRequest(email, "WrongPass@999", staleHeader);
        assertThat(loginBad.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        ResponseEntity<Map> refreshResp = refreshRequest(refreshToken, staleHeader);
        assertThat(refreshResp.getStatusCode()).isEqualTo(HttpStatus.OK);

        ResponseEntity<String> forgotResp = postString("/api/v1/auth/forgot-password", Map.of("email", email), null, staleHeader);
        assertThat(forgotResp.getStatusCode()).isEqualTo(HttpStatus.OK);

        ResponseEntity<String> plansResp = getString("/api/v1/plans", null, staleHeader);
        assertThat(plansResp.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    @DisplayName("[T2-F1-02] /sys-mgmt/v1 stealth contract: 401 unauthenticated, 404 authenticated non-super-admin, 200 SUPER_ADMIN")
    void sysManagementStealthContract_unauthenticated401VsNonSuperAdmin404VsSuperAdmin200() {
        assertProblemDetail(getMap("/api/v1/sys-mgmt/v1/overview", null, null), HttpStatus.UNAUTHORIZED);
        assertProblemDetail(getMap("/api/v1/sys-mgmt/v1/users", null, "stale-tenant"), HttpStatus.UNAUTHORIZED);

        AuthSession regularOwner = registerUser("f1reg");
        TenantOnboardingResult acad = onboardAcademia(regularOwner.token(), "F1 Regular Gym", formatCnpj(nextValidCnpj()));
        assertProblemDetail(getMap("/api/v1/sys-mgmt/v1/overview", acad.freshToken(), acad.tenantId()), HttpStatus.NOT_FOUND);
        assertProblemDetail(getMap("/api/v1/sys-mgmt/v1/users", acad.freshToken(), acad.tenantId()), HttpStatus.NOT_FOUND);

        AuthSession superAdmin = createSuperAdminSession();
        ResponseEntity<Map> superResp = getMap("/api/v1/sys-mgmt/v1/overview", superAdmin.token(), null);
        assertThat(superResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(superResp.getBody()).containsKeys("totalUsers", "totalTenants", "totalClientes");
    }

    @Test
    @DisplayName("[T2-F1-03] Tampered JWT payload with original signature returns 401 ProblemDetail")
    void tamperedJwtPayloadWithValidSignatureHeader_returns401ProblemJson() {
        AuthSession session = registerUser("f1tamper");
        String[] parts = session.token().split("\\.");
        assertThat(parts).hasSize(3);

        String originalPayload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
        String tamperedPayload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(originalPayload.replace(session.userId(), "000000000000000000000000")
                        .getBytes(StandardCharsets.UTF_8));
        String tamperedToken = parts[0] + "." + tamperedPayload + "." + parts[2];

        assertProblemDetail(getMap("/api/v1/auth/me", tamperedToken, null), HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("[T2-F1-04] Non-Bearer Authorization header or empty Bearer token returns 401 ProblemDetail")
    void nonBearerAuthorizationSchemes_return401ProblemJson() {
        HttpHeaders basicHeaders = new HttpHeaders();
        basicHeaders.set("Authorization", "Basic " + Base64.getEncoder().encodeToString("u:p".getBytes(StandardCharsets.UTF_8)));
        basicHeaders.set("X-Academia-Id", "some-acad");
        ResponseEntity<Map> basicResp = restTemplate.exchange("/api/v1/clientes", HttpMethod.GET, new HttpEntity<>(basicHeaders), Map.class);
        assertProblemDetail(basicResp, HttpStatus.UNAUTHORIZED);

        HttpHeaders emptyBearerHeaders = new HttpHeaders();
        emptyBearerHeaders.set("Authorization", "Bearer ");
        ResponseEntity<Map> emptyBearerResp = restTemplate.exchange("/api/v1/auth/me", HttpMethod.GET, new HttpEntity<>(emptyBearerHeaders), Map.class);
        assertProblemDetail(emptyBearerResp, HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("[T2-F1-05] Actuator /prometheus and /metrics require SUPER_ADMIN (401 anon, 403 regular) while /health stays open with stale X-Academia-Id")
    void actuatorPrometheusAndMetrics_unauthenticated401VsRegularAdmin403VsSuperAdmin200() {
        assertProblemWithNoStore(getMap("/actuator/prometheus", null, null), HttpStatus.UNAUTHORIZED);
        assertProblemWithNoStore(getMap("/actuator/metrics", null, null), HttpStatus.UNAUTHORIZED);

        AuthSession regular = registerUser("f1act");
        TenantOnboardingResult acad = onboardAcademia(regular.token(), "F1 Actuator Gym", formatCnpj(nextValidCnpj()));
        assertProblemWithNoStore(getMap("/actuator/prometheus", acad.freshToken(), acad.tenantId()), HttpStatus.FORBIDDEN);
        assertProblemWithNoStore(getMap("/actuator/metrics", acad.freshToken(), acad.tenantId()), HttpStatus.FORBIDDEN);

        AuthSession superAdmin = createSuperAdminSession();
        ResponseEntity<String> superPrometheus = getString("/actuator/prometheus", superAdmin.token(), null);
        assertThat(superPrometheus.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(superPrometheus.getBody()).isNotBlank();

        ResponseEntity<Map> superMetrics = getMap("/actuator/metrics", superAdmin.token(), null);
        assertThat(superMetrics.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(superMetrics.getBody()).containsKey("names");

        ResponseEntity<Map> health = getMap("/actuator/health", null, "stale-tenant");
        assertThat(health.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(health.getBody()).containsEntry("status", "UP");
    }

    @Test
    @DisplayName("[T2-F1-06] Wrong login returns 401 ProblemDetail with WWW-Authenticate & no-store; API key on academia onboarding/creation returns 401; missing param returns 400; unsupported method returns 405")
    void login401_apiKeyUserEndpoints401_missingParam400_unsupportedMethod405() {
        AuthSession session = registerUser("f1ext");

        assertProblemWithNoStore(getMap("/api/v1/auth/me", null, null), HttpStatus.UNAUTHORIZED);
        assertProblemWithNoStore(loginRequest(session.email(), "WrongPass@123", null), HttpStatus.UNAUTHORIZED);

        String apiKey = createApiKey(
                "acad-f1-apikey",
                Set.of("ACADEMIAS_CRIAR", "CLIENTES_LER"),
                Instant.now().plus(Duration.ofDays(1)),
                true);

        assertProblemWithNoStore(postMap("/api/v1/onboarding/academia", Map.of(
                "name", "Gym API Key",
                "documentNumber", formatCnpj(nextValidCnpj()),
                "telefone", "11999998888"
        ), apiKey, null), HttpStatus.UNAUTHORIZED);

        assertProblemWithNoStore(getMap("/api/v1/tenants/my", apiKey, null), HttpStatus.UNAUTHORIZED);

        assertProblemWithNoStore(postMap("/api/v1/academias", Map.of(
                "ownerId", session.userId(),
                "nomeFantasia", "Gym API Key 2",
                "cnpj", formatCnpj(nextValidCnpj()),
                "telefone", "11999998888",
                "endereco", Map.of(
                        "rua", "Av. Paulista",
                        "numero", "100",
                        "cidade", "Sao Paulo",
                        "estado", "SP",
                        "cep", "01310100"
                )
        ), apiKey, null), HttpStatus.UNAUTHORIZED);

        ResponseEntity<Map> missingParam = getMap("/api/v1/avaliacoes/hub", session.token(), null);
        assertProblemDetail(missingParam, HttpStatus.BAD_REQUEST);

        ResponseEntity<Map> methodNotAllowed = deleteMap("/api/v1/auth/me", session.token(), null);
        assertProblemDetail(methodNotAllowed, HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(methodNotAllowed.getHeaders().getAllow()).contains(HttpMethod.GET, HttpMethod.PATCH);
    }

    @Test
    @DisplayName("[T2-F1-07] Valid pk_* API key is rejected with 401 ProblemDetail and no-store on user-only endpoints (/onboarding/personal, /tenants/my, /auth/me, /tenants)")
    void validApiKey_onUserOnlyEndpoints_returns401ProblemJsonWithNoStore() {
        String apiKey = createApiKey(
                "acad-f1-useronly-" + UUID.randomUUID(),
                Set.of("ACADEMIAS_CRIAR", "ACADEMIAS_ATUALIZAR", "CLIENTES_LER"),
                Instant.now().plus(Duration.ofDays(1)),
                true);

        assertProblemWithNoStore(postMap("/api/v1/onboarding/personal",
                Map.of("name", "API Key Personal"), apiKey, null), HttpStatus.UNAUTHORIZED);
        assertProblemWithNoStore(getMap("/api/v1/tenants/my", apiKey, null), HttpStatus.UNAUTHORIZED);
        assertProblemWithNoStore(getMap("/api/v1/auth/me", apiKey, null), HttpStatus.UNAUTHORIZED);
        assertProblemWithNoStore(getMap("/api/v1/auth/me/tenant", apiKey, null), HttpStatus.UNAUTHORIZED);
        assertProblemWithNoStore(postMap("/api/v1/tenants", Map.of(
                "name", "API Key Tenant",
                "type", "ACADEMIA",
                "documentNumber", formatCnpj(nextValidCnpj())
        ), apiKey, null), HttpStatus.UNAUTHORIZED);
    }

    private void assertProblemWithNoStore(ResponseEntity<Map> response, HttpStatus expectedStatus) {
        assertProblemDetail(response, expectedStatus);
        assertSecurityNoStoreHeaders(response);
    }
}
