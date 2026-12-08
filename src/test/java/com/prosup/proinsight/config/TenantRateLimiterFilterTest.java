package com.prosup.proinsight.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class TenantRateLimiterFilterTest {

    private TenantRateLimiterFilter filter;

    @BeforeEach
    void setUp() {
        filter = new TenantRateLimiterFilter(3, true);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("Permite requisições dentro do limite configurado")
    void permiteRequisicoesDentroDoLimite() throws ServletException, IOException {
        TenantContext.setAcademiaId("acad-1");
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/clientes");
        MockHttpServletResponse res1 = new MockHttpServletResponse();
        MockHttpServletResponse res2 = new MockHttpServletResponse();

        filter.doFilter(req, res1, (request, response) -> {});
        filter.doFilter(req, res2, (request, response) -> {});

        assertThat(res1.getStatus()).isEqualTo(200);
        assertThat(res1.getHeader("X-RateLimit-Remaining")).isEqualTo("2");
        assertThat(res2.getStatus()).isEqualTo(200);
        assertThat(res2.getHeader("X-RateLimit-Remaining")).isEqualTo("1");
    }

    @Test
    @DisplayName("Bloqueia com 429 Too Many Requests quando limite é excedido")
    void bloqueiaCom429QuandoExcedeLimite() throws ServletException, IOException {
        TenantContext.setAcademiaId("acad-1");
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/clientes");

        for (int i = 0; i < 3; i++) {
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(req, res, (request, response) -> {});
            assertThat(res.getStatus()).isEqualTo(200);
        }

        MockHttpServletResponse resBloqueado = new MockHttpServletResponse();
        filter.doFilter(req, resBloqueado, (request, response) -> {});

        assertThat(resBloqueado.getStatus()).isEqualTo(429);
        assertThat(resBloqueado.getContentType()).startsWith("application/problem+json");
        assertThat(resBloqueado.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("60");
        assertThat(resBloqueado.getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");
        assertThat(resBloqueado.getContentAsString())
                .contains("\"type\":\"proinsight://problems/too-many-requests\"")
                .contains("\"status\":429")
                .contains("Limite de requisições da academia atingido");
    }

    @Test
    @DisplayName("Isola cotas entre diferentes tenants")
    void isolaCotasEntreTenants() throws ServletException, IOException {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/clientes");

        TenantContext.setAcademiaId("acad-1");
        for (int i = 0; i < 3; i++) {
            filter.doFilter(req, new MockHttpServletResponse(), (request, response) -> {});
        }

        MockHttpServletResponse resAcad1 = new MockHttpServletResponse();
        filter.doFilter(req, resAcad1, (request, response) -> {});
        assertThat(resAcad1.getStatus()).isEqualTo(429);

        // acad-2 deve continuar livre
        TenantContext.setAcademiaId("acad-2");
        MockHttpServletResponse resAcad2 = new MockHttpServletResponse();
        filter.doFilter(req, resAcad2, (request, response) -> {});
        assertThat(resAcad2.getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("Conta de forma atômica e thread-safe sob concorrência")
    void contagemAtomicaSobConcorrencia() throws Exception {
        TenantRateLimiterFilter filterConcorrente = new TenantRateLimiterFilter(10, true);
        TenantContext.setAcademiaId("acad-concorrente");

        int totalRequests = 20;
        ExecutorService executor = Executors.newFixedThreadPool(10);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(totalRequests);

        AtomicInteger sucessos = new AtomicInteger(0);
        AtomicInteger bloqueados = new AtomicInteger(0);

        for (int i = 0; i < totalRequests; i++) {
            executor.submit(() -> {
                try {
                    startLatch.await();
                    TenantContext.setAcademiaId("acad-concorrente");
                    MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/clientes");
                    MockHttpServletResponse res = new MockHttpServletResponse();
                    filterConcorrente.doFilter(req, res, (request, response) -> {});
                    if (res.getStatus() == 200) {
                        sucessos.incrementAndGet();
                    } else if (res.getStatus() == 429) {
                        bloqueados.incrementAndGet();
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        startLatch.countDown();
        doneLatch.await();
        executor.shutdown();

        assertThat(sucessos.get()).isEqualTo(10);
        assertThat(bloqueados.get()).isEqualTo(10);
    }

    @Test
    @DisplayName("Ignora rotas de autenticação liberadas mesmo com contextPath")
    void ignoraRotasDeAutenticacao() throws ServletException, IOException {
        TenantContext.setAcademiaId("acad-1");
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/ctx/api/v1/auth/login");
        req.setContextPath("/ctx");
        req.setRequestURI("/ctx/api/v1/auth/login");

        for (int i = 0; i < 5; i++) {
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(req, res, (request, response) -> {});
            assertThat(res.getStatus()).isEqualTo(200);
        }
    }
}
