package com.prosup.proinsight.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.prosup.proinsight.infrastructure.persistence.document.ApiKeyDocument;
import com.prosup.proinsight.infrastructure.persistence.repository.ApiKeyRepository;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.AuthenticationEntryPoint;

import java.lang.reflect.Proxy;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

class ApiKeyAuthenticationFilterTest {

    private static final String ACADEMIA_ID = "academia-test";
    private static final String RAW_KEY = "pk_test_" + UUID.randomUUID().toString().replace("-", "");
    private static final String KEY_HASH = sha256(RAW_KEY);

    private final AuthenticationEntryPoint entryPoint =
            new ProblemSecurityExceptionHandler(new ObjectMapper());
    private ApiKeyDocument validDoc;

    @BeforeEach
    void setUp() {
        validDoc = new ApiKeyDocument(KEY_HASH, ACADEMIA_ID,
                Set.of("CLIENTES_LER", "AVALIACOES_LER"),
                Instant.now().plus(Duration.ofDays(30)), "test-key");
    }

    @AfterEach
    void cleanUp() {
        SecurityContextHolder.clearContext();
        TenantContext.clear();
    }

    private ApiKeyAuthenticationFilter newFilter(ApiKeyRepository repo) {
        return new ApiKeyAuthenticationFilter(repo, false, entryPoint);
    }

    @SuppressWarnings("unchecked")
    private static ApiKeyRepository createRepo(String keyHash, ApiKeyDocument doc) {
        return (ApiKeyRepository) Proxy.newProxyInstance(
                ApiKeyRepository.class.getClassLoader(),
                new Class<?>[]{ApiKeyRepository.class},
                (proxy, method, args) -> {
                    if ("findByKeyHashAndActiveTrue".equals(method.getName())) {
                        String kh = (String) args[0];
                        return (kh.equals(keyHash) && doc != null && doc.isActive())
                                ? Optional.of(doc)
                                : Optional.empty();
                    }
                    if ("save".equals(method.getName())) {
                        return args[0];
                    }
                    throw new UnsupportedOperationException(
                            "Unexpected method call: " + method.getName());
                });
    }

    private static String sha256(String value) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes());
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("SHA-256 not available", e);
        }
    }

    @Nested
    @DisplayName("API key valida")
    class ChaveValida {

        @Test
        @DisplayName("deve definir autenticacao com permissoes corretas")
        void autenticaComPermissoes() throws Exception {
            var filter = newFilter(createRepo(KEY_HASH, validDoc));
            var request = new MockHttpServletRequest("GET", "/api/v1/clientes");
            request.setRequestURI("/api/v1/clientes");
            request.addHeader("Authorization", "Bearer " + RAW_KEY);
            var response = new MockHttpServletResponse();

            Authentication[] captured = {null};
            filter.doFilter(request, response, (req, res) -> {
                captured[0] = SecurityContextHolder.getContext().getAuthentication();
            });

            assertThat(captured[0]).isNotNull();
            assertThat(captured[0].getPrincipal()).isEqualTo("api-key:test-key");
            assertThat(captured[0].getAuthorities())
                    .extracting(Object::toString)
                    .containsExactlyInAnyOrder("CLIENTES_LER", "AVALIACOES_LER");
        }

        @Test
        @DisplayName("deve configurar TenantContext com academiaId da chave")
        void configuraTenantContext() throws Exception {
            var filter = newFilter(createRepo(KEY_HASH, validDoc));
            var request = new MockHttpServletRequest("GET", "/api/v1/clientes");
            request.setRequestURI("/api/v1/clientes");
            request.addHeader("Authorization", "Bearer " + RAW_KEY);
            var response = new MockHttpServletResponse();

            String[] capturedTenant = {null};
            filter.doFilter(request, response, (req, res) -> {
                capturedTenant[0] = TenantContext.getAcademiaId();
            });

            assertThat(capturedTenant[0]).isEqualTo(ACADEMIA_ID);
        }
    }

    @Nested
    @DisplayName("Casos de autenticacao negada")
    class AutenticacaoNegada {

        @Test
        @DisplayName("deve ignorar request sem cabecalho Authorization")
        void semAuthorization() throws Exception {
            var filter = newFilter(createRepo(KEY_HASH, validDoc));
            var request = new MockHttpServletRequest("GET", "/api/v1/clientes");
            request.setRequestURI("/api/v1/clientes");
            var response = new MockHttpServletResponse();

            filter.doFilter(request, response, (req, res) -> {});

            assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        }

        @Test
        @DisplayName("deve ignorar request sem prefixo pk_ no token")
        void semPrefixoPk() throws Exception {
            var filter = newFilter(createRepo(KEY_HASH, validDoc));
            var request = new MockHttpServletRequest("GET", "/api/v1/clientes");
            request.setRequestURI("/api/v1/clientes");
            request.addHeader("Authorization", "Bearer token-comum-jwt");
            var response = new MockHttpServletResponse();

            filter.doFilter(request, response, (req, res) -> {});

            assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        }

        @Test
        @DisplayName("deve delegar 401 e interromper chain com chave inexistente")
        void chaveInexistente() throws Exception {
            var filter = newFilter(createRepo("hash_inexistente", null));
            var request = new MockHttpServletRequest("GET", "/api/v1/clientes");
            request.setRequestURI("/api/v1/clientes");
            request.addHeader("Authorization", "Bearer pk_chave_inexistente");
            var response = new MockHttpServletResponse();
            AtomicBoolean chainCalled = new AtomicBoolean(false);

            filter.doFilter(request, response, (req, res) -> chainCalled.set(true));

            assertThat(response.getStatus()).isEqualTo(401);
            assertThat(response.getContentType()).startsWith("application/problem+json");
            assertThat(chainCalled).isFalse();
            assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        }

        @Test
        @DisplayName("deve delegar 401 e interromper chain com chave expirada")
        void chaveExpirada() throws Exception {
            var hash = sha256("pk_expirada_key");
            var doc = new ApiKeyDocument(hash, ACADEMIA_ID, Set.of("CLIENTES_LER"),
                    Instant.now().minus(Duration.ofDays(1)), "expirada");
            var filter = newFilter(createRepo(hash, doc));

            var request = new MockHttpServletRequest("GET", "/api/v1/clientes");
            request.setRequestURI("/api/v1/clientes");
            request.addHeader("Authorization", "Bearer pk_expirada_key");
            var response = new MockHttpServletResponse();
            AtomicBoolean chainCalled = new AtomicBoolean(false);

            filter.doFilter(request, response, (req, res) -> chainCalled.set(true));

            assertThat(response.getStatus()).isEqualTo(401);
            assertThat(response.getContentType()).startsWith("application/problem+json");
            assertThat(chainCalled).isFalse();
            assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        }

        @Test
        @DisplayName("deve delegar 401 e interromper chain com chave inativa")
        void chaveInativa() throws Exception {
            var hash = sha256("pk_inativa_key");
            var doc = new ApiKeyDocument(hash, ACADEMIA_ID, Set.of("CLIENTES_LER"),
                    Instant.now().plus(Duration.ofDays(30)), "inativa");
            doc.setActive(false);
            var filter = newFilter(createRepo(hash, doc));

            var request = new MockHttpServletRequest("GET", "/api/v1/clientes");
            request.setRequestURI("/api/v1/clientes");
            request.addHeader("Authorization", "Bearer pk_inativa_key");
            var response = new MockHttpServletResponse();
            AtomicBoolean chainCalled = new AtomicBoolean(false);

            filter.doFilter(request, response, (req, res) -> chainCalled.set(true));

            assertThat(response.getStatus()).isEqualTo(401);
            assertThat(response.getContentType()).startsWith("application/problem+json");
            assertThat(chainCalled).isFalse();
            assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        }

        @Test
        @DisplayName("chave expirada ativa incrementa falhas por IP e retorna 429 após exceder janela")
        void chaveExpiradaAtiva_incrementaFalhasPorIpERetorna401E429() throws Exception {
            var hash = sha256("pk_expirada_rate");
            var doc = new ApiKeyDocument(hash, ACADEMIA_ID, Set.of("CLIENTES_LER"),
                    Instant.now().minus(Duration.ofDays(1)), "expirada");
            var filter = newFilter(createRepo(hash, doc));

            for (int i = 0; i < 11; i++) {
                var req = new MockHttpServletRequest("GET", "/api/v1/clientes");
                req.setRequestURI("/api/v1/clientes");
                req.setRemoteAddr("10.0.0.50");
                req.addHeader("Authorization", "Bearer pk_expirada_rate");
                var res = new MockHttpServletResponse();
                filter.doFilter(req, res, (r, s) -> {});
                assertThat(res.getStatus()).isEqualTo(401);
            }

            var blockedReq = new MockHttpServletRequest("GET", "/api/v1/clientes");
            blockedReq.setRequestURI("/api/v1/clientes");
            blockedReq.setRemoteAddr("10.0.0.50");
            blockedReq.addHeader("Authorization", "Bearer pk_expirada_rate");
            var blockedRes = new MockHttpServletResponse();
            filter.doFilter(blockedReq, blockedRes, (r, s) -> {});

            assertThat(blockedRes.getStatus()).isEqualTo(429);
            assertThat(blockedRes.getContentType()).startsWith("application/problem+json");
            assertThat(blockedRes.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("60");
            assertThat(blockedRes.getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");
            assertThat(blockedRes.getContentAsString())
                    .contains("\"type\":\"proinsight://problems/too-many-requests\"")
                    .contains("\"title\":\"Too Many Requests\"")
                    .contains("\"status\":429");
        }

        @Test
        @DisplayName("5 falhas consecutivas com chave expirada desativa a chave no banco")
        void cincoFalhasConsecutivasPorChaveExpirada_desativaChaveNoBanco() throws Exception {
            var hash = sha256("pk_expirada_deactivate");
            var doc = new ApiKeyDocument(hash, ACADEMIA_ID, Set.of("CLIENTES_LER"),
                    Instant.now().minus(Duration.ofDays(1)), "expirada");
            var filter = newFilter(createRepo(hash, doc));

            for (int i = 0; i < 5; i++) {
                var req = new MockHttpServletRequest("GET", "/api/v1/clientes");
                req.setRequestURI("/api/v1/clientes");
                req.setRemoteAddr("10.0.0." + (i + 1));
                req.addHeader("Authorization", "Bearer pk_expirada_deactivate");
                var res = new MockHttpServletResponse();
                filter.doFilter(req, res, (r, s) -> {});
                assertThat(res.getStatus()).isEqualTo(401);
            }

            assertThat(doc.isActive()).isFalse();
        }

        @Test
        @DisplayName("chave inválida em endpoint permitAll de auth não bloqueia chain")
        void chaveInvalidaEmEndpointPublicoAuth_naoBloqueiaChain() throws Exception {
            var filter = newFilter(createRepo("hash_inexistente", null));
            var request = new MockHttpServletRequest("POST", "/api/v1/auth/login");
            request.setRequestURI("/api/v1/auth/login");
            request.addHeader("Authorization", "Bearer pk_chave_inexistente");
            var response = new MockHttpServletResponse();
            AtomicBoolean chainCalled = new AtomicBoolean(false);

            filter.doFilter(request, response, (req, res) -> chainCalled.set(true));

            assertThat(chainCalled).isTrue();
            assertThat(response.getStatus()).isEqualTo(200);
        }

        @Test
        @DisplayName("erro de acesso ao MongoDB retorna 503 ProblemDetail e interrompe chain")
        void erroBanco_retorna503ProblemJson() throws Exception {
            ApiKeyRepository failingRepo = (ApiKeyRepository) Proxy.newProxyInstance(
                    ApiKeyRepository.class.getClassLoader(),
                    new Class<?>[]{ApiKeyRepository.class},
                    (proxy, method, args) -> {
                        if ("findByKeyHashAndActiveTrue".equals(method.getName())) {
                            throw new DataAccessResourceFailureException("Mongo unavailable");
                        }
                        throw new UnsupportedOperationException(method.getName());
                    });
            var filter = newFilter(failingRepo);
            var request = new MockHttpServletRequest("GET", "/api/v1/clientes");
            request.setRequestURI("/api/v1/clientes");
            request.addHeader("Authorization", "Bearer " + RAW_KEY);
            var response = new MockHttpServletResponse();
            AtomicBoolean chainCalled = new AtomicBoolean(false);

            filter.doFilter(request, response, (req, res) -> chainCalled.set(true));

            assertThat(chainCalled).isFalse();
            assertThat(response.getStatus()).isEqualTo(503);
            assertThat(response.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("5");
            assertThat(response.getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");
            assertThat(response.getContentType()).startsWith("application/problem+json");
            assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
            assertThat(TenantContext.getAcademiaId()).isNull();
        }
    }
}
