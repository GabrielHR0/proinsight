package com.prosup.proinsight.security;

import com.prosup.proinsight.domain.enums.Permissao;
import com.prosup.proinsight.testutil.TestDocumentGenerator;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

import javax.crypto.SecretKey;
import java.util.Date;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * OWASP API Security Top 10 — API5: Broken Function Level Authorization.
 *
 * Usuário autenticado mas sem permissão tenta executar operações de
 * administrador (escalada de privilégio) e acessar endpoints restritos.
 */
class AuthorizationSecurityIT extends SecurityITBase {

    @Value("${jwt.secret}")
    private String jwtSecret;

    @Value("${jwt.issuer}")
    private String jwtIssuer;

    @Value("${jwt.audience}")
    private String jwtAudience;

    @Test
    @DisplayName("Endpoint protegido sem token → 401 RFC 7807")
    void semTokenEndpointProtegido_unauthorized() {
        var response = getJson("/api/v1/clientes", bearer(null, null));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getHeaders().getContentType()).isNotNull();
        assertThat(response.getHeaders().getContentType().toString())
                .startsWith("application/problem+json");
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().get("status")).isEqualTo(401);
    }

    @Test
    @DisplayName("Usuário com CLIENTES_* (sem ACADEMIAS_CRIAR) cria academia → 403")
    void tokenSemPermissaoCriarAcademia_forbidden() {
        String roleId = roleWith(ACADEMIA_A, Set.of(Permissao.CLIENTES_LER));
        createUser("reader", "reader@sec.com", Map.of(ACADEMIA_A, Set.of(roleId)));
        String token = login("reader@sec.com");

        var body = Map.of("nomeFantasia", "Academia Nova",
                "cnpj", "12.345.678/0001-95",
                "ownerId", "owner-fake");
        var response = postJson("/api/v1/academias", body, token, ACADEMIA_A);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    @DisplayName("Usuário sem USUARIOS_CRIAR tenta criar usuário → 403")
    void usuarioComumNaoCriaUsuario_forbidden() {
        String roleId = roleWith(ACADEMIA_A, Set.of(Permissao.CLIENTES_LER));
        createUser("common", "common@sec.com", Map.of(ACADEMIA_A, Set.of(roleId)));
        String token = login("common@sec.com");

        var body = Map.<String, Object>of(
                "userName", "novo",
                "email", "novo@sec.com",
                "password", "Senha@123",
                "cref", "CREF-12345",
                "cpf", TestDocumentGenerator.nextValidCpf(),
                "academiaRoles", Map.of(ACADEMIA_A, Set.of(roleId))
        );
        var response = postJson("/api/v1/users", body, token, ACADEMIA_A);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    @DisplayName("Escalada: usuário da academia A tenta criar usuário na academia B → 403")
    void escalada_academiaAlheia_forbidden() {
        String roleIdA = roleWith(ACADEMIA_A, Set.of(Permissao.USUARIOS_CRIAR));
        String roleIdB = roleWith(ACADEMIA_B, Set.of(Permissao.USUARIOS_CRIAR));
        createUser("admin-a", "admina@sec.com", Map.of(ACADEMIA_A, Set.of(roleIdA)));
        String token = login("admina@sec.com");

        var body = Map.<String, Object>of(
                "userName", "invasor",
                "email", "invasor@sec.com",
                "password", "Senha@123",
                "cref", "CREF-99999",
                "cpf", TestDocumentGenerator.nextValidCpf(),
                "academiaRoles", Map.of(ACADEMIA_B, Set.of(roleIdB))
        );
        var response = postJson("/api/v1/users", body, token, ACADEMIA_A);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    @DisplayName("DELETE /academias/{id} sem SUPER_ADMIN → 403")
    void deleteAcademiaSemSuperAdmin_forbidden() {
        String roleId = roleUser(ACADEMIA_A);
        createUser("admina", "admina@sec.com", Map.of(ACADEMIA_A, Set.of(roleId)));
        String token = login("admina@sec.com");

        var response = deleteJson("/api/v1/academias/academia-xyz", token, ACADEMIA_A);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    @DisplayName("actuator/prometheus com token comum (sem SUPER_ADMIN) → 403")
    void actuatorPrometheus_semSuperAdmin_forbidden() {
        String roleId = roleUser(ACADEMIA_A);
        createUser("admina", "admina@sec.com", Map.of(ACADEMIA_A, Set.of(roleId)));
        String token = login("admina@sec.com");

        var response = getString("/actuator/prometheus", token, ACADEMIA_A);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    @DisplayName("actuator/prometheus sem token → 401")
    void actuatorPrometheus_semToken_unauthorized() {
        var response = getString("/actuator/prometheus", null, null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("Endpoint protegido sem token COM header X-Academia-Id → 401 RFC 7807")
    void semTokenComHeaderAcademiaId_retorna401ProblemJson() {
        var response = getJson("/api/v1/clientes", bearer(null, ACADEMIA_A));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getHeaders().getContentType()).isNotNull();
        assertThat(response.getHeaders().getContentType().toString())
                .startsWith("application/problem+json");
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().get("status")).isEqualTo(401);
        assertThat(response.getBody().toString()).doesNotContain("Exception", "at com.");
    }

    @Test
    @DisplayName("Endpoints permitAll (/auth/login e /auth/refresh) com Bearer expirado e X-Academia-Id obsoleto → 200")
    void permitAllAuthEndpointsComHeadersObsoletos_naoRetornam401Ou403() {
        createUserInAcademia("stale", "stale@sec.com", ACADEMIA_A);

        SecretKey key = Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtSecret));
        String expiredJwt = Jwts.builder()
                .id("jti-stale")
                .issuer(jwtIssuer)
                .audience().add(jwtAudience).and()
                .subject("stale@sec.com")
                .issuedAt(new Date(System.currentTimeMillis() - 60_000))
                .expiration(new Date(System.currentTimeMillis() - 10_000))
                .signWith(key)
                .compact();

        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(expiredJwt);
        headers.set("X-Academia-Id", "nonexistent-academia");

        var loginResp = restTemplate.exchange(
                "/api/v1/auth/login",
                HttpMethod.POST,
                new HttpEntity<>(Map.of("login", "stale@sec.com", "password", PW), headers),
                Map.class);
        assertThat(loginResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        String refreshToken = (String) loginResp.getBody().get("refreshToken");
        assertThat(refreshToken).isNotBlank();

        var refreshResp = restTemplate.exchange(
                "/api/v1/auth/refresh",
                HttpMethod.POST,
                new HttpEntity<>(Map.of("refreshToken", refreshToken), headers),
                Map.class);
        assertThat(refreshResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(refreshResp.getBody().get("token")).isNotNull();
    }

    @Test
    @DisplayName("/api/v1/admin/users sem token → 401; autenticado sem SUPER_ADMIN → 403")
    void adminUsers_semTokenRetorna401_semSuperAdminRetorna403() {
        var unauth = getJson("/api/v1/admin/users", bearer(null, null));
        assertThat(unauth.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        String roleId = roleUser(ACADEMIA_A);
        createUser("common-admin", "common-admin@sec.com", Map.of(ACADEMIA_A, Set.of(roleId)));
        String token = login("common-admin@sec.com");

        var forbidden = getJson("/api/v1/admin/users", bearer(token, ACADEMIA_A));
        assertThat(forbidden.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    @DisplayName("/api/v1/sys-mgmt/v1/overview sem token → 401; não-SUPER_ADMIN → 404 stealth; SUPER_ADMIN → 200")
    void sysMgmt_naoSuperAdminAutenticadoRetorna404_semTokenRetorna401() {
        var unauth = getJson("/api/v1/sys-mgmt/v1/overview", bearer(null, null));
        assertThat(unauth.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        String roleId = roleUser(ACADEMIA_A);
        createUser("non-super", "nonsuper@sec.com", Map.of(ACADEMIA_A, Set.of(roleId)));
        String userToken = login("nonsuper@sec.com");

        var stealth = getJson("/api/v1/sys-mgmt/v1/overview", bearer(userToken, ACADEMIA_A));
        assertThat(stealth.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        createUserInAcademia("super", "super@sec.com", ACADEMIA_A);
        String superToken = login("super@sec.com");

        var ok = getJson("/api/v1/sys-mgmt/v1/overview", bearer(superToken, ACADEMIA_A));
        assertThat(ok.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    private String roleUser(String academiaId) {
        Set<Permissao> naoSudo = java.util.EnumSet.allOf(Permissao.class);
        naoSudo.remove(Permissao.SUPER_ADMIN);
        return roleWith(academiaId, naoSudo);
    }
}