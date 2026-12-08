package com.prosup.proinsight.api.handler;

import com.mongodb.MongoBulkWriteException;
import com.mongodb.MongoExecutionTimeoutException;
import com.mongodb.MongoSocketException;
import com.mongodb.MongoTimeoutException;
import com.mongodb.MongoWriteConcernException;
import com.mongodb.MongoWriteException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.mongodb.UncategorizedMongoDbException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.TransactionTimedOutException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.time.Instant;
import java.util.*;

@ControllerAdvice
public class GlobalExceptionHandler {

    private static final MediaType PROBLEM_JSON = MediaType.parseMediaType("application/problem+json");
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @org.springframework.beans.factory.annotation.Value("${app.captcha.header:X-Captcha-Token}")
    private String captchaHeader = "X-Captcha-Token";

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Object> handleValidationErrors(MethodArgumentNotValidException ex, HttpServletRequest request) {
        List<Map<String, String>> violations = new ArrayList<>();
        ex.getBindingResult().getFieldErrors().forEach(fe -> {
            Map<String, String> v = new HashMap<>();
            v.put("field", fe.getField());
            v.put("message", fe.getDefaultMessage());
            violations.add(v);
        });

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", "proinsight://problems/validation-error");
        body.put("title", "Validation Failed");
        body.put("status", HttpStatus.BAD_REQUEST.value());
        body.put("detail", "Um ou mais campos estão inválidos. Veja 'violations' para detalhes.");
        body.put("instance", request.getRequestURI());
        body.put("timestamp", Instant.now().toString());
        body.put("violations", violations);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(PROBLEM_JSON);
        return new ResponseEntity<>(body, headers, HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<Object> handleConstraintViolation(ConstraintViolationException ex, HttpServletRequest request) {
        List<Map<String, String>> violations = new ArrayList<>();
        for (ConstraintViolation<?> cv : ex.getConstraintViolations()) {
            Map<String, String> v = new HashMap<>();
            String path = cv.getPropertyPath() != null ? cv.getPropertyPath().toString() : "";
            v.put("field", path);
            v.put("message", cv.getMessage());
            violations.add(v);
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", "proinsight://problems/constraint-violation");
        body.put("title", "Constraint Violation");
        body.put("status", HttpStatus.BAD_REQUEST.value());
        body.put("detail", "Validation constraint violated");
        body.put("instance", request.getRequestURI());
        body.put("timestamp", Instant.now().toString());
        body.put("violations", violations);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(PROBLEM_JSON);
        return new ResponseEntity<>(body, headers, HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Object> handleDataIntegrity(DataIntegrityViolationException ex, HttpServletRequest request) {
        log.warn("Data integrity violation at URI: {}", request.getRequestURI());
        return buildConflictResponse(request);
    }

    @ExceptionHandler(MongoWriteException.class)
    public ResponseEntity<Object> handleMongoWriteException(MongoWriteException ex, HttpServletRequest request) {
        if (ex.getError() != null && ex.getError().getCode() == 11000) {
            log.warn("Duplicate key write exception at URI: {}", request.getRequestURI());
            return buildConflictResponse(request);
        }
        return handleGeneric(ex, request);
    }

    private ResponseEntity<Object> buildConflictResponse(HttpServletRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", "proinsight://problems/data-integrity");
        body.put("title", "Data integrity violation");
        body.put("status", HttpStatus.CONFLICT.value());
        body.put("detail", "Conflito ao salvar dados. Verifique se já existe um registro com os mesmos dados.");
        body.put("instance", request.getRequestURI());
        body.put("timestamp", Instant.now().toString());

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(PROBLEM_JSON);
        return new ResponseEntity<>(body, headers, HttpStatus.CONFLICT);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Object> handleIllegalArgument(IllegalArgumentException ex, HttpServletRequest request) {
        log.warn("Bad request [{}]: URI={}, detalhe={}",
                request.getRemoteAddr(), request.getRequestURI(), ex.getMessage());

        String detail = ex.getMessage() != null && !ex.getMessage().isBlank()
                ? ex.getMessage()
                : "Requisição inválida.";

        Map<String, Object> body = construirErroRFC7807(
            "proinsight://problems/bad-request",
            "Bad Request",
            HttpStatus.BAD_REQUEST.value(),
            detail,
            request.getRequestURI()
        );

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(PROBLEM_JSON);
        return new ResponseEntity<>(body, headers, HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<Object> handleNotFound(NoSuchElementException ex, HttpServletRequest request) {
        log.warn("Recurso não encontrado [{}]: URI={}, detalhe={}",
                request.getRemoteAddr(), request.getRequestURI(), ex.getMessage());

        Map<String, Object> body = construirErroRFC7807(
            "proinsight://problems/not-found",
            "Not Found",
            HttpStatus.NOT_FOUND.value(),
            ex.getMessage() != null && !ex.getMessage().isBlank()
                ? ex.getMessage()
                : "Recurso não encontrado.",
            request.getRequestURI()
        );

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(PROBLEM_JSON);
        return new ResponseEntity<>(body, headers, HttpStatus.NOT_FOUND);
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Object> handleIllegalState(IllegalStateException ex, HttpServletRequest request) {
        log.warn("Estado inválido [{}]: URI={}, detalhe={}",
                request.getRemoteAddr(), request.getRequestURI(), ex.getMessage());

        Map<String, Object> body = construirErroRFC7807(
            "proinsight://problems/unprocessable-entity",
            "Unprocessable Entity",
            HttpStatus.UNPROCESSABLE_ENTITY.value(),
            ex.getMessage() != null && !ex.getMessage().isBlank()
                ? ex.getMessage()
                : "Não foi possível concluir a operação.",
            request.getRequestURI()
        );

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(PROBLEM_JSON);
        return new ResponseEntity<>(body, headers, HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @ExceptionHandler(AvaliacaoFuncionalException.class)
    public ResponseEntity<Object> handleAvaliacaoFuncional(AvaliacaoFuncionalException ex, HttpServletRequest request) {
        log.warn("Erro na avaliação funcional [{}]: URI={}, status={}, detalhe={}",
                request.getRemoteAddr(), request.getRequestURI(), ex.getStatus(), ex.getMessage());

        String type = ex.getStatus() == HttpStatus.UNPROCESSABLE_ENTITY
                ? "proinsight://problems/unprocessable-entity"
                : "proinsight://problems/validation-error";
        String title = ex.getStatus() == HttpStatus.UNPROCESSABLE_ENTITY
                ? "Unprocessable Entity"
                : "Validation Failed";

        Map<String, Object> body = construirErroRFC7807(
                type,
                title,
                ex.getStatus().value(),
                ex.getMessage() != null && !ex.getMessage().isBlank()
                        ? ex.getMessage()
                        : "Falha na validação ou classificação da avaliação funcional.",
                request.getRequestURI()
        );
        if (ex.getViolations() != null && !ex.getViolations().isEmpty()) {
            body.put("violations", ex.getViolations());
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(PROBLEM_JSON);
        return new ResponseEntity<>(body, headers, ex.getStatus());
    }

    @ExceptionHandler(CaptchaRequiredException.class)
    public ResponseEntity<Object> handleCaptchaRequired(CaptchaRequiredException ex,
                                                        HttpServletRequest request) {
        log.warn("Captcha exigido: URI={}, IP={}", request.getRequestURI(), request.getRemoteAddr());

        Map<String, Object> body = construirErroRFC7807(
            "proinsight://problems/captcha-required",
            "Captcha Required",
            HttpStatus.PRECONDITION_REQUIRED.value(),
            ex.getMessage() != null && !ex.getMessage().isBlank()
                ? ex.getMessage()
                : "Resolva o captcha para continuar.",
            request.getRequestURI()
        );
        body.put("captchaRequired", true);
        body.put("captchaHeader", captchaHeader);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(PROBLEM_JSON);
        headers.set("X-Captcha-Required", "true");
        headers.set("X-Captcha-Header", captchaHeader);
        headers.setCacheControl("no-store");
        return new ResponseEntity<>(body, headers, HttpStatus.PRECONDITION_REQUIRED);
    }

    @ExceptionHandler(RateLimitExceededException.class)
    public ResponseEntity<Object> handleRateLimit(RateLimitExceededException ex, HttpServletRequest request) {
        log.warn("Rate limit excedido: URI={}, IP={}", request.getRequestURI(), request.getRemoteAddr());

        Map<String, Object> body = construirErroRFC7807(
            "proinsight://problems/too-many-requests",
            "Too Many Requests",
            HttpStatus.TOO_MANY_REQUESTS.value(),
            "Muitas tentativas. Tente novamente em 1 minuto.",
            request.getRequestURI()
        );

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(PROBLEM_JSON);
        headers.set(HttpHeaders.RETRY_AFTER, "60");
        headers.setCacheControl("no-store");
        return new ResponseEntity<>(body, headers, HttpStatus.TOO_MANY_REQUESTS);
    }

    @ExceptionHandler({BadCredentialsException.class, UsernameNotFoundException.class})
    public ResponseEntity<Object> handleAuthentication(Exception ex, HttpServletRequest request) {
        Map<String, Object> body = construirErroRFC7807(
            "proinsight://problems/unauthorized",
            "Unauthorized",
            HttpStatus.UNAUTHORIZED.value(),
            "Credenciais inválidas",
            request.getRequestURI()
        );

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(PROBLEM_JSON);
        headers.set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        headers.setCacheControl("no-store");
        return new ResponseEntity<>(body, headers, HttpStatus.UNAUTHORIZED);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Object> handleAccessDenied(AccessDeniedException ex, HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()
                || auth instanceof AnonymousAuthenticationToken
                || "anonymousUser".equals(auth.getPrincipal())) {
            log.warn("[401] Acesso não autenticado: URI={}, IP={}, motivo={}",
                    request.getRequestURI(), request.getRemoteAddr(), ex.getMessage());

            Map<String, Object> body = construirErroRFC7807(
                "proinsight://problems/unauthorized",
                "Unauthorized",
                HttpStatus.UNAUTHORIZED.value(),
                "Autenticação necessária.",
                request.getRequestURI()
            );

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(PROBLEM_JSON);
            headers.set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            headers.setCacheControl("no-store");
            return new ResponseEntity<>(body, headers, HttpStatus.UNAUTHORIZED);
        }

        String userInfo;
        Collection<String> authorities = auth.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority).toList();
        if (auth.getPrincipal() instanceof com.prosup.proinsight.domain.model.CustomUserDetails cud) {
            userInfo = "userId=" + cud.getUser().getId() + ", email=" + cud.getUser().getEmail();
        } else {
            userInfo = auth.getName();
        }
        log.warn("[403] Acesso negado: URI={}, IP={}, user={}, authorities={}, motivo={}",
                request.getRequestURI(), request.getRemoteAddr(), userInfo, authorities, ex.getMessage());

        Map<String, Object> body = construirErroRFC7807(
            "proinsight://problems/forbidden",
            "Forbidden",
            HttpStatus.FORBIDDEN.value(),
            "Acesso negado. Você não tem permissão para executar esta operação.",
            request.getRequestURI()
        );

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(PROBLEM_JSON);
        return new ResponseEntity<>(body, headers, HttpStatus.FORBIDDEN);
    }

    @ExceptionHandler(InvalidRefreshTokenException.class)
    public ResponseEntity<Object> handleInvalidRefreshToken(InvalidRefreshTokenException ex, HttpServletRequest request) {
        String detail = ex.getMessage() != null && !ex.getMessage().isBlank()
                ? ex.getMessage()
                : "Refresh token inválido, revogado ou expirado";

        Map<String, Object> body = construirErroRFC7807(
            "proinsight://problems/unauthorized",
            "Unauthorized",
            HttpStatus.UNAUTHORIZED.value(),
            detail,
            request.getRequestURI()
        );

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(PROBLEM_JSON);
        headers.set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        headers.setCacheControl("no-store");
        return new ResponseEntity<>(body, headers, HttpStatus.UNAUTHORIZED);
    }

    @ExceptionHandler(LockedException.class)
    public ResponseEntity<Object> handleLocked(LockedException ex, HttpServletRequest request) {
        Map<String, Object> body = construirErroRFC7807(
            "proinsight://problems/locked",
            "Account Locked",
            HttpStatus.TOO_MANY_REQUESTS.value(),
            ex.getMessage(),
            request.getRequestURI()
        );

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(PROBLEM_JSON);
        headers.set(HttpHeaders.RETRY_AFTER, "60");
        headers.setCacheControl("no-store");
        return new ResponseEntity<>(body, headers, HttpStatus.TOO_MANY_REQUESTS);
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<Object> handleAuthenticationException(AuthenticationException ex, HttpServletRequest request) {
        String detail = (ex instanceof InsufficientAuthenticationException
                && ex.getMessage() != null
                && !ex.getMessage().isBlank())
                ? ex.getMessage()
                : "Autenticação falhou";

        Map<String, Object> body = construirErroRFC7807(
            "proinsight://problems/unauthorized",
            "Unauthorized",
            HttpStatus.UNAUTHORIZED.value(),
            detail,
            request.getRequestURI()
        );

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(PROBLEM_JSON);
        headers.set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        headers.setCacheControl("no-store");
        return new ResponseEntity<>(body, headers, HttpStatus.UNAUTHORIZED);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex, HttpServletRequest request) {
        Map<String, Object> body = construirErroRFC7807(
            "proinsight://problems/malformed-json",
            "Malformed JSON",
            HttpStatus.BAD_REQUEST.value(),
            "Corpo da requisição inválido. Verifique o formato JSON.",
            request.getRequestURI()
        );

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(PROBLEM_JSON);
        return new ResponseEntity<>(body, headers, HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<Object> handleHttpMediaTypeNotSupported(HttpMediaTypeNotSupportedException ex, HttpServletRequest request) {
        Map<String, Object> body = construirErroRFC7807(
            "proinsight://problems/unsupported-media-type",
            "Unsupported Media Type",
            HttpStatus.UNSUPPORTED_MEDIA_TYPE.value(),
            "Tipo de mídia não suportado. Use application/json.",
            request.getRequestURI()
        );

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(PROBLEM_JSON);
        return new ResponseEntity<>(body, headers, HttpStatus.UNSUPPORTED_MEDIA_TYPE);
    }

    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<Object> handleHttpMediaTypeNotAcceptable(HttpMediaTypeNotAcceptableException ex, HttpServletRequest request) {
        Map<String, Object> body = construirErroRFC7807(
            "proinsight://problems/not-acceptable",
            "Not Acceptable",
            HttpStatus.NOT_ACCEPTABLE.value(),
            "Formato de resposta solicitado (Accept) não é suportado por este endpoint.",
            request.getRequestURI()
        );

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(PROBLEM_JSON);
        return new ResponseEntity<>(body, headers, HttpStatus.NOT_ACCEPTABLE);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Object> handleMethodArgumentTypeMismatch(MethodArgumentTypeMismatchException ex, HttpServletRequest request) {
        Map<String, Object> body = construirErroRFC7807(
            "proinsight://problems/type-mismatch",
            "Type Mismatch",
            HttpStatus.BAD_REQUEST.value(),
            "Parâmetro com valor inválido",
            request.getRequestURI()
        );

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(PROBLEM_JSON);
        return new ResponseEntity<>(body, headers, HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Object> handleNoResourceFound(NoResourceFoundException ex, HttpServletRequest request) {
        log.warn("Rota inexistente [{}]: URI={}, detalhe={}",
                request.getRemoteAddr(), request.getRequestURI(), ex.getMessage());

        Map<String, Object> body = construirErroRFC7807(
            "proinsight://problems/not-found",
            "Not Found",
            HttpStatus.NOT_FOUND.value(),
            "Rota não encontrada: " + request.getRequestURI(),
            request.getRequestURI()
        );

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(PROBLEM_JSON);
        return new ResponseEntity<>(body, headers, HttpStatus.NOT_FOUND);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<Object> handleMissingServletRequestParameter(
            MissingServletRequestParameterException ex,
            HttpServletRequest request) {
        Map<String, Object> body = construirErroRFC7807(
            "proinsight://problems/missing-parameter",
            "Missing Request Parameter",
            HttpStatus.BAD_REQUEST.value(),
            "Parâmetro obrigatório ausente: " + ex.getParameterName(),
            request.getRequestURI()
        );

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(PROBLEM_JSON);
        return new ResponseEntity<>(body, headers, HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<Object> handleMissingRequestHeader(
            MissingRequestHeaderException ex,
            HttpServletRequest request) {
        Map<String, Object> body = construirErroRFC7807(
            "proinsight://problems/missing-header",
            "Missing Request Header",
            HttpStatus.BAD_REQUEST.value(),
            "Cabeçalho obrigatório ausente: " + ex.getHeaderName(),
            request.getRequestURI()
        );

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(PROBLEM_JSON);
        return new ResponseEntity<>(body, headers, HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<Object> handleHandlerMethodValidation(
            HandlerMethodValidationException ex,
            HttpServletRequest request) {
        List<Map<String, String>> violations = new ArrayList<>();
        for (var paramResult : ex.getParameterValidationResults()) {
            String paramName = paramResult.getMethodParameter() != null
                    && paramResult.getMethodParameter().getParameterName() != null
                    ? paramResult.getMethodParameter().getParameterName()
                    : "";
            for (MessageSourceResolvable error : paramResult.getResolvableErrors()) {
                Map<String, String> v = new HashMap<>();
                v.put("field", paramName);
                v.put("message", error.getDefaultMessage() != null ? error.getDefaultMessage() : "Valor inválido");
                violations.add(v);
            }
        }
        for (MessageSourceResolvable error : ex.getCrossParameterValidationResults()) {
            Map<String, String> v = new HashMap<>();
            v.put("field", "");
            v.put("message", error.getDefaultMessage() != null ? error.getDefaultMessage() : "Valor inválido");
            violations.add(v);
        }

        Map<String, Object> body = construirErroRFC7807(
            "proinsight://problems/validation-error",
            "Validation Failed",
            HttpStatus.BAD_REQUEST.value(),
            "Um ou mais parâmetros estão inválidos. Veja 'violations' para detalhes.",
            request.getRequestURI()
        );
        body.put("violations", violations);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(PROBLEM_JSON);
        return new ResponseEntity<>(body, headers, HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Object> handleMethodNotSupported(
            HttpRequestMethodNotSupportedException ex,
            HttpServletRequest request) {
        Map<String, Object> body = construirErroRFC7807(
            "proinsight://problems/method-not-allowed",
            "Method Not Allowed",
            HttpStatus.METHOD_NOT_ALLOWED.value(),
            "Método HTTP não suportado para este endpoint.",
            request.getRequestURI()
        );

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(PROBLEM_JSON);
        if (ex.getSupportedHttpMethods() != null && !ex.getSupportedHttpMethods().isEmpty()) {
            headers.setAllow(ex.getSupportedHttpMethods());
        }
        return new ResponseEntity<>(body, headers, HttpStatus.METHOD_NOT_ALLOWED);
    }

    @ExceptionHandler({
        DataAccessResourceFailureException.class,
        TransactionTimedOutException.class,
        MongoTimeoutException.class,
        MongoSocketException.class
    })
    public ResponseEntity<Object> handleServiceUnavailable(Exception ex, HttpServletRequest request) {
        log.error("Infraestrutura de dados indisponível - URI: {}, motivo: {}",
                request.getRequestURI(), ex.getMessage());
        return buildServiceUnavailableResponse(request);
    }

    @ExceptionHandler(TransactionException.class)
    public ResponseEntity<Object> handleTransactionException(TransactionException ex, HttpServletRequest request) {
        if (hasDuplicateKeyCause(ex)) {
            log.warn("Conflito de chave duplicada em transação - URI: {}", request.getRequestURI());
            return buildConflictResponse(request);
        }
        if (hasInfrastructureFailureCause(ex)) {
            log.error("Transação abortada por falha de infraestrutura MongoDB - URI: {}, motivo: {}",
                    request.getRequestURI(), ex.getMessage());
            return buildServiceUnavailableResponse(request);
        }
        return handleGeneric(ex, request);
    }

    @ExceptionHandler({UncategorizedMongoDbException.class, QueryTimeoutException.class})
    public ResponseEntity<Object> handleMongoDataAccessException(DataAccessException ex, HttpServletRequest request) {
        if (hasDuplicateKeyCause(ex)) {
            log.warn("Conflito de chave duplicada MongoDB - URI: {}", request.getRequestURI());
            return buildConflictResponse(request);
        }
        if (hasInfrastructureFailureCause(ex)) {
            log.error("Falha de infraestrutura MongoDB - URI: {}, motivo: {}",
                    request.getRequestURI(), ex.getMessage());
            return buildServiceUnavailableResponse(request);
        }
        return handleGeneric(ex, request);
    }

    private ResponseEntity<Object> buildServiceUnavailableResponse(HttpServletRequest request) {
        Map<String, Object> body = construirErroRFC7807(
            "proinsight://problems/service-unavailable",
            "Service Unavailable",
            HttpStatus.SERVICE_UNAVAILABLE.value(),
            "Serviço temporariamente indisponível. Tente novamente em instantes.",
            request.getRequestURI()
        );

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(PROBLEM_JSON);
        headers.set("Retry-After", "5");
        headers.setCacheControl("no-store");
        return new ResponseEntity<>(body, headers, HttpStatus.SERVICE_UNAVAILABLE);
    }

    private static boolean hasDuplicateKeyCause(Throwable throwable) {
        Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        Throwable current = throwable;
        while (current != null && visited.add(current)) {
            if (current instanceof DuplicateKeyException
                    || current instanceof DataIntegrityViolationException) {
                return true;
            }
            if (current instanceof MongoWriteException mwe
                    && mwe.getError() != null
                    && mwe.getError().getCode() == 11000) {
                return true;
            }
            if (current instanceof MongoBulkWriteException mbwe
                    && mbwe.getWriteErrors() != null
                    && mbwe.getWriteErrors().stream().anyMatch(e -> e.getCode() == 11000)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private static boolean hasInfrastructureFailureCause(Throwable throwable) {
        Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        Throwable current = throwable;
        while (current != null && visited.add(current)) {
            if (current instanceof DataAccessResourceFailureException
                    || current instanceof TransactionTimedOutException
                    || current instanceof QueryTimeoutException
                    || current instanceof MongoTimeoutException
                    || current instanceof MongoSocketException
                    || current instanceof MongoExecutionTimeoutException
                    || current instanceof MongoWriteConcernException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> handleGeneric(Exception ex, HttpServletRequest request) {
        String traceId = UUID.randomUUID().toString();

        log.error("Erro interno [{}] - URI: {}", traceId, request.getRequestURI(), ex);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", "proinsight://problems/internal-server-error");
        body.put("title", "Internal Server Error");
        body.put("status", HttpStatus.INTERNAL_SERVER_ERROR.value());
        body.put("detail", "Ocorreu um erro inesperado. Use o traceId para rastrear.");
        body.put("instance", request.getRequestURI());
        body.put("timestamp", Instant.now().toString());
        body.put("traceId", traceId);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(PROBLEM_JSON);
        return new ResponseEntity<>(body, headers, HttpStatus.INTERNAL_SERVER_ERROR);
    }

    private Map<String, Object> construirErroRFC7807(
        String type,
        String title,
        int status,
        String detail,
        String instance
    ) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", type);
        body.put("title", title);
        body.put("status", status);
        body.put("detail", detail);
        body.put("instance", instance);
        body.put("timestamp", Instant.now().toString());
        return body;
    }
}
