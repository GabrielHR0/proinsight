package com.prosup.proinsight.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.MongoTimeoutException;
import com.prosup.proinsight.domain.enums.Permissao;
import com.prosup.proinsight.domain.model.CustomUserDetails;
import com.prosup.proinsight.domain.model.User;
import com.prosup.proinsight.service.UserPermissionService;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class JwtAuthenticationFilterTest {

    @Mock
    private JwtTokenProvider tokenProvider;
    @Mock
    private UserPermissionService userPermissionService;

    private ProblemSecurityExceptionHandler entryPoint;
    private JwtAuthenticationFilter filter;

    @BeforeEach
    void setUp() {
        entryPoint = new ProblemSecurityExceptionHandler(new ObjectMapper());
        filter = new JwtAuthenticationFilter(tokenProvider, userPermissionService, entryPoint);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        TenantContext.clear();
    }

    private Authentication mockJwtAuth(String userId) {
        User user = new User();
        user.setId(userId);
        user.setEmail("user@test.com");
        user.setUserName("user");
        CustomUserDetails details = new CustomUserDetails(user, List.of(), Map.of());
        return new UsernamePasswordAuthenticationToken(details, "", List.of());
    }

    @Test
    @DisplayName("JWT válido + X-Academia-Id válido define autoridades e não chama validateToken redundante")
    void validJwtWithValidAcademiaHeader_setsAuthoritiesAndContinuesChain() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/clientes");
        request.setRequestURI("/api/v1/clientes");
        request.addHeader("Authorization", "Bearer valid.jwt.token");
        request.addHeader("X-Academia-Id", "acad-1");
        MockHttpServletResponse response = new MockHttpServletResponse();

        when(tokenProvider.getAuthentication("valid.jwt.token", request))
                .thenReturn(mockJwtAuth("user-1"));
        when(userPermissionService.loadAcademiaPermissoes("user-1"))
                .thenReturn(Map.of("acad-1", Set.of(Permissao.CLIENTES_LER)));

        AtomicBoolean chainCalled = new AtomicBoolean(false);
        filter.doFilter(request, response, (req, res) -> chainCalled.set(true));

        assertThat(chainCalled).isTrue();
        Authentication result = SecurityContextHolder.getContext().getAuthentication();
        assertThat(result).isNotNull();
        assertThat(result.getAuthorities())
                .extracting(Object::toString)
                .containsExactly("CLIENTES_LER");
        verify(tokenProvider, never()).validateToken(any());
        verify(tokenProvider).getAuthentication("valid.jwt.token", request);
    }

    @Test
    @DisplayName("JWT malformado em endpoint protegido delega 401 ao AuthenticationEntryPoint e interrompe chain")
    void malformedJwtOnProtectedEndpoint_delegatesToAuthenticationEntryPoint401() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/clientes");
        request.setRequestURI("/api/v1/clientes");
        request.addHeader("Authorization", "Bearer bad.jwt");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        when(tokenProvider.getAuthentication("bad.jwt", request))
                .thenThrow(new JwtException("Malformed JWT"));

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentType()).startsWith("application/problem+json");
        assertThat(response.getHeader("WWW-Authenticate")).isEqualTo("Bearer");
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    @DisplayName("JWT expirado em endpoint protegido delega 401 ao AuthenticationEntryPoint")
    void expiredJwtOnProtectedEndpoint_delegatesToAuthenticationEntryPoint401() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/clientes");
        request.setRequestURI("/api/v1/clientes");
        request.addHeader("Authorization", "Bearer expired.jwt");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        when(tokenProvider.getAuthentication("expired.jwt", request))
                .thenThrow(new JwtException("Expired JWT"));

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentType()).startsWith("application/problem+json");
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    @DisplayName("JWT revogado em endpoint protegido delega 401 ao AuthenticationEntryPoint")
    void revokedJwtOnProtectedEndpoint_delegatesToAuthenticationEntryPoint401() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/clientes");
        request.setRequestURI("/api/v1/clientes");
        request.addHeader("Authorization", "Bearer revoked.jwt");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        when(tokenProvider.getAuthentication("revoked.jwt", request))
                .thenThrow(new JwtException("Token JWT revogado"));

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    @DisplayName("Usuário inexistente/inativo → 401; bloqueado → 429 com Retry-After")
    void unknownOrInactiveUser401_lockedUser429() throws Exception {
        MockHttpServletRequest request1 = new MockHttpServletRequest("GET", "/api/v1/clientes");
        request1.setRequestURI("/api/v1/clientes");
        request1.addHeader("Authorization", "Bearer user.gone");
        MockHttpServletResponse response1 = new MockHttpServletResponse();
        FilterChain chain1 = mock(FilterChain.class);

        when(tokenProvider.getAuthentication("user.gone", request1)).thenReturn(mockJwtAuth("u-gone"));
        when(userPermissionService.loadAcademiaPermissoes("u-gone"))
                .thenThrow(new UsernameNotFoundException("User not found"));

        filter.doFilter(request1, response1, chain1);
        assertThat(response1.getStatus()).isEqualTo(401);
        verify(chain1, never()).doFilter(any(), any());

        MockHttpServletRequest request2 = new MockHttpServletRequest("GET", "/api/v1/clientes");
        request2.setRequestURI("/api/v1/clientes");
        request2.addHeader("Authorization", "Bearer user.locked");
        MockHttpServletResponse response2 = new MockHttpServletResponse();
        FilterChain chain2 = mock(FilterChain.class);

        when(tokenProvider.getAuthentication("user.locked", request2)).thenReturn(mockJwtAuth("u-locked"));
        when(userPermissionService.loadAcademiaPermissoes("u-locked"))
                .thenThrow(new LockedException("User account is locked"));

        filter.doFilter(request2, response2, chain2);
        assertThat(response2.getStatus()).isEqualTo(429);
        assertThat(response2.getHeader("Retry-After")).isEqualTo("60");
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verify(chain2, never()).doFilter(any(), any());
    }

    @Test
    @DisplayName("JWT expirado em endpoint permitAll de auth (/auth/refresh, /auth/login) não bloqueia chain")
    void expiredJwtOnPermitAllAuthEndpoint_doesNotBlockChain() throws Exception {
        for (String path : List.of("/api/v1/auth/login", "/api/v1/auth/refresh")) {
            MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
            request.setRequestURI(path);
            request.addHeader("Authorization", "Bearer expired.jwt");
            MockHttpServletResponse response = new MockHttpServletResponse();
            AtomicBoolean chainCalled = new AtomicBoolean(false);

            filter.doFilter(request, response, (req, res) -> chainCalled.set(true));

            assertThat(chainCalled).isTrue();
            assertThat(response.getStatus()).isEqualTo(200);
            verify(tokenProvider, never()).getAuthentication(any(), eq(request));
        }
    }

    @Test
    @DisplayName("JWT expirado em endpoint permitAll de catálogo prossegue anonimamente sem 401")
    void expiredJwtOnCatalogPermitAllEndpoint_continuesAnonymously() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/plans");
        request.setRequestURI("/api/v1/plans");
        request.addHeader("Authorization", "Bearer expired.jwt");
        MockHttpServletResponse response = new MockHttpServletResponse();

        when(tokenProvider.getAuthentication("expired.jwt", request))
                .thenThrow(new JwtException("Expired JWT"));

        AtomicBoolean chainCalled = new AtomicBoolean(false);
        filter.doFilter(request, response, (req, res) -> chainCalled.set(true));

        assertThat(chainCalled).isTrue();
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    @DisplayName("Token Bearer pk_ ou request já autenticado por API key não é rejeitado pelo JwtAuthenticationFilter")
    void bearerPkApiKeyToken_skipsJwtValidationAndContinuesChain() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        "api-key:test", null, List.of(new SimpleGrantedAuthority("CLIENTES_LER"))));

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/clientes");
        request.setRequestURI("/api/v1/clientes");
        request.addHeader("Authorization", "Bearer pk_123456");
        MockHttpServletResponse response = new MockHttpServletResponse();

        AtomicBoolean chainCalled = new AtomicBoolean(false);
        filter.doFilter(request, response, (req, res) -> chainCalled.set(true));

        assertThat(chainCalled).isTrue();
        verify(tokenProvider, never()).getAuthentication(any(), any());
    }

    @Test
    @DisplayName("Sem cabeçalho Authorization prossegue anonimamente")
    void noAuthorizationHeader_continuesChainAnonymously() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/clientes");
        request.setRequestURI("/api/v1/clientes");
        MockHttpServletResponse response = new MockHttpServletResponse();

        AtomicBoolean chainCalled = new AtomicBoolean(false);
        filter.doFilter(request, response, (req, res) -> chainCalled.set(true));

        assertThat(chainCalled).isTrue();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verify(tokenProvider, never()).getAuthentication(any(), any());
    }

    @Test
    @DisplayName("Erro de acesso ao MongoDB durante validação JWT retorna 503 ProblemDetail e interrompe chain")
    void databaseErrorDuringJwtAuth_returns503ProblemJson() throws Exception {
        MockHttpServletRequest request1 = new MockHttpServletRequest("GET", "/api/v1/clientes");
        request1.setRequestURI("/api/v1/clientes");
        request1.addHeader("Authorization", "Bearer valid.jwt");
        MockHttpServletResponse response1 = new MockHttpServletResponse();
        FilterChain chain1 = mock(FilterChain.class);

        when(tokenProvider.getAuthentication("valid.jwt", request1)).thenReturn(mockJwtAuth("u-db"));
        when(userPermissionService.loadAcademiaPermissoes("u-db"))
                .thenThrow(new DataAccessResourceFailureException("Mongo down"));

        filter.doFilter(request1, response1, chain1);

        assertThat(response1.getStatus()).isEqualTo(503);
        assertThat(response1.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("5");
        assertThat(response1.getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");
        assertThat(response1.getContentType()).startsWith("application/problem+json");
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verify(chain1, never()).doFilter(any(), any());

        MockHttpServletRequest request2 = new MockHttpServletRequest("GET", "/api/v1/clientes");
        request2.setRequestURI("/api/v1/clientes");
        request2.addHeader("Authorization", "Bearer valid.jwt.2");
        MockHttpServletResponse response2 = new MockHttpServletResponse();
        FilterChain chain2 = mock(FilterChain.class);

        when(tokenProvider.getAuthentication("valid.jwt.2", request2))
                .thenThrow(new MongoTimeoutException("Server selection timed out"));

        filter.doFilter(request2, response2, chain2);

        assertThat(response2.getStatus()).isEqualTo(503);
        assertThat(response2.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("5");
        assertThat(response2.getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");
        verify(chain2, never()).doFilter(any(), any());
    }

    @Test
    @DisplayName("tokenValidAfter rejeita JWT emitido antes do corte ou sem iat, e aceita emitido no corte ou após")
    void tokenValidAfter_enforcesIssuedAtThreshold() throws Exception {
        Instant validAfter = Instant.parse("2026-11-27T01:00:00.500Z");

        User user = new User();
        user.setId("u-rev");
        user.setEmail("rev@test.com");

        // 1. Token emitido antes de tokenValidAfter (mesmo segundo, 400ms < 500ms) -> 401
        MockHttpServletRequest oldReq = new MockHttpServletRequest("GET", "/api/v1/auth/me");
        oldReq.setRequestURI("/api/v1/auth/me");
        oldReq.addHeader("Authorization", "Bearer old.jwt");
        MockHttpServletResponse oldRes = new MockHttpServletResponse();
        FilterChain oldChain = mock(FilterChain.class);
        CustomUserDetails oldDetails = new CustomUserDetails(
                user, List.of(), Map.of(), validAfter.minusMillis(100), true);
        when(tokenProvider.getAuthentication("old.jwt", oldReq))
                .thenReturn(new UsernamePasswordAuthenticationToken(oldDetails, "", List.of()));
        when(userPermissionService.loadAcademiaPermissoes("u-rev")).thenReturn(Map.of());
        when(userPermissionService.getTokenValidAfter("u-rev")).thenReturn(validAfter);

        filter.doFilter(oldReq, oldRes, oldChain);
        assertThat(oldRes.getStatus()).isEqualTo(401);
        assertThat(oldRes.getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");
        verify(oldChain, never()).doFilter(any(), any());

        // 2. Token sem iat quando tokenValidAfter está definido -> 401
        MockHttpServletRequest noIatReq = new MockHttpServletRequest("GET", "/api/v1/auth/me");
        noIatReq.setRequestURI("/api/v1/auth/me");
        noIatReq.addHeader("Authorization", "Bearer noiat.jwt");
        MockHttpServletResponse noIatRes = new MockHttpServletResponse();
        FilterChain noIatChain = mock(FilterChain.class);
        when(tokenProvider.getAuthentication("noiat.jwt", noIatReq)).thenReturn(mockJwtAuth("u-rev"));

        filter.doFilter(noIatReq, noIatRes, noIatChain);
        assertThat(noIatRes.getStatus()).isEqualTo(401);
        verify(noIatChain, never()).doFilter(any(), any());

        // 3. Token emitido exatamente em tokenValidAfter -> 200
        MockHttpServletRequest newReq = new MockHttpServletRequest("GET", "/api/v1/auth/me");
        newReq.setRequestURI("/api/v1/auth/me");
        newReq.addHeader("Authorization", "Bearer new.jwt");
        MockHttpServletResponse newRes = new MockHttpServletResponse();
        CustomUserDetails newDetails = new CustomUserDetails(
                user, List.of(), Map.of(), validAfter, true);
        when(tokenProvider.getAuthentication("new.jwt", newReq))
                .thenReturn(new UsernamePasswordAuthenticationToken(newDetails, "", List.of()));
        AtomicBoolean newChainCalled = new AtomicBoolean(false);

        filter.doFilter(newReq, newRes, (req, res) -> newChainCalled.set(true));
        assertThat(newChainCalled).isTrue();
        assertThat(newRes.getStatus()).isEqualTo(200);

        // 4. Token legado sem iatMs (precisão de segundo) no mesmo segundo -> aceito
        SecurityContextHolder.clearContext();
        MockHttpServletRequest legacyReq = new MockHttpServletRequest("GET", "/api/v1/auth/me");
        legacyReq.setRequestURI("/api/v1/auth/me");
        legacyReq.addHeader("Authorization", "Bearer legacy.jwt");
        MockHttpServletResponse legacyRes = new MockHttpServletResponse();
        CustomUserDetails legacyDetails = new CustomUserDetails(
                user, List.of(), Map.of(), validAfter.truncatedTo(ChronoUnit.SECONDS), false);
        when(tokenProvider.getAuthentication("legacy.jwt", legacyReq))
                .thenReturn(new UsernamePasswordAuthenticationToken(legacyDetails, "", List.of()));
        AtomicBoolean legacyChainCalled = new AtomicBoolean(false);

        filter.doFilter(legacyReq, legacyRes, (req, res) -> legacyChainCalled.set(true));
        assertThat(legacyChainCalled).isTrue();
    }
}
