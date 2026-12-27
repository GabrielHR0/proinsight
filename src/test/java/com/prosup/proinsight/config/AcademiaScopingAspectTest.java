package com.prosup.proinsight.config;

import com.prosup.proinsight.infrastructure.persistence.document.AvaliacaoFisicaDocument;
import org.aspectj.lang.ProceedingJoinPoint;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.security.access.AccessDeniedException;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AcademiaScopingAspectTest {

    private final AcademiaScopingAspect aspect = new AcademiaScopingAspect();

    @Mock
    private ProceedingJoinPoint pjp;

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("aplica o filtro de academia quando ha tenant no contexto")
    void aplicaFiltroComTenant() throws Throwable {
        TenantContext.setInHttpRequest(true);
        TenantContext.setAcademiaId("acad-1");
        Query query = new Query();
        when(pjp.getArgs()).thenReturn(new Object[]{query, AvaliacaoFisicaDocument.class});
        when(pjp.proceed()).thenReturn(Optional.empty());

        Object result = aspect.scopeFindOne(pjp);

        assertThat(result).isEqualTo(Optional.empty());
        assertThat(query.getQueryObject()).containsEntry("academiaId", "acad-1");
        verify(pjp).proceed();
    }

    @Test
    @DisplayName("exige tenant em requisicao HTTP fora do bypass")
    void exigeTenantEmHttpSemBypass() throws Throwable {
        TenantContext.setInHttpRequest(true);
        Query query = new Query();
        when(pjp.getArgs()).thenReturn(new Object[]{query, AvaliacaoFisicaDocument.class});

        assertThatThrownBy(() -> aspect.scopeFindOne(pjp))
            .isInstanceOf(AccessDeniedException.class)
            .hasMessageContaining("X-Academia-Id");
        verify(pjp, never()).proceed();
    }

    @Test
    @DisplayName("ignora o escopo de academia quando o bypass esta ativo")
    void ignoraEscopoComBypass() throws Throwable {
        TenantContext.setInHttpRequest(true);
        Query query = new Query();
        when(pjp.getArgs()).thenReturn(new Object[]{query, AvaliacaoFisicaDocument.class});
        when(pjp.proceed()).thenReturn(Optional.empty());

        Object result = TenantContext.withoutAcademiaScoping(() -> {
            try {
                return aspect.scopeFindOne(pjp);
            } catch (Throwable ex) {
                throw new AssertionError(ex);
            }
        });

        assertThat(result).isEqualTo(Optional.empty());
        assertThat(query.getQueryObject()).isEmpty();
        verify(pjp).proceed();
    }
}
