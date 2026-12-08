package com.prosup.proinsight.bootstrap;

import com.prosup.proinsight.infrastructure.persistence.document.PlanDocument;
import com.prosup.proinsight.infrastructure.persistence.repository.PlanRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PlanInitializerTest {

    @Mock
    private PlanRepository planRepository;

    @InjectMocks
    private PlanInitializer planInitializer;

    @Test
    @DisplayName("Inicializa todos os planos padrão incluindo o plano beta quando inexistentes")
    void deveInicializarPlanosQuandoInexistentes() {
        when(planRepository.existsById(anyString())).thenReturn(false);

        planInitializer.run();

        ArgumentCaptor<PlanDocument> captor = ArgumentCaptor.forClass(PlanDocument.class);
        verify(planRepository, times(5)).save(captor.capture());

        List<PlanDocument> savedPlans = captor.getAllValues();
        assertThat(savedPlans).extracting(PlanDocument::getId)
                .containsExactlyInAnyOrder(
                        PlanInitializer.PLAN_BETA,
                        PlanInitializer.PLAN_PERSONAL_STARTER,
                        PlanInitializer.PLAN_PERSONAL_PRO,
                        PlanInitializer.PLAN_ACADEMIA_PRO,
                        PlanInitializer.PLAN_ACADEMIA_ENTERPRISE
                );

        PlanDocument beta = savedPlans.stream()
                .filter(p -> PlanInitializer.PLAN_BETA.equals(p.getId()))
                .findFirst()
                .orElseThrow();

        assertThat(beta.getName()).isEqualTo("Plano Beta (Testes)");
        assertThat(beta.getPriceCents()).isEqualTo(0L);
        assertThat(beta.getTargetType()).isNull();
        assertThat(beta.getDurationDays()).isEqualTo(90);
        assertThat(beta.getGrants()).containsEntry("clientes", 100L);
        assertThat(beta.getGrants()).containsEntry("avaliacoes_mes", 500L);
        assertThat(beta.getGrants()).containsEntry("seats", 5L);
    }

    @Test
    @DisplayName("Não recria planos que já existem no banco")
    void naoDeveSalvarQuandoPlanoJaExiste() {
        when(planRepository.existsById(anyString())).thenReturn(true);

        planInitializer.run();

        verify(planRepository, never()).save(any());
    }
}
