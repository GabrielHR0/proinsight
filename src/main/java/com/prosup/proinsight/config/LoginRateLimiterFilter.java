package com.prosup.proinsight.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.prosup.proinsight.service.CaptchaService;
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
 * Limite de tentativas dos endpoints de autenticação.
 *
 * <p>Ao exceder o limite, o cliente recebe {@code 428 Precondition Required}
 * com {@code X-Captcha-Required: true} em vez de esperar {@code Retry-After}.
 * Ao reenviar com um captcha válido no header configurado, o bucket é zerado e
 * a requisição segue normalmente.</p>
 */
public class LoginRateLimiterFilter extends OncePerRequestFilter {

    public static final int DEFAULT_MAX_ATTEMPTS = 10;
    public static final String DEFAULT_CAPTCHA_HEADER = "X-Captcha-Token";

    private final boolean trustProxyHeaders;
    private final ObjectMapper objectMapper;
    private final CaptchaService captchaService;
    private final int maxAttempts;
    private final String captchaHeader;

    private static final Duration WINDOW = Duration.ofMinutes(1);
    private static final String REGISTER_PATH = "/api/v1/auth/register";
    private static final Set<String> PROTECTED_PATHS = Set.of(
            "/api/v1/auth/login",
            REGISTER_PATH,
            "/api/v1/auth/refresh",
            "/api/v1/auth/forgot-password",
            "/api/v1/auth/reset-password",
            "/api/v1/auth/me/password"
    );

    public LoginRateLimiterFilter(boolean trustProxyHeaders,
                                  ObjectMapper objectMapper,
                                  CaptchaService captchaService,
                                  int maxAttempts,
                                  String captchaHeader) {
        this.trustProxyHeaders = trustProxyHeaders;
        this.objectMapper = objectMapper != null ? objectMapper : new ObjectMapper();
        this.captchaService = captchaService;
        this.maxAttempts = maxAttempts > 0 ? maxAttempts : DEFAULT_MAX_ATTEMPTS;
        this.captchaHeader = (captchaHeader == null || captchaHeader.isBlank())
                ? DEFAULT_CAPTCHA_HEADER
                : captchaHeader;
    }

    private final Cache<String, AtomicInteger> attempts = Caffeine.newBuilder()
            .expireAfterWrite(WINDOW)
            .maximumSize(50_000)
            .build();

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain)
            throws ServletException, IOException {

        String path = PublicEndpointMatcher.extractPath(request);
        String ip = ClientIpResolver.resolve(request, trustProxyHeaders);
        String bucketKey = ip + ":" + path;

        AtomicInteger counter = attempts.get(bucketKey, k -> new AtomicInteger(0));

        boolean captchaVerified = verifyCaptchaIfPresent(request, response, ip, counter);
        if (response.getStatus() == HttpStatus.PRECONDITION_REQUIRED.value()) {
            return;
        }

        if (REGISTER_PATH.equals(path)) {
            if (counter.get() >= maxAttempts && !captchaVerified) {
                writeLimitResponse(request, response);
                return;
            }
            boolean completedNormally = false;
            try {
                filterChain.doFilter(request, response);
                completedNormally = true;
            } finally {
                if (completedNormally) {
                    int status = response.getStatus();
                    // Não penaliza tentativas bem-sucedidas nem rejeições de validação (400) no cadastro.
                    if (!(status >= 200 && status < 300)
                            && status != HttpStatus.BAD_REQUEST.value()) {
                        counter.incrementAndGet();
                    }
                }
            }
            return;
        }

        int count = counter.incrementAndGet();

        if (count > maxAttempts && !captchaVerified) {
            counter.updateAndGet(v -> v > 0 ? v - 1 : 0);
            writeLimitResponse(request, response);
            return;
        }

        boolean completedNormally = false;
        try {
            filterChain.doFilter(request, response);
            completedNormally = true;
        } finally {
            if (completedNormally) {
                // Não penaliza tentativas bem-sucedidas.
                int status = response.getStatus();
                if (status >= 200 && status < 300) {
                    counter.updateAndGet(v -> v > 0 ? v - 1 : 0);
                }
            }
        }
    }

    /**
     * Valida o captcha sempre que o header estiver presente — não apenas quando
     * o bucket de IP estourou — para que controllers possam liberar bloqueios
     * por identidade no mesmo request.
     */
    private boolean verifyCaptchaIfPresent(HttpServletRequest request,
                                           HttpServletResponse response,
                                           String ip,
                                           AtomicInteger counter) throws IOException {
        if (captchaService == null || !captchaService.isEnabled()) {
            return false;
        }
        String token = request.getHeader(captchaHeader);
        if (token == null || token.isBlank()) {
            return false;
        }
        if (!captchaService.verify(token, ip)) {
            writeCaptchaRequired(request, response);
            return false;
        }
        request.setAttribute(CaptchaService.VERIFIED_ATTRIBUTE, Boolean.TRUE);
        counter.set(0);
        return true;
    }

    private void writeLimitResponse(HttpServletRequest request,
                                    HttpServletResponse response) throws IOException {
        if (captchaService != null && captchaService.isEnabled()) {
            writeCaptchaRequired(request, response);
        } else {
            writeTooManyRequests(request, response);
        }
    }

    private void writeCaptchaRequired(HttpServletRequest request,
                                      HttpServletResponse response) throws IOException {
        response.setHeader("X-Captcha-Required", "true");
        response.setHeader("X-Captcha-Header", captchaHeader);
        ProblemSecurityExceptionHandler.writeProblem(
                objectMapper,
                request,
                response,
                "proinsight://problems/captcha-required",
                "Captcha Required",
                HttpStatus.PRECONDITION_REQUIRED.value(),
                "Muitas tentativas. Resolva o captcha e tente novamente.");
    }

    private void writeTooManyRequests(HttpServletRequest request,
                                      HttpServletResponse response) throws IOException {
        response.setHeader("Retry-After", "60");
        ProblemSecurityExceptionHandler.writeProblem(
                objectMapper,
                request,
                response,
                "proinsight://problems/too-many-requests",
                "Too Many Requests",
                HttpStatus.TOO_MANY_REQUESTS.value(),
                "Muitas tentativas. Tente novamente em 1 minuto.");
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !PROTECTED_PATHS.contains(PublicEndpointMatcher.extractPath(request));
    }

    public void reset() {
        attempts.invalidateAll();
    }
}
