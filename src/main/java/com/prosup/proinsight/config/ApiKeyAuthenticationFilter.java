package com.prosup.proinsight.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.mongodb.MongoException;
import com.prosup.proinsight.infrastructure.persistence.document.ApiKeyDocument;
import com.prosup.proinsight.infrastructure.persistence.repository.ApiKeyRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

public class ApiKeyAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(ApiKeyAuthenticationFilter.class);
    private static final String API_KEY_PREFIX = "pk_";

    private static final int MAX_FAILURES_PER_WINDOW = 10;
    private static final Duration FAILURE_WINDOW = Duration.ofMinutes(1);
    private static final int MAX_CONSECUTIVE_FAILURES_PER_KEY = 5;

    private final ApiKeyRepository apiKeyRepository;
    private final boolean trustProxyHeaders;
    private final AuthenticationEntryPoint authenticationEntryPoint;

    private final Cache<String, Integer> failuresByIp = Caffeine.newBuilder()
            .expireAfterWrite(FAILURE_WINDOW)
            .build();

    private final Cache<String, Integer> consecutiveFailuresByKey = Caffeine.newBuilder()
            .maximumSize(10_000)
            .build();

    public ApiKeyAuthenticationFilter(ApiKeyRepository apiKeyRepository,
                                      boolean trustProxyHeaders,
                                      AuthenticationEntryPoint authenticationEntryPoint) {
        this.apiKeyRepository = apiKeyRepository;
        this.trustProxyHeaders = trustProxyHeaders;
        this.authenticationEntryPoint = authenticationEntryPoint;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return PublicEndpointMatcher.isAuthPermitAll(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain)
            throws ServletException, IOException {

        Authentication existingAuth = SecurityContextHolder.getContext().getAuthentication();
        if (existingAuth != null
                && existingAuth.isAuthenticated()
                && !(existingAuth instanceof AnonymousAuthenticationToken)
                && !"anonymousUser".equals(existingAuth.getPrincipal())) {
            chain.doFilter(request, response);
            return;
        }

        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith("Bearer " + API_KEY_PREFIX)) {
            chain.doFilter(request, response);
            return;
        }

        String rawKey = header.substring(7);

        String ip = ClientIpResolver.resolve(request, trustProxyHeaders);
        if (isIpBlocked(ip)) {
            writeTooManyRequests(request, response);
            return;
        }

        String keyHash = sha256(rawKey);

        Optional<ApiKeyDocument> apiKeyOpt;
        ApiKeyDocument apiKey = null;
        boolean invalidKey = false;
        try {
            apiKeyOpt = apiKeyRepository.findByKeyHashAndActiveTrue(keyHash);
            if (apiKeyOpt.isEmpty()) {
                invalidKey = true;
            } else {
                apiKey = apiKeyOpt.get();
                if (!apiKey.isValid()) {
                    recordFailure(ip);
                    recordKeyFailure(apiKey, keyHash);
                    invalidKey = true;
                }
            }
        } catch (DataAccessException | MongoException e) {
            SecurityContextHolder.clearContext();
            TenantContext.clear();
            log.error("Erro de acesso ao banco durante autenticação por API key: IP={}, URI={}, motivo={}",
                    request.getRemoteAddr(), request.getRequestURI(), e.getMessage());
            writeServiceUnavailable(request, response);
            return;
        }

        if (apiKeyOpt.isEmpty()) {
            recordFailure(ip);
            handleInvalidApiKey(request, response, chain);
            return;
        }
        if (invalidKey) {
            handleInvalidApiKey(request, response, chain);
            return;
        }

        resetFailures(ip, rawKey);

        var authorities = apiKey.getPermissions() != null
                ? apiKey.getPermissions().stream().map(SimpleGrantedAuthority::new).toList()
                : List.<SimpleGrantedAuthority>of();

        var auth = new UsernamePasswordAuthenticationToken(
                "api-key:" + apiKey.getLabel(), null, authorities);

        TenantContext.setAcademiaId(apiKey.getAcademiaId());

        SecurityContextHolder.getContext().setAuthentication(auth);

        try {
            chain.doFilter(request, response);
        } finally {
            TenantContext.clear();
            SecurityContextHolder.clearContext();
        }
    }

    private boolean isIpBlocked(String ip) {
        return failuresByIp.get(ip, k -> 0) > MAX_FAILURES_PER_WINDOW;
    }

    private void recordFailure(String ip) {
        failuresByIp.put(ip, failuresByIp.get(ip, k -> 0) + 1);
    }

    private void resetFailures(String ip, String rawKey) {
        failuresByIp.invalidate(ip);
        consecutiveFailuresByKey.invalidate(sha256(rawKey));
    }

    private void handleInvalidApiKey(HttpServletRequest request,
                                     HttpServletResponse response,
                                     FilterChain chain) throws ServletException, IOException {
        SecurityContextHolder.clearContext();
        TenantContext.clear();
        if (PublicEndpointMatcher.isCatalogOrHealthPermitAll(request)) {
            chain.doFilter(request, response);
            return;
        }
        authenticationEntryPoint.commence(
                request,
                response,
                new BadCredentialsException("API key inválida ou expirada."));
    }

    private void recordKeyFailure(ApiKeyDocument apiKey, String keyHash) {
        int failures = consecutiveFailuresByKey.get(keyHash, k -> 0) + 1;
        consecutiveFailuresByKey.put(keyHash, failures);

        if (failures >= MAX_CONSECUTIVE_FAILURES_PER_KEY) {
            apiKey.setActive(false);
            apiKeyRepository.save(apiKey);
            consecutiveFailuresByKey.invalidate(keyHash);
        }
    }

    private void writeTooManyRequests(HttpServletRequest request,
                                      HttpServletResponse response) throws IOException {
        String detail = "Muitas tentativas com API key. Tente novamente em 1 minuto.";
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
                HttpStatus.TOO_MANY_REQUESTS.value(),
                detail);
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

    private static String sha256(String value) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes());
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("SHA-256 not available", e);
        }
    }
}

