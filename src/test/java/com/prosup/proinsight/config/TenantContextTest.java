package com.prosup.proinsight.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TenantContextTest {

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("withoutAcademiaScoping ativa o bypass e o remove ao final")
    void withoutAcademiaScopingAtivaERemoveBypass() {
        TenantContext.setInHttpRequest(true);

        String result = TenantContext.withoutAcademiaScoping(() -> {
            assertThat(TenantContext.isScopingBypassed()).isTrue();
            return "ok";
        });

        assertThat(result).isEqualTo("ok");
        assertThat(TenantContext.isScopingBypassed()).isFalse();
        assertThat(TenantContext.isInHttpRequest()).isTrue();
    }

    @Test
    @DisplayName("withoutAcademiaScoping restaura o bypass quando a acao lanca excecao")
    void withoutAcademiaScopingRestauraAposExcecao() {
        assertThatThrownBy(() -> TenantContext.withoutAcademiaScoping(() -> {
            throw new IllegalStateException("falha");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(TenantContext.isScopingBypassed()).isFalse();
    }

    @Test
    @DisplayName("withoutAcademiaScoping preserva o estado anterior em chamadas aninhadas")
    void withoutAcademiaScopingPreservaEstadoAninhado() {
        TenantContext.withoutAcademiaScoping(() -> {
            assertThat(TenantContext.isScopingBypassed()).isTrue();
            TenantContext.withoutAcademiaScoping(() -> {
                assertThat(TenantContext.isScopingBypassed()).isTrue();
                return null;
            });
            assertThat(TenantContext.isScopingBypassed()).isTrue();
            return null;
        });

        assertThat(TenantContext.isScopingBypassed()).isFalse();
    }
}
