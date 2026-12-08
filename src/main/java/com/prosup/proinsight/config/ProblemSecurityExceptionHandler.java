package com.prosup.proinsight.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@Component
public class ProblemSecurityExceptionHandler implements AuthenticationEntryPoint, AccessDeniedHandler {

    private final ObjectMapper objectMapper;

    public ProblemSecurityExceptionHandler(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public void commence(HttpServletRequest request,
                         HttpServletResponse response,
                         AuthenticationException authException) throws IOException {
        String detail = (authException instanceof BadCredentialsException
                && authException.getMessage() != null
                && !authException.getMessage().isBlank())
                ? authException.getMessage()
                : "Autenticação necessária.";

        response.setHeader("WWW-Authenticate", "Bearer");
        writeProblem(request, response,
                "proinsight://problems/unauthorized",
                "Unauthorized",
                HttpStatus.UNAUTHORIZED.value(),
                detail);
    }

    @Override
    public void handle(HttpServletRequest request,
                       HttpServletResponse response,
                       AccessDeniedException accessDeniedException) throws IOException {
        writeProblem(request, response,
                "proinsight://problems/forbidden",
                "Forbidden",
                HttpStatus.FORBIDDEN.value(),
                "Acesso negado. Você não tem permissão para executar esta operação.");
    }

    void writeServiceUnavailable(HttpServletRequest request,
                                 HttpServletResponse response,
                                 String detail) throws IOException {
        response.setHeader("Retry-After", "5");
        writeProblem(request, response,
                "proinsight://problems/service-unavailable",
                "Service Unavailable",
                HttpStatus.SERVICE_UNAVAILABLE.value(),
                detail);
    }

    void writeTooManyRequests(HttpServletRequest request,
                              HttpServletResponse response,
                              String detail,
                              int retryAfterSeconds) throws IOException {
        response.setHeader("Retry-After", String.valueOf(retryAfterSeconds));
        writeProblem(request, response,
                "proinsight://problems/too-many-requests",
                "Too Many Requests",
                HttpStatus.TOO_MANY_REQUESTS.value(),
                detail);
    }

    private void writeProblem(HttpServletRequest request,
                              HttpServletResponse response,
                              String type,
                              String title,
                              int status,
                              String detail) throws IOException {
        writeProblem(objectMapper, request, response, type, title, status, detail);
    }

    static void writeProblem(ObjectMapper objectMapper,
                             HttpServletRequest request,
                             HttpServletResponse response,
                             String type,
                             String title,
                             int status,
                             String detail) throws IOException {
        response.setStatus(status);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", type);
        body.put("title", title);
        body.put("status", status);
        body.put("detail", detail);
        body.put("instance", request.getRequestURI());
        body.put("timestamp", Instant.now().toString());

        objectMapper.writeValue(response.getWriter(), body);
    }
}
