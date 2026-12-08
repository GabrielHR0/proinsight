package com.prosup.proinsight.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.prosup.proinsight.api.controller.api.v1.PlanController;
import com.prosup.proinsight.api.dto.request.PlanRequest;
import com.prosup.proinsight.api.handler.GlobalExceptionHandler;
import com.prosup.proinsight.infrastructure.persistence.document.PlanDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantType;
import com.prosup.proinsight.infrastructure.persistence.repository.PlanRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(MockitoExtension.class)
class PlanControllerTest {

    private MockMvc mockMvc;

    @Mock
    private PlanRepository planRepository;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        PlanController controller = new PlanController(planRepository);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("GET /plans lista todos os planos ativos")
    void deveListarTodosOsPlanos() throws Exception {
        PlanDocument beta = new PlanDocument("beta", "Beta", "Plano Beta", null, 0L, 90, Map.of("clientes", 100L));
        when(planRepository.findByActiveTrue()).thenReturn(List.of(beta));

        mockMvc.perform(get("/plans"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value("beta"))
                .andExpect(jsonPath("$.content[0].name").value("Beta"));

        verify(planRepository).findByActiveTrue();
    }

    @Test
    @DisplayName("GET /plans?type=ACADEMIA filtra pelo tipo de tenant")
    void deveFiltrarPorTipoDeTenant() throws Exception {
        PlanDocument academiaPro = new PlanDocument("academia_pro", "Academia Pro", "Plano Academia",
                TenantType.ACADEMIA, 19990L, 30, Map.of("clientes", 300L));
        when(planRepository.findByTargetTypeAndActiveTrue(TenantType.ACADEMIA))
                .thenReturn(List.of(academiaPro));

        mockMvc.perform(get("/plans").param("type", "ACADEMIA"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value("academia_pro"))
                .andExpect(jsonPath("$.content[0].targetType").value("ACADEMIA"));

        verify(planRepository).findByTargetTypeAndActiveTrue(TenantType.ACADEMIA);
    }

    @Test
    @DisplayName("GET /plans/{planKey} retorna detalhes do plano ativo")
    void deveObterPlanoPorKey() throws Exception {
        PlanDocument beta = new PlanDocument("beta", "Beta", "Plano Beta", null, 0L, 90, Map.of("clientes", 100L));
        when(planRepository.findByIdAndActiveTrue("beta")).thenReturn(Optional.of(beta));

        mockMvc.perform(get("/plans/beta"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("beta"))
                .andExpect(jsonPath("$.priceCents").value(0));
    }

    @Test
    @DisplayName("GET /plans/{planKey} retorna 404 para plano inexistente")
    void deveRetornar404ParaPlanoInexistente() throws Exception {
        when(planRepository.findByIdAndActiveTrue("inexistente")).thenReturn(Optional.empty());

        mockMvc.perform(get("/plans/inexistente"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("POST /plans cria novo plano no catálogo")
    void deveCriarPlano() throws Exception {
        PlanRequest request = new PlanRequest(
                "custom_plan",
                "Custom Plan",
                "Descrição customizada",
                TenantType.PERSONAL_AUTONOMO,
                5990L,
                30,
                true,
                Map.of("clientes", 50L)
        );

        when(planRepository.save(any(PlanDocument.class))).thenAnswer(invocation -> invocation.getArgument(0));

        mockMvc.perform(post("/plans")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/plans/custom_plan"))
                .andExpect(jsonPath("$.id").value("custom_plan"))
                .andExpect(jsonPath("$.name").value("Custom Plan"));

        ArgumentCaptor<PlanDocument> captor = ArgumentCaptor.forClass(PlanDocument.class);
        verify(planRepository).save(captor.capture());
        assertThat(captor.getValue().getId()).isEqualTo("custom_plan");
        assertThat(captor.getValue().getPriceCents()).isEqualTo(5990L);
    }

    @Test
    @DisplayName("DELETE /plans/{planKey} inativa plano")
    void deveInativarPlano() throws Exception {
        PlanDocument existing = new PlanDocument("beta", "Beta", "Plano Beta", null, 0L, 90, Map.of());
        when(planRepository.findById("beta")).thenReturn(Optional.of(existing));
        when(planRepository.save(any(PlanDocument.class))).thenAnswer(invocation -> invocation.getArgument(0));

        mockMvc.perform(delete("/plans/beta"))
                .andExpect(status().isNoContent());

        ArgumentCaptor<PlanDocument> captor = ArgumentCaptor.forClass(PlanDocument.class);
        verify(planRepository).save(captor.capture());
        assertThat(captor.getValue().isActive()).isFalse();
    }
}
