package com.prosup.proinsight.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.MongoException;
import com.prosup.proinsight.domain.enums.Permissao;
import com.prosup.proinsight.domain.model.CustomUserDetails;
import com.prosup.proinsight.domain.model.User;
import com.prosup.proinsight.service.UserPermissionService;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthenticationFilter.class);

    private final JwtTokenProvider tokenProvider;
    private final UserPermissionService userPermissionService;
    private final AuthenticationEntryPoint authenticationEntryPoint;

    public JwtAuthenticationFilter(JwtTokenProvider tokenProvider,
                                   UserPermissionService userPermissionService,
                                   AuthenticationEntryPoint authenticationEntryPoint) {
        this.tokenProvider = tokenProvider;
        this.userPermissionService = userPermissionService;
        this.authenticationEntryPoint = authenticationEntryPoint;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return PublicEndpointMatcher.isAuthPermitAll(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain)
            throws ServletException, IOException {
        Authentication existingAuth = SecurityContextHolder.getContext().getAuthentication();
        if (existingAuth != null
                && existingAuth.isAuthenticated()
                && !(existingAuth instanceof AnonymousAuthenticationToken)
                && !"anonymousUser".equals(existingAuth.getPrincipal())) {
            filterChain.doFilter(request, response);
            return;
        }

        String token = resolveToken(request);
        if (token == null || token.startsWith("pk_")) {
            filterChain.doFilter(request, response);
            return;
        }

        try {
            Authentication auth = tokenProvider.getAuthentication(token, request);
            SecurityContextHolder.getContext().setAuthentication(
                    refreshAuthorities(auth, request.getHeader("X-Academia-Id")));
        } catch (DataAccessException | MongoException e) {
            SecurityContextHolder.clearContext();
            TenantContext.clear();
            log.error("Erro de acesso ao banco durante autenticação JWT: IP={}, URI={}, motivo={}",
                    request.getRemoteAddr(), request.getRequestURI(), e.getMessage());
            writeServiceUnavailable(request, response);
            return;
        } catch (LockedException e) {
            SecurityContextHolder.clearContext();
            TenantContext.clear();
            log.warn("Conta bloqueada durante autenticação JWT: IP={}, URI={}, motivo={}",
                    request.getRemoteAddr(), request.getRequestURI(), e.getMessage());
            writeTooManyRequests(request, response,
                    "Conta temporariamente bloqueada. Tente novamente mais tarde.");
            return;
        } catch (JwtException | IllegalArgumentException | AuthenticationException e) {
            SecurityContextHolder.clearContext();
            TenantContext.clear();
            log.warn("Falha ao autenticar token JWT: IP={}, URI={}, motivo={}",
                    request.getRemoteAddr(), request.getRequestURI(), e.getMessage());

            if (PublicEndpointMatcher.isCatalogOrHealthPermitAll(request)) {
                filterChain.doFilter(request, response);
                return;
            }
            authenticationEntryPoint.commence(
                    request,
                    response,
                    e instanceof BadCredentialsException bce
                            ? bce
                            : new BadCredentialsException("Token JWT inválido ou expirado."));
            return;
        }

        filterChain.doFilter(request, response);
    }

    /**
     * Re-resolve as permissões do usuário a partir do banco (com cache de 60s)
     * em vez de confiar nas claims do JWT, que ficam congeladas por 24h.
     * Usuário deletado/desativado deixa de autenticar imediatamente (fail-closed).
     */
    private Authentication refreshAuthorities(Authentication auth, String academiaId) {
        Object principal = auth.getPrincipal();
        if (!(principal instanceof CustomUserDetails userDetails)) {
            return auth;
        }
        User user = userDetails.getUser();
        if (user.getId() == null || user.getId().isBlank()) {
            throw new BadCredentialsException("Token JWT sem userId válido.");
        }
        Map<String, Set<Permissao>> freshPermissoes =
                userPermissionService.loadAcademiaPermissoes(user.getId());

        Instant tokenValidAfter = userPermissionService.getTokenValidAfter(user.getId());
        if (tokenValidAfter != null) {
            Instant issuedAt = userDetails.getTokenIssuedAt();
            if (issuedAt == null) {
                throw new BadCredentialsException("Token JWT sem data de emissão válida.");
            }
            Instant effectiveThreshold = userDetails.isTokenIssuedAtPrecise()
                    ? tokenValidAfter
                    : tokenValidAfter.truncatedTo(ChronoUnit.SECONDS);
            if (issuedAt.isBefore(effectiveThreshold)) {
                throw new BadCredentialsException("Token JWT revogado após alteração de segurança.");
            }
        }

        log.debug("[AUTH] userId={}, academiaId.header={}, academias.do.usuario={}, permissoes.map={}",
                user.getId(),
                academiaId,
                freshPermissoes.keySet(),
                freshPermissoes.keySet().stream()
                        .collect(java.util.stream.Collectors.toMap(
                                k -> k,
                                k -> freshPermissoes.get(k).stream().map(Enum::name).toList())));

        Set<Permissao> effective;
        if (academiaId == null) {
            log.warn("[AUTH] Header X-Academia-Id ausente. userId={}, academias.disponiveis={}",
                    user.getId(), freshPermissoes.keySet());
            effective = Set.of();
        } else if (!freshPermissoes.containsKey(academiaId)) {
            log.warn("[AUTH] X-Academia-Id={} não encontrado nas academias do usuário. userId={}, academias.disponiveis={}",
                    academiaId, user.getId(), freshPermissoes.keySet());
            effective = Set.of();
        } else {
            effective = freshPermissoes.get(academiaId);
            log.debug("[AUTH] Permissões resolvidas: userId={}, academiaId={}, permissoes={}",
                    user.getId(), academiaId, effective.stream().map(Enum::name).toList());
        }

        Set<GrantedAuthority> authorities = effective.stream()
                .map(p -> (GrantedAuthority) new SimpleGrantedAuthority(p.name()))
                .collect(Collectors.toSet());

        boolean isGlobalSuperAdmin = freshPermissoes.values().stream()
                .flatMap(Set::stream)
                .anyMatch(p -> p == Permissao.SUPER_ADMIN);
        if (isGlobalSuperAdmin) {
            authorities.add(new SimpleGrantedAuthority("SUPER_ADMIN"));
        }

        CustomUserDetails refreshed = new CustomUserDetails(
                user,
                authorities,
                freshPermissoes,
                userDetails.getTokenIssuedAt(),
                userDetails.isTokenIssuedAtPrecise());
        return new UsernamePasswordAuthenticationToken(refreshed, "", authorities);
    }

    private void writeServiceUnavailable(HttpServletRequest request,
                                         HttpServletResponse response) throws IOException {
        String detail = "Serviço temporariamente indisponível. Tente novamente em instantes.";
        if (authenticationEntryPoint instanceof ProblemSecurityExceptionHandler problemHandler) {
            problemHandler.writeServiceUnavailable(request, response, detail);
            return;
        }
        response.setHeader("Retry-After", "5");
        ProblemSecurityExceptionHandler.writeProblem(
                new ObjectMapper(),
                request,
                response,
                "proinsight://problems/service-unavailable",
                "Service Unavailable",
                HttpServletResponse.SC_SERVICE_UNAVAILABLE,
                detail);
    }

    private void writeTooManyRequests(HttpServletRequest request,
                                      HttpServletResponse response,
                                      String detail) throws IOException {
        if (authenticationEntryPoint instanceof ProblemSecurityExceptionHandler problemHandler) {
            problemHandler.writeTooManyRequests(request, response, detail, 60);
            return;
        }
        response.setHeader("Retry-After", "60");
        ProblemSecurityExceptionHandler.writeProblem(
                new ObjectMapper(),
                request,
                response,
                "proinsight://problems/too-many-requests",
                "Too Many Requests",
                org.springframework.http.HttpStatus.TOO_MANY_REQUESTS.value(),
                detail);
    }

    private String resolveToken(HttpServletRequest request) {
        String bearer = request.getHeader("Authorization");
        if(bearer != null && bearer.startsWith("Bearer ")) {
            return bearer.substring(7);
        }
        return null;
    }
}
