package com.prosup.proinsight.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Configuração do captcha aplicado apenas aos endpoints de autenticação.
 *
 * <p>Quando {@code enabled=true}, o provedor configurado em {@code verify-url}
 * (Cloudflare Turnstile ou hCaptcha usam o mesmo contrato {@code siteverify})
 * valida o token enviado pelo cliente no header {@code X-Captcha-Token}.</p>
 *
 * <p>Em desenvolvimento/teste, {@code dev-mode=true} aceita {@code dev-token}
 * sem chamar o provedor externo.</p>
 */
@ConfigurationProperties(prefix = "app.captcha")
public class CaptchaProperties {

    private boolean enabled = true;
    private boolean devMode = false;
    private String devToken = "dev-captcha-ok";
    private String secret = "";
    private String verifyUrl = "https://challenges.cloudflare.com/turnstile/v0/siteverify";
    private String header = "X-Captcha-Token";
    private Duration timeout = Duration.ofSeconds(3);
    private boolean failOpen = false;
    private boolean requireRegister = true;
    private String expectedHostname = "";
    private String expectedAction = "";

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isDevMode() {
        return devMode;
    }

    public void setDevMode(boolean devMode) {
        this.devMode = devMode;
    }

    public String getDevToken() {
        return devToken;
    }

    public void setDevToken(String devToken) {
        this.devToken = devToken;
    }

    public String getSecret() {
        return secret;
    }

    public void setSecret(String secret) {
        this.secret = secret;
    }

    public String getVerifyUrl() {
        return verifyUrl;
    }

    public void setVerifyUrl(String verifyUrl) {
        this.verifyUrl = verifyUrl;
    }

    public String getHeader() {
        return header;
    }

    public void setHeader(String header) {
        this.header = header;
    }

    public Duration getTimeout() {
        return timeout;
    }

    public void setTimeout(Duration timeout) {
        this.timeout = timeout;
    }

    public boolean isFailOpen() {
        return failOpen;
    }

    public void setFailOpen(boolean failOpen) {
        this.failOpen = failOpen;
    }

    public boolean isRequireRegister() {
        return requireRegister;
    }

    public void setRequireRegister(boolean requireRegister) {
        this.requireRegister = requireRegister;
    }

    public String getExpectedHostname() {
        return expectedHostname;
    }

    public void setExpectedHostname(String expectedHostname) {
        this.expectedHostname = expectedHostname;
    }

    public String getExpectedAction() {
        return expectedAction;
    }

    public void setExpectedAction(String expectedAction) {
        this.expectedAction = expectedAction;
    }
}
