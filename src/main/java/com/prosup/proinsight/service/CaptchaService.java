package com.prosup.proinsight.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.prosup.proinsight.config.CaptchaProperties;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Verificação de captcha para fluxos de autenticação.
 *
 * <p>O filtro de autenticação valida o token quando presente e deixa um atributo
 * na request ({@link #VERIFIED_ATTRIBUTE}); controllers usam
 * {@link #isVerifiedInCurrentRequest()} para liberar o bloqueio por identidade.</p>
 */
@Service
public class CaptchaService {

    public static final String VERIFIED_ATTRIBUTE =
            CaptchaService.class.getName() + ".verified";

    private static final Logger log = LoggerFactory.getLogger(CaptchaService.class);

    private final CaptchaProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public CaptchaService(CaptchaProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(properties.getTimeout())
                .build();
    }

    @PostConstruct
    void validateConfiguration() {
        if (properties.isEnabled() && !properties.isDevMode()
                && (properties.getSecret() == null || properties.getSecret().isBlank())) {
            throw new IllegalStateException(
                    "app.captcha.secret é obrigatório quando app.captcha.enabled=true "
                            + "e app.captcha.dev-mode=false");
        }
    }

    public boolean isEnabled() {
        return properties.isEnabled();
    }

    public String getHeaderName() {
        return properties.getHeader();
    }

    public boolean isRegisterRequired() {
        return properties.isEnabled() && properties.isRequireRegister();
    }

    /**
     * Valida o token no provedor. Por padrão falha fechado (fail-closed):
     * indisponibilidade externa não libera a requisição. O comportamento pode
     * ser invertido com {@code app.captcha.fail-open=true} quando a
     * disponibilidade do login for prioritária.
     */
    public boolean verify(String token, String remoteIp) {
        if (!properties.isEnabled()) {
            return false;
        }
        if (token == null || token.isBlank()) {
            return false;
        }
        if (properties.isDevMode() && matchesDevToken(token)) {
            return true;
        }

        try {
            Map<String, String> payload = new LinkedHashMap<>();
            payload.put("secret", properties.getSecret());
            payload.put("response", token);
            if (remoteIp != null && !remoteIp.isBlank()) {
                payload.put("remoteip", remoteIp);
            }

            HttpRequest request = HttpRequest.newBuilder(URI.create(properties.getVerifyUrl()))
                    .timeout(properties.getTimeout())
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(
                            objectMapper.writeValueAsString(payload), StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = httpClient.send(
                    request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                log.warn("Captcha provider retornou HTTP {}; fail-open={}",
                        response.statusCode(), properties.isFailOpen());
                return properties.isFailOpen();
            }

            JsonNode body = objectMapper.readTree(response.body());
            if (body == null || !body.path("success").asBoolean(false)) {
                return false;
            }
            if (hasText(properties.getExpectedAction())
                    && !properties.getExpectedAction().equals(body.path("action").asText(null))) {
                log.warn("Captcha rejeitado: action divergente (esperado={}, recebido={})",
                        properties.getExpectedAction(), body.path("action").asText(null));
                return false;
            }
            String hostname = body.path("hostname").asText("");
            if (hasText(properties.getExpectedHostname())
                    && !properties.getExpectedHostname().equalsIgnoreCase(hostname)) {
                log.warn("Captcha rejeitado: hostname divergente (esperado={}, recebido={})",
                        properties.getExpectedHostname(), hostname);
                return false;
            }
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("Captcha provider interrompido; fail-open={}", properties.isFailOpen());
            return properties.isFailOpen();
        } catch (Exception e) {
            log.warn("Captcha provider indisponível; fail-open={}: {}",
                    properties.isFailOpen(), e.getMessage());
            return properties.isFailOpen();
        }
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private boolean matchesDevToken(String token) {
        String expected = properties.getDevToken();
        if (expected == null || expected.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(
                token.getBytes(StandardCharsets.UTF_8),
                expected.getBytes(StandardCharsets.UTF_8));
    }

    public static boolean isVerifiedInCurrentRequest() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        return attributes != null
                && Boolean.TRUE.equals(attributes.getAttribute(
                        VERIFIED_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST));
    }

    public static boolean isVerified(HttpServletRequest request) {
        return request != null
                && Boolean.TRUE.equals(request.getAttribute(VERIFIED_ATTRIBUTE));
    }
}
