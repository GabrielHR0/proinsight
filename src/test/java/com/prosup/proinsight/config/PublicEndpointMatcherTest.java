package com.prosup.proinsight.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class PublicEndpointMatcherTest {

    @Test
    @DisplayName("Decodifica percent-encoding e remove matrix parameters antes de casar endpoints públicos")
    void decodesPercentEncodingAndStripsSemicolonParams() {
        var encodedLogin = new MockHttpServletRequest("POST", "/api/v1/auth/%6cogin");
        encodedLogin.setRequestURI("/api/v1/auth/%6cogin");
        assertThat(PublicEndpointMatcher.extractPath(encodedLogin)).isEqualTo("/api/v1/auth/login");
        assertThat(PublicEndpointMatcher.isAuthPermitAll(encodedLogin)).isTrue();

        var encodedRegisterWithMatrix = new MockHttpServletRequest("POST", "/api/v1/auth/%72egister;jsessionid=123");
        encodedRegisterWithMatrix.setRequestURI("/api/v1/auth/%72egister;jsessionid=123");
        assertThat(PublicEndpointMatcher.extractPath(encodedRegisterWithMatrix)).isEqualTo("/api/v1/auth/register");
        assertThat(PublicEndpointMatcher.isAuthPermitAll(encodedRegisterWithMatrix)).isTrue();
    }

    @Test
    @DisplayName("Remove contextPath antes da normalização e rejeita rotas protegidas")
    void stripsContextPathAndHandlesProtectedRoutes() {
        var req = new MockHttpServletRequest("POST", "/ctx/api/v1/auth/%6cogin");
        req.setContextPath("/ctx");
        req.setRequestURI("/ctx/api/v1/auth/%6cogin");
        assertThat(PublicEndpointMatcher.extractPath(req)).isEqualTo("/api/v1/auth/login");
        assertThat(PublicEndpointMatcher.isAuthPermitAll(req)).isTrue();

        var protectedReq = new MockHttpServletRequest("GET", "/ctx/api/v1/users");
        protectedReq.setContextPath("/ctx");
        protectedReq.setRequestURI("/ctx/api/v1/users");
        assertThat(PublicEndpointMatcher.extractPath(protectedReq)).isEqualTo("/api/v1/users");
        assertThat(PublicEndpointMatcher.isAuthPermitAll(protectedReq)).isFalse();
        assertThat(PublicEndpointMatcher.isCatalogOrHealthPermitAll(protectedReq)).isFalse();
    }

    @Test
    @DisplayName("Permite GET publico apenas para verificacao de laudo")
    void allowsOnlyGetForLaudoVerification() {
        var verification = new MockHttpServletRequest("GET", "/api/v1/laudos/verificacao/codigo-123");
        assertThat(PublicEndpointMatcher.isCatalogOrHealthPermitAll(verification)).isTrue();

        var post = new MockHttpServletRequest("POST", "/api/v1/laudos/verificacao/codigo-123");
        assertThat(PublicEndpointMatcher.isCatalogOrHealthPermitAll(post)).isFalse();

        var pdf = new MockHttpServletRequest("GET", "/api/v1/laudos/av-1/pdf");
        assertThat(PublicEndpointMatcher.isCatalogOrHealthPermitAll(pdf)).isFalse();
    }
}
