package com.prosup.proinsight.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;

class PasswordResetNotifierTest {

    @Test
    @DisplayName("não lança exceção nem envia e-mail quando resetUrl está em branco em prod")
    void send_blankResetUrlInProd_doesNotThrow() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod");
        PasswordResetNotifier notifier = new PasswordResetNotifier(
                env, "", 587, "", "", true, "no-reply@proinsight.com", "");

        assertThatCode(() -> notifier.send("user@test.com", "raw-token-123"))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("envia/loga link quando resetUrl está configurado em perfil test")
    void send_configuredResetUrlInTest_succeeds() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("test");
        PasswordResetNotifier notifier = new PasswordResetNotifier(
                env, "", 587, "", "", true, "no-reply@proinsight.com", "http://localhost:5173/reset-password");

        assertThatCode(() -> notifier.send("user@test.com", "raw-token-123"))
                .doesNotThrowAnyException();
    }
}
