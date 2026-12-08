package com.prosup.proinsight.config;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.InsufficientAuthenticationException;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ProblemSecurityExceptionHandlerTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ProblemSecurityExceptionHandler handler = new ProblemSecurityExceptionHandler(objectMapper);

    @Test
    void commenceShouldWrite401WithBearerAndNoStoreHeaders() throws Exception {
        var request = new MockHttpServletRequest("GET", "/api/v1/clientes");
        var response = new MockHttpServletResponse();

        handler.commence(request, response, new InsufficientAuthenticationException("anon"));

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getHeader(HttpHeaders.WWW_AUTHENTICATE)).isEqualTo("Bearer");
        assertThat(response.getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");
        assertThat(response.getContentType()).startsWith("application/problem+json");

        Map<String, Object> body = objectMapper.readValue(response.getContentAsString(), new TypeReference<>() {});
        assertThat(body)
                .containsEntry("type", "proinsight://problems/unauthorized")
                .containsEntry("title", "Unauthorized")
                .containsEntry("status", 401)
                .containsEntry("detail", "Autenticação necessária.")
                .containsEntry("instance", "/api/v1/clientes");
        assertThat(body.get("timestamp")).isNotNull();
    }

    @Test
    void commenceShouldPreserveBadCredentialsMessage() throws Exception {
        var request = new MockHttpServletRequest("GET", "/api/v1/clientes");
        var response = new MockHttpServletResponse();

        handler.commence(request, response, new BadCredentialsException("Token JWT revogado após alteração de segurança."));

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");
        Map<String, Object> body = objectMapper.readValue(response.getContentAsString(), new TypeReference<>() {});
        assertThat(body.get("detail")).isEqualTo("Token JWT revogado após alteração de segurança.");
    }

    @Test
    void handleShouldWrite403WithNoStoreHeader() throws Exception {
        var request = new MockHttpServletRequest("GET", "/api/v1/admin/users");
        var response = new MockHttpServletResponse();

        handler.handle(request, response, new AccessDeniedException("Denied"));

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");
        assertThat(response.getContentType()).startsWith("application/problem+json");

        Map<String, Object> body = objectMapper.readValue(response.getContentAsString(), new TypeReference<>() {});
        assertThat(body)
                .containsEntry("type", "proinsight://problems/forbidden")
                .containsEntry("title", "Forbidden")
                .containsEntry("status", 403)
                .containsEntry("instance", "/api/v1/admin/users");
    }

    @Test
    void writeServiceUnavailableShouldWrite503WithRetryAfterAndNoStore() throws Exception {
        var request = new MockHttpServletRequest("GET", "/api/v1/clientes");
        var response = new MockHttpServletResponse();

        handler.writeServiceUnavailable(request, response, "Serviço temporariamente indisponível.");

        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(response.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("5");
        assertThat(response.getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");
        assertThat(response.getContentType()).startsWith("application/problem+json");

        Map<String, Object> body = objectMapper.readValue(response.getContentAsString(), new TypeReference<>() {});
        assertThat(body)
                .containsEntry("type", "proinsight://problems/service-unavailable")
                .containsEntry("title", "Service Unavailable")
                .containsEntry("status", 503)
                .containsEntry("detail", "Serviço temporariamente indisponível.");
    }

    @Test
    void writeTooManyRequestsShouldWrite429WithRetryAfterAndNoStore() throws Exception {
        var request = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        var response = new MockHttpServletResponse();

        handler.writeTooManyRequests(request, response, "Muitas tentativas.", 60);

        assertThat(response.getStatus()).isEqualTo(429);
        assertThat(response.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("60");
        assertThat(response.getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");
        assertThat(response.getContentType()).startsWith("application/problem+json");

        Map<String, Object> body = objectMapper.readValue(response.getContentAsString(), new TypeReference<>() {});
        assertThat(body)
                .containsEntry("type", "proinsight://problems/too-many-requests")
                .containsEntry("title", "Too Many Requests")
                .containsEntry("status", 429)
                .containsEntry("detail", "Muitas tentativas.");
    }
}
