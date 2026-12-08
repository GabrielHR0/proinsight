package com.prosup.proinsight.config;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.prosup.proinsight.service.CaptchaService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LoginRateLimiterFilterTest {

    private static final int MAX_ATTEMPTS = LoginRateLimiterFilter.DEFAULT_MAX_ATTEMPTS;
    private static final String CAPTCHA_HEADER = "X-Captcha-Token";
    private static final String VALID_CAPTCHA = "valid-captcha";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private CaptchaService captchaService;
    private LoginRateLimiterFilter filter;

    @BeforeEach
    void setUp() {
        captchaService = mock(CaptchaService.class);
        when(captchaService.isEnabled()).thenReturn(true);
        when(captchaService.verify(eq(VALID_CAPTCHA), anyString())).thenReturn(true);
        filter = new LoginRateLimiterFilter(
                false, objectMapper, captchaService, MAX_ATTEMPTS, CAPTCHA_HEADER);
    }

    @Test
    @DisplayName("Isola buckets por endpoint para que falhas em /login não afetem /refresh")
    void separatesBucketsPerEndpoint() throws Exception {
        for (int i = 0; i <= MAX_ATTEMPTS; i++) {
            var loginReq = new MockHttpServletRequest("POST", "/api/v1/auth/login");
            loginReq.setRequestURI("/api/v1/auth/login");
            loginReq.setRemoteAddr("10.0.0.1");
            var loginRes = new MockHttpServletResponse();
            filter.doFilter(loginReq, loginRes, (req, res) -> ((MockHttpServletResponse) res).setStatus(401));
            if (i < MAX_ATTEMPTS) {
                assertThat(loginRes.getStatus()).isEqualTo(401);
            } else {
                assertThat(loginRes.getStatus()).isEqualTo(428);
                assertThat(loginRes.getContentType()).startsWith("application/problem+json");
                assertThat(loginRes.getHeader("X-Captcha-Required")).isEqualTo("true");
                assertThat(loginRes.getHeader("X-Captcha-Header")).isEqualTo(CAPTCHA_HEADER);
                assertThat(loginRes.getHeader(HttpHeaders.RETRY_AFTER)).isNull();
                assertThat(loginRes.getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");
                Map<String, Object> body = objectMapper.readValue(
                        loginRes.getContentAsString(), new TypeReference<>() {});
                assertThat(body)
                        .containsEntry("type", "proinsight://problems/captcha-required")
                        .containsEntry("title", "Captcha Required")
                        .containsEntry("status", 428)
                        .containsEntry("instance", "/api/v1/auth/login");
            }
        }

        var refreshReq = new MockHttpServletRequest("POST", "/api/v1/auth/refresh");
        refreshReq.setRequestURI("/api/v1/auth/refresh");
        refreshReq.setRemoteAddr("10.0.0.1");
        var refreshRes = new MockHttpServletResponse();
        filter.doFilter(refreshReq, refreshRes, (req, res) -> ((MockHttpServletResponse) res).setStatus(200));

        assertThat(refreshRes.getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("Captcha válido zera o bucket e libera a requisição sem espera")
    void validCaptchaResetsBucketAndAllowsRequest() throws Exception {
        for (int i = 0; i < MAX_ATTEMPTS; i++) {
            var req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
            req.setRequestURI("/api/v1/auth/login");
            req.setRemoteAddr("10.0.0.50");
            var res = new MockHttpServletResponse();
            filter.doFilter(req, res, (r, s) -> ((MockHttpServletResponse) s).setStatus(401));
            assertThat(res.getStatus()).isEqualTo(401);
        }

        var blockedReq = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        blockedReq.setRequestURI("/api/v1/auth/login");
        blockedReq.setRemoteAddr("10.0.0.50");
        var blockedRes = new MockHttpServletResponse();
        filter.doFilter(blockedReq, blockedRes, (r, s) -> ((MockHttpServletResponse) s).setStatus(401));
        assertThat(blockedRes.getStatus()).isEqualTo(428);

        var solvedReq = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        solvedReq.setRequestURI("/api/v1/auth/login");
        solvedReq.setRemoteAddr("10.0.0.50");
        solvedReq.addHeader(CAPTCHA_HEADER, VALID_CAPTCHA);
        var solvedRes = new MockHttpServletResponse();
        filter.doFilter(solvedReq, solvedRes, (r, s) -> ((MockHttpServletResponse) s).setStatus(401));
        assertThat(solvedRes.getStatus()).isEqualTo(401);

        var afterResetReq = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        afterResetReq.setRequestURI("/api/v1/auth/login");
        afterResetReq.setRemoteAddr("10.0.0.50");
        var afterResetRes = new MockHttpServletResponse();
        filter.doFilter(afterResetReq, afterResetRes, (r, s) -> ((MockHttpServletResponse) s).setStatus(401));
        assertThat(afterResetRes.getStatus()).isEqualTo(401);
    }

    @Test
    @DisplayName("Captcha inválido responde 428 mesmo abaixo do limite")
    void invalidCaptchaIsRejectedEvenBelowLimit() throws Exception {
        var req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        req.setRequestURI("/api/v1/auth/login");
        req.setRemoteAddr("10.0.0.51");
        req.addHeader(CAPTCHA_HEADER, "invalid-captcha");
        var res = new MockHttpServletResponse();

        filter.doFilter(req, res, (r, s) -> ((MockHttpServletResponse) s).setStatus(401));

        assertThat(res.getStatus()).isEqualTo(428);
        assertThat(res.getHeader("X-Captcha-Required")).isEqualTo("true");
    }

    @Test
    @DisplayName("Rejeições 400 de validação em /register são reembolsadas e não bloqueiam /register nem /login")
    void register400IsRefundedAndDoesNotTriggerBlock() throws Exception {
        for (int i = 0; i < MAX_ATTEMPTS * 2; i++) {
            var req = new MockHttpServletRequest("POST", "/api/v1/auth/register");
            req.setRequestURI("/api/v1/auth/register");
            req.setRemoteAddr("10.0.0.2");
            var res = new MockHttpServletResponse();
            filter.doFilter(req, res, (r, s) -> ((MockHttpServletResponse) s).setStatus(400));
            assertThat(res.getStatus()).isEqualTo(400);
        }

        var loginReq = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        loginReq.setRequestURI("/api/v1/auth/login");
        loginReq.setRemoteAddr("10.0.0.2");
        var loginRes = new MockHttpServletResponse();
        filter.doFilter(loginReq, loginRes, (r, s) -> ((MockHttpServletResponse) s).setStatus(200));
        assertThat(loginRes.getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("Conflitos 409 em /register contam contra o bucket de /register apenas")
    void register409CountsAgainstRegisterBucketOnly() throws Exception {
        for (int i = 0; i < MAX_ATTEMPTS; i++) {
            var req = new MockHttpServletRequest("POST", "/api/v1/auth/register");
            req.setRequestURI("/api/v1/auth/register");
            req.setRemoteAddr("10.0.0.3");
            var res = new MockHttpServletResponse();
            filter.doFilter(req, res, (r, s) -> ((MockHttpServletResponse) s).setStatus(409));
            assertThat(res.getStatus()).isEqualTo(409);
        }

        var blocked = new MockHttpServletRequest("POST", "/api/v1/auth/register");
        blocked.setRequestURI("/api/v1/auth/register");
        blocked.setRemoteAddr("10.0.0.3");
        var blockedRes = new MockHttpServletResponse();
        filter.doFilter(blocked, blockedRes, (r, s) -> {});
        assertThat(blockedRes.getStatus()).isEqualTo(428);

        var loginReq = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        loginReq.setRequestURI("/api/v1/auth/login");
        loginReq.setRemoteAddr("10.0.0.3");
        var loginRes = new MockHttpServletResponse();
        filter.doFilter(loginReq, loginRes, (r, s) -> ((MockHttpServletResponse) s).setStatus(200));
        assertThat(loginRes.getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("Remove contextPath antes de verificar caminhos protegidos e preserva requestURI em instance")
    void stripsContextPathWhenMatchingAndPreservesInstance() throws Exception {
        for (int i = 0; i <= MAX_ATTEMPTS; i++) {
            var req = new MockHttpServletRequest("POST", "/ctx/api/v1/auth/login");
            req.setContextPath("/ctx");
            req.setRequestURI("/ctx/api/v1/auth/login");
            req.setRemoteAddr("10.0.0.4");
            var res = new MockHttpServletResponse();
            filter.doFilter(req, res, (r, s) -> ((MockHttpServletResponse) s).setStatus(401));
            if (i < MAX_ATTEMPTS) {
                assertThat(res.getStatus()).isEqualTo(401);
            } else {
                assertThat(res.getStatus()).isEqualTo(428);
                Map<String, Object> body = objectMapper.readValue(
                        res.getContentAsString(), new TypeReference<>() {});
                assertThat(body.get("instance")).isEqualTo("/ctx/api/v1/auth/login");
            }
        }
    }

    @Test
    @DisplayName("Contagem atômica sob concorrência permite exatamente MAX_ATTEMPTS falhas")
    void concurrentRequestsEnforceExactLimit() throws Exception {
        int totalRequests = MAX_ATTEMPTS * 2;
        ExecutorService executor = Executors.newFixedThreadPool(10);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(totalRequests);

        AtomicInteger allowed = new AtomicInteger();
        AtomicInteger blocked = new AtomicInteger();

        FilterChain failChain = (req, res) -> ((MockHttpServletResponse) res).setStatus(401);

        for (int i = 0; i < totalRequests; i++) {
            executor.submit(() -> {
                try {
                    start.await();
                    var req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
                    req.setRequestURI("/api/v1/auth/login");
                    req.setRemoteAddr("10.0.0.99");
                    var res = new MockHttpServletResponse();
                    filter.doFilter(req, res, failChain);
                    if (res.getStatus() == 401) {
                        allowed.incrementAndGet();
                    } else if (res.getStatus() == 428) {
                        blocked.incrementAndGet();
                    }
                } catch (Exception e) {
                    throw new RuntimeException(e);
                } finally {
                    done.countDown();
                }
            });
        }

        start.countDown();
        done.await();
        executor.shutdown();

        assertThat(allowed.get()).isEqualTo(MAX_ATTEMPTS);
        assertThat(blocked.get()).isEqualTo(totalRequests - MAX_ATTEMPTS);
    }

    @Test
    @DisplayName("Normaliza percent-encoding na URI para impedir bypass do rate limit em /login")
    void percentEncodedPathSharesLoginBucket() throws Exception {
        for (int i = 0; i <= MAX_ATTEMPTS; i++) {
            var req = new MockHttpServletRequest("POST", "/api/v1/auth/%6cogin");
            req.setRequestURI("/api/v1/auth/%6cogin");
            req.setRemoteAddr("10.0.0.10");
            var res = new MockHttpServletResponse();
            filter.doFilter(req, res, (r, s) -> ((MockHttpServletResponse) s).setStatus(401));
            if (i < MAX_ATTEMPTS) {
                assertThat(res.getStatus()).isEqualTo(401);
            } else {
                assertThat(res.getStatus()).isEqualTo(428);
                assertThat(res.getContentType()).startsWith("application/problem+json");
                assertThat(res.getHeader("X-Captcha-Required")).isEqualTo("true");
                assertThat(res.getHeader(HttpHeaders.RETRY_AFTER)).isNull();
                assertThat(res.getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");
            }
        }

        // Canonical path from same IP must also be challenged because both map to the same bucket
        var canonicalReq = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        canonicalReq.setRequestURI("/api/v1/auth/login");
        canonicalReq.setRemoteAddr("10.0.0.10");
        var canonicalRes = new MockHttpServletResponse();
        filter.doFilter(canonicalReq, canonicalRes, (r, s) -> ((MockHttpServletResponse) s).setStatus(401));
        assertThat(canonicalRes.getStatus()).isEqualTo(428);
    }

    @Test
    @DisplayName("Rajada concorrente de 400 em /register com latência não gera bloqueios espúrios")
    void concurrentRegister400BurstWithLatencyProducesZeroSpuriousBlocks() throws Exception {
        int totalRequests = MAX_ATTEMPTS * 2;
        ExecutorService executor = Executors.newFixedThreadPool(totalRequests);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(totalRequests);

        AtomicInteger status400 = new AtomicInteger();
        AtomicInteger statusBlocked = new AtomicInteger();
        AtomicInteger otherOrError = new AtomicInteger();

        FilterChain slowValidationFailChain = (req, res) -> {
            try {
                Thread.sleep(15);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ServletException(e);
            }
            ((MockHttpServletResponse) res).setStatus(400);
        };

        for (int i = 0; i < totalRequests; i++) {
            executor.submit(() -> {
                try {
                    start.await();
                    var req = new MockHttpServletRequest("POST", "/api/v1/auth/register");
                    req.setRequestURI("/api/v1/auth/register");
                    req.setRemoteAddr("10.0.0.20");
                    var res = new MockHttpServletResponse();
                    filter.doFilter(req, res, slowValidationFailChain);
                    if (res.getStatus() == 400) {
                        status400.incrementAndGet();
                    } else if (res.getStatus() == 428) {
                        statusBlocked.incrementAndGet();
                    } else {
                        otherOrError.incrementAndGet();
                    }
                } catch (Exception e) {
                    otherOrError.incrementAndGet();
                } finally {
                    done.countDown();
                }
            });
        }

        start.countDown();
        assertThat(done.await(10, TimeUnit.SECONDS)).isTrue();
        executor.shutdown();

        assertThat(status400.get()).isEqualTo(totalRequests);
        assertThat(statusBlocked.get()).isZero();
        assertThat(otherOrError.get()).isZero();
    }

    @Test
    @DisplayName("Exceções lançadas no chain em /register não vazam contagem no bucket")
    void downstreamExceptionsInRegisterDoNotLeakBucketCount() throws Exception {
        for (int i = 0; i < MAX_ATTEMPTS; i++) {
            var req = new MockHttpServletRequest("POST", "/api/v1/auth/register");
            req.setRequestURI("/api/v1/auth/register");
            req.setRemoteAddr("10.0.0.30");
            var res = new MockHttpServletResponse();
            boolean useServletEx = (i % 2 == 0);
            assertThatThrownBy(() -> filter.doFilter(req, res, (r, s) -> {
                ((MockHttpServletResponse) s).setStatus(500);
                if (useServletEx) {
                    throw new ServletException("downstream servlet failure");
                }
                throw new RuntimeException("downstream runtime failure");
            })).isInstanceOf(useServletEx ? ServletException.class : RuntimeException.class);
        }

        var followUpReq = new MockHttpServletRequest("POST", "/api/v1/auth/register");
        followUpReq.setRequestURI("/api/v1/auth/register");
        followUpReq.setRemoteAddr("10.0.0.30");
        var followUpRes = new MockHttpServletResponse();
        filter.doFilter(followUpReq, followUpRes, (r, s) -> ((MockHttpServletResponse) s).setStatus(201));

        assertThat(followUpRes.getStatus()).isEqualTo(201);
    }
}
