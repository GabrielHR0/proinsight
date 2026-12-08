package com.prosup.proinsight.api.handler;

import com.mongodb.MongoSocketException;
import com.mongodb.MongoTimeoutException;
import com.mongodb.MongoWriteException;
import com.mongodb.ServerAddress;
import com.mongodb.WriteError;
import jakarta.servlet.http.HttpServletRequest;
import org.bson.BsonDocument;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.core.MethodParameter;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.mongodb.UncategorizedMongoDbException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.TransactionTimedOutException;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void handleNoResourceFoundShouldReturn404ProblemJson() {
        var request = mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn("/api/v1/rota-inexistente");
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");

        var response = handler.handleNoResourceFound(
            new NoResourceFoundException(HttpMethod.GET, "/api/v1/rota-inexistente"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getHeaders().getContentType()).isNotNull();
        assertThat(response.getHeaders().getContentType().toString())
            .startsWith("application/problem+json");

        var body = (Map<?, ?>) response.getBody();
        assertThat(body.get("type")).isEqualTo("proinsight://problems/not-found");
        assertThat(body.get("title")).isEqualTo("Not Found");
        assertThat(body.get("status")).isEqualTo(404);
        assertThat(body.get("detail")).isEqualTo("Rota não encontrada: /api/v1/rota-inexistente");
        assertThat(body.get("instance")).isEqualTo("/api/v1/rota-inexistente");
    }

    @Test
    void handleAuthenticationExceptionShouldReturn401ProblemJson() {
        var request = mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn("/api/v1/auth/me");

        var response = handler.handleAuthenticationException(
                new InsufficientAuthenticationException("Not authenticated"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE)).isEqualTo("Bearer");
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(response.getHeaders().getContentType().toString())
                .startsWith("application/problem+json");
        var body = (Map<?, ?>) response.getBody();
        assertThat(body.get("type")).isEqualTo("proinsight://problems/unauthorized");
        assertThat(body.get("status")).isEqualTo(401);
        assertThat(body.get("detail")).isEqualTo("Not authenticated");
    }

    @Test
    void handleAuthenticationShouldReturn401WithHeaders() {
        var request = mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn("/api/v1/auth/login");

        var response = handler.handleAuthentication(new BadCredentialsException("Bad"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE)).isEqualTo("Bearer");
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(response.getHeaders().getContentType().toString())
                .startsWith("application/problem+json");
        var body = (Map<?, ?>) response.getBody();
        assertThat(body.get("detail")).isEqualTo("Credenciais inválidas");
    }

    @Test
    void handleInvalidRefreshTokenShouldReturn401ProblemJson() {
        var request = mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn("/api/v1/auth/refresh");

        var response = handler.handleInvalidRefreshToken(
                new InvalidRefreshTokenException("Refresh token inválido, revogado ou expirado"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE)).isEqualTo("Bearer");
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(response.getHeaders().getContentType().toString())
                .startsWith("application/problem+json");
        var body = (Map<?, ?>) response.getBody();
        assertThat(body.get("status")).isEqualTo(401);
        assertThat(body.get("detail")).isEqualTo("Refresh token inválido, revogado ou expirado");
    }

    @Test
    void handleAccessDeniedWhenAuthenticatedShouldReturn403ProblemJson() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        "api-key:test", null, List.of(new SimpleGrantedAuthority("CLIENTES_LER"))));

        var request = mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn("/api/v1/users");
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");

        var response = handler.handleAccessDenied(new AccessDeniedException("Denied"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getHeaders().getContentType().toString())
                .startsWith("application/problem+json");
        var body = (Map<?, ?>) response.getBody();
        assertThat(body.get("type")).isEqualTo("proinsight://problems/forbidden");
        assertThat(body.get("status")).isEqualTo(403);
    }

    @Test
    void handleAccessDeniedWhenUnauthenticatedShouldReturn401ProblemJson() {
        SecurityContextHolder.clearContext();
        var request = mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn("/api/v1/users");
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");

        var response = handler.handleAccessDenied(new AccessDeniedException("Denied"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE)).isEqualTo("Bearer");
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(response.getHeaders().getContentType().toString())
                .startsWith("application/problem+json");
        var body = (Map<?, ?>) response.getBody();
        assertThat(body.get("type")).isEqualTo("proinsight://problems/unauthorized");
        assertThat(body.get("status")).isEqualTo(401);
    }

    @Test
    void handleMissingServletRequestParameterShouldReturn400ProblemJson() {
        var request = mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn("/api/v1/avaliacoes/hub");

        var response = handler.handleMissingServletRequestParameter(
                new MissingServletRequestParameterException("userId", "String"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getHeaders().getContentType().toString()).startsWith("application/problem+json");
        var body = (Map<?, ?>) response.getBody();
        assertThat(body.get("type")).isEqualTo("proinsight://problems/missing-parameter");
        assertThat(body.get("status")).isEqualTo(400);
        assertThat(body.get("detail").toString()).contains("userId");
    }

    @Test
    void handleMissingRequestHeaderShouldReturn400ProblemJson() throws Exception {
        var request = mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn("/api/v1/clientes");
        MethodParameter param = new MethodParameter(Object.class.getMethod("toString"), -1);

        var response = handler.handleMissingRequestHeader(
                new MissingRequestHeaderException("X-Academia-Id", param), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getHeaders().getContentType().toString()).startsWith("application/problem+json");
        var body = (Map<?, ?>) response.getBody();
        assertThat(body.get("type")).isEqualTo("proinsight://problems/missing-header");
        assertThat(body.get("status")).isEqualTo(400);
        assertThat(body.get("detail").toString()).contains("X-Academia-Id");
    }

    @Test
    void handleHandlerMethodValidationShouldReturn400ProblemJsonWithViolations() {
        var request = mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn("/api/v1/avaliacoes/hub");

        HandlerMethodValidationException ex = mock(HandlerMethodValidationException.class);
        ParameterValidationResult paramResult = mock(ParameterValidationResult.class);
        MethodParameter param = mock(MethodParameter.class);
        MessageSourceResolvable error = mock(MessageSourceResolvable.class);
        when(param.getParameterName()).thenReturn("userId");
        when(paramResult.getMethodParameter()).thenReturn(param);
        when(error.getDefaultMessage()).thenReturn("não deve estar em branco");
        when(paramResult.getResolvableErrors()).thenReturn(List.of(error));
        when(ex.getParameterValidationResults()).thenReturn(List.of(paramResult));
        when(ex.getCrossParameterValidationResults()).thenReturn(List.of());

        var response = handler.handleHandlerMethodValidation(ex, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getHeaders().getContentType().toString()).startsWith("application/problem+json");
        var body = (Map<?, ?>) response.getBody();
        assertThat(body.get("type")).isEqualTo("proinsight://problems/validation-error");
        assertThat(body.get("status")).isEqualTo(400);
        assertThat((List<?>) body.get("violations")).hasSize(1);
    }

    @Test
    void handleMethodNotSupportedShouldReturn405WithAllowHeader() {
        var request = mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn("/api/v1/auth/login");

        var ex = new HttpRequestMethodNotSupportedException("DELETE", Set.of("POST"));
        var response = handler.handleMethodNotSupported(ex, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(response.getHeaders().getAllow()).containsExactly(HttpMethod.POST);
        assertThat(response.getHeaders().getContentType().toString()).startsWith("application/problem+json");
        var body = (Map<?, ?>) response.getBody();
        assertThat(body.get("type")).isEqualTo("proinsight://problems/method-not-allowed");
        assertThat(body.get("status")).isEqualTo(405);
    }

    @Test
    void handleServiceUnavailableShouldReturn503ForInfrastructureAndMongoTransactionFailures() {
        var request = mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn("/api/v1/auth/register");

        List<Exception> infraFailures = List.of(
                new DataAccessResourceFailureException("Mongo down"),
                new TransactionTimedOutException("Tx timed out"),
                new MongoTimeoutException("Server selection timed out"),
                new MongoSocketException("Socket failure", new ServerAddress("localhost", 27017))
        );

        for (Exception ex : infraFailures) {
            var response = handler.handleServiceUnavailable(ex, request);
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
            assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("5");
            assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
            assertThat(response.getHeaders().getContentType().toString()).startsWith("application/problem+json");
            var body = (Map<?, ?>) response.getBody();
            assertThat(body.get("type")).isEqualTo("proinsight://problems/service-unavailable");
            assertThat(body.get("status")).isEqualTo(503);
        }

        var wrappedTx = new TransactionSystemException(
                "Could not commit Mongo transaction",
                new MongoTimeoutException("Write timed out"));
        var txResponse = handler.handleTransactionException(wrappedTx, request);
        assertThat(txResponse.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(txResponse.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("5");
        assertThat(txResponse.getHeaders().getCacheControl()).isEqualTo("no-store");

        var nonInfraTx = new TransactionSystemException("Generic tx error", new IllegalStateException("bug"));
        var genericResponse = handler.handleTransactionException(nonInfraTx, request);
        assertThat(genericResponse.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    }

    @Test
    void handleMongoDataAccessExceptionShouldReturn503OnlyForInfrastructureFailures() {
        var request = mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn("/api/v1/auth/register");

        var uncategorizedWithInfraCause = new UncategorizedMongoDbException(
                "Uncategorized Mongo failure",
                new MongoTimeoutException("Cluster timed out"));
        var infraResponse = handler.handleMongoDataAccessException(uncategorizedWithInfraCause, request);
        assertThat(infraResponse.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(infraResponse.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("5");
        assertThat(infraResponse.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(infraResponse.getHeaders().getContentType().toString())
                .startsWith("application/problem+json");
        var infraBody = (Map<?, ?>) infraResponse.getBody();
        assertThat(infraBody.get("type")).isEqualTo("proinsight://problems/service-unavailable");
        assertThat(infraBody.get("status")).isEqualTo(503);

        var queryTimeout = new QueryTimeoutException("Mongo operation exceeded socket timeout");
        var timeoutResponse = handler.handleMongoDataAccessException(queryTimeout, request);
        assertThat(timeoutResponse.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(timeoutResponse.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("5");
        assertThat(timeoutResponse.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(timeoutResponse.getHeaders().getContentType().toString())
                .startsWith("application/problem+json");

        var nonInfraUncategorized = new UncategorizedMongoDbException(
                "Unexpected driver mapping issue",
                new IllegalArgumentException("bad argument"));
        var nonInfraResponse = handler.handleMongoDataAccessException(nonInfraUncategorized, request);
        assertThat(nonInfraResponse.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    }

    @Test
    void handleRateLimitAndLockedShouldReturn429WithRetryAfterAndNoStoreHeaders() {
        var request = mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn("/api/v1/auth/login");
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");

        var rateLimitResponse = handler.handleRateLimit(
                new RateLimitExceededException("Rate limit exceeded"), request);
        assertThat(rateLimitResponse.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(rateLimitResponse.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("60");
        assertThat(rateLimitResponse.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(rateLimitResponse.getHeaders().getContentType().toString())
                .startsWith("application/problem+json");
        var rateLimitBody = (Map<?, ?>) rateLimitResponse.getBody();
        assertThat(rateLimitBody.get("type")).isEqualTo("proinsight://problems/too-many-requests");
        assertThat(rateLimitBody.get("status")).isEqualTo(429);

        var lockedResponse = handler.handleLocked(new LockedException("Conta bloqueada"), request);
        assertThat(lockedResponse.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(lockedResponse.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("60");
        assertThat(lockedResponse.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(lockedResponse.getHeaders().getContentType().toString())
                .startsWith("application/problem+json");
        var lockedBody = (Map<?, ?>) lockedResponse.getBody();
        assertThat(lockedBody.get("type")).isEqualTo("proinsight://problems/locked");
        assertThat(lockedBody.get("status")).isEqualTo(429);
        assertThat(lockedBody.get("detail")).isEqualTo("Conta bloqueada");
    }

    @Test
    void handleCaptchaRequiredShouldReturn428WithCaptchaHeadersAndNoRetryAfter() {
        var request = mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn("/api/v1/auth/login");
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");

        var response = handler.handleCaptchaRequired(
                new CaptchaRequiredException("Muitas tentativas. Resolva o captcha para continuar."), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.PRECONDITION_REQUIRED);
        assertThat(response.getHeaders().getFirst("X-Captcha-Required")).isEqualTo("true");
        assertThat(response.getHeaders().getFirst("X-Captcha-Header")).isEqualTo("X-Captcha-Token");
        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isNull();
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(response.getHeaders().getContentType().toString())
                .startsWith("application/problem+json");

        var body = (Map<?, ?>) response.getBody();
        assertThat(body.get("type")).isEqualTo("proinsight://problems/captcha-required");
        assertThat(body.get("title")).isEqualTo("Captcha Required");
        assertThat(body.get("status")).isEqualTo(428);
        assertThat(body.get("instance")).isEqualTo("/api/v1/auth/login");
        assertThat(body.get("captchaRequired")).isEqualTo(true);
        assertThat(body.get("captchaHeader")).isEqualTo("X-Captcha-Token");
    }

    @Test
    void handleDuplicateKeyAndMongo11000ShouldReturn409GenericProblemJson() {
        var request = mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn("/api/v1/auth/register");

        var dupEx = new DuplicateKeyException("E11000 duplicate key error collection: users index: cpf_1");
        var dupResponse = handler.handleDataIntegrity(dupEx, request);
        assertThat(dupResponse.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(dupResponse.getHeaders().getContentType().toString()).startsWith("application/problem+json");
        var dupBody = (Map<?, ?>) dupResponse.getBody();
        assertThat(dupBody.get("type")).isEqualTo("proinsight://problems/data-integrity");
        assertThat(dupBody.get("status")).isEqualTo(409);
        assertThat(dupBody.get("detail").toString()).doesNotContain("cpf", "email", "users", "E11000");

        var writeEx = new MongoWriteException(
                new WriteError(11000, "E11000 duplicate key error", new BsonDocument()),
                new ServerAddress("localhost", 27017));
        var writeResponse = handler.handleMongoWriteException(writeEx, request);
        assertThat(writeResponse.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(((Map<?, ?>) writeResponse.getBody()).get("detail")).isEqualTo(dupBody.get("detail"));

        var wrappedTx = new TransactionSystemException("tx conflict", writeEx);
        var txResponse = handler.handleTransactionException(wrappedTx, request);
        assertThat(txResponse.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(((Map<?, ?>) txResponse.getBody()).get("detail")).isEqualTo(dupBody.get("detail"));

        var wrappedMongo = new UncategorizedMongoDbException("uncategorized dup", writeEx);
        var mongoResponse = handler.handleMongoDataAccessException(wrappedMongo, request);
        assertThat(mongoResponse.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(((Map<?, ?>) mongoResponse.getBody()).get("detail")).isEqualTo(dupBody.get("detail"));
    }

    @Test
    void handleHttpMediaTypeNotAcceptableShouldReturn406ProblemJson() {
        var request = mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn("/actuator/prometheus");

        var response = handler.handleHttpMediaTypeNotAcceptable(
                new HttpMediaTypeNotAcceptableException("No acceptable representation"), request);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_ACCEPTABLE);
        assertThat(response.getHeaders().getContentType().toString()).startsWith("application/problem+json");
        var body = (Map<?, ?>) response.getBody();
        assertThat(body.get("type")).isEqualTo("proinsight://problems/not-acceptable");
        assertThat(body.get("status")).isEqualTo(406);
    }
}
