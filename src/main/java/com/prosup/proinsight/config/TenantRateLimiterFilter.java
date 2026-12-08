package com.prosup.proinsight.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Limite de requisições por academia (tenant) por minuto.
 * Conta por tenant, não por IP — impede que um tenant consuma
 * o recurso dos demais (noisy neighbor).
 */
public class TenantRateLimiterFilter extends OncePerRequestFilter {

    private static final Duration WINDOW = Duration.ofMinutes(1);
    private static final int DEFAULT_MAX_PER_MINUTE = 600;
    private static final Set<String> EXCLUDED_PATHS = Set.of(
            "/api/v1/auth/login",
            "/api/v1/auth/register",
            "/api/v1/auth/refresh",
            "/api/v1/auth/forgot-password",
            "/api/v1/auth/reset-password"
    );

    private final int maxRequestsPerMinute;
    private final ObjectMapper objectMapper;
    private final Cache<String, AtomicInteger> requests;

    public TenantRateLimiterFilter(int maxPerMinute, boolean enabled) {
        this(maxPerMinute, enabled, new ObjectMapper());
    }

    public TenantRateLimiterFilter(int maxPerMinute, boolean enabled, ObjectMapper objectMapper) {
        this.maxRequestsPerMinute = enabled ? maxPerMinute : DEFAULT_MAX_PER_MINUTE;
        this.objectMapper = objectMapper != null ? objectMapper : new ObjectMapper();
        this.requests = Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofMinutes(2))
                .build();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain)
            throws ServletException, IOException {

        String tenantId = TenantContext.getAcademiaId();
        if (tenantId == null || tenantId.isBlank()) {
            filterChain.doFilter(request, response);
            return;
        }

        long currentMinute = System.currentTimeMillis() / 60_000L;
        String windowKey = tenantId + ":" + currentMinute;
        AtomicInteger counter = requests.get(windowKey, k -> new AtomicInteger(0));
        int count = counter.incrementAndGet();


        int remaining = maxRequestsPerMinute - count;
        response.setHeader("X-RateLimit-Limit", String.valueOf(maxRequestsPerMinute));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(Math.max(remaining, 0)));
        response.setHeader("X-RateLimit-Reset", String.valueOf(WINDOW.toSeconds()));

        if (count > maxRequestsPerMinute) {
            response.setHeader("Retry-After", "60");
            ProblemSecurityExceptionHandler.writeProblem(
                    objectMapper,
                    request,
                    response,
                    "proinsight://problems/too-many-requests",
                    "Too Many Requests",
                    HttpStatus.TOO_MANY_REQUESTS.value(),
                    "Limite de requisições da academia atingido. Aguarde 1 minuto.");
            return;
        }

        filterChain.doFilter(request, response);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return EXCLUDED_PATHS.contains(PublicEndpointMatcher.extractPath(request));
    }

    public void reset() {
        requests.invalidateAll();
    }
}
