package com.prosup.proinsight.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.prosup.proinsight.api.controller.api.v1.PlanPriceController;
import com.prosup.proinsight.api.dto.request.PlanPriceRequest;
import com.prosup.proinsight.api.handler.GlobalExceptionHandler;
import com.prosup.proinsight.config.TenantContext;
import com.prosup.proinsight.domain.enums.BillingCycle;
import com.prosup.proinsight.domain.enums.DiscountTrigger;
import com.prosup.proinsight.domain.enums.DiscountType;
import com.prosup.proinsight.domain.enums.Permissao;
import com.prosup.proinsight.domain.model.CustomUserDetails;
import com.prosup.proinsight.domain.model.User;
import com.prosup.proinsight.infrastructure.persistence.document.DiscountRule;
import com.prosup.proinsight.infrastructure.persistence.document.PlanPriceDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantDocument;
import com.prosup.proinsight.infrastructure.persistence.repository.PlanPriceRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.TenantRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(MockitoExtension.class)
class PlanPriceControllerTest {

    private MockMvc mockMvc;

    @Mock
    private PlanPriceRepository planPriceRepository;

    @Mock
    private TenantRepository tenantRepository;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        PlanPriceController controller = new PlanPriceController(planPriceRepository, tenantRepository);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        TenantContext.clear();
    }

    private void authenticateUser(String tenantId, String authority) {
        User user = new User();
        user.setId("user-1");
        CustomUserDetails details = new CustomUserDetails(
                user,
                List.of(new SimpleGrantedAuthority(authority)),
                Map.of(tenantId, Set.of(Permissao.ACADEMIAS_LER)));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(details, "", details.getAuthorities()));
    }

    @Test
    @DisplayName("GET /prices/plan/{planKey} retorna lista de preços ativos do plano")
    void deveListarPrecosPorPlano() throws Exception {
        PlanPriceDocument price = new PlanPriceDocument(
                "price_pro_mensal", "personal_pro", "Pro Mensal", BillingCycle.MONTHLY, 8990L, List.of()
        );
        when(planPriceRepository.findByPlanIdAndActiveTrue("personal_pro")).thenReturn(List.of(price));

        mockMvc.perform(get("/prices/plan/personal_pro"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value("price_pro_mensal"))
                .andExpect(jsonPath("$.content[0].priceCents").value(8990));
    }

    @Test
    @DisplayName("GET /prices/{priceId} retorna detalhes do preço")
    void deveObterPrecoPorId() throws Exception {
        PlanPriceDocument price = new PlanPriceDocument(
                "price_pro_mensal", "personal_pro", "Pro Mensal", BillingCycle.MONTHLY, 8990L, List.of()
        );
        when(planPriceRepository.findByIdAndActiveTrue("price_pro_mensal")).thenReturn(Optional.of(price));

        mockMvc.perform(get("/prices/price_pro_mensal"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("price_pro_mensal"))
                .andExpect(jsonPath("$.billingCycle").value("MONTHLY"));
    }

    @Test
    @DisplayName("POST /prices/{priceId}/calculate sem tenantId calcula preço de catálogo anonimamente")
    void deveCalcularPrecoCatalogoSemTenantId() throws Exception {
        DiscountRule rule = new DiscountRule("rule_1", "20% OFF", DiscountType.PERCENTAGE, 20L, DiscountTrigger.FIRST_PURCHASE);
        PlanPriceDocument price = new PlanPriceDocument(
                "price_pro_mensal", "personal_pro", "Pro Mensal", BillingCycle.MONTHLY, 10000L, List.of(rule)
        );
        when(planPriceRepository.findByIdAndActiveTrue("price_pro_mensal")).thenReturn(Optional.of(price));

        mockMvc.perform(post("/prices/price_pro_mensal/calculate"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.basePriceCents").value(10000))
                .andExpect(jsonPath("$.discountCentsApplied").value(0))
                .andExpect(jsonPath("$.finalPriceCents").value(10000));
    }

    @Test
    @DisplayName("POST /prices/{priceId}/calculate com tenantId sem autenticação retorna 401")
    void deveRejeitarTenantIdSemAutenticacao() throws Exception {
        PlanPriceDocument price = new PlanPriceDocument(
                "price_pro_mensal", "personal_pro", "Pro Mensal", BillingCycle.MONTHLY, 10000L, List.of()
        );
        when(planPriceRepository.findByIdAndActiveTrue("price_pro_mensal")).thenReturn(Optional.of(price));

        mockMvc.perform(post("/prices/price_pro_mensal/calculate")
                        .param("tenantId", "tenant-1"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));

        verify(tenantRepository, never()).findById(any());
    }

    @Test
    @DisplayName("POST /prices/{priceId}/calculate com tenantId de outra organização retorna 403")
    void deveRejeitarTenantIdAlheio() throws Exception {
        authenticateUser("tenant-a", "ACADEMIAS_LER");
        PlanPriceDocument price = new PlanPriceDocument(
                "price_pro_mensal", "personal_pro", "Pro Mensal", BillingCycle.MONTHLY, 10000L, List.of()
        );
        when(planPriceRepository.findByIdAndActiveTrue("price_pro_mensal")).thenReturn(Optional.of(price));

        mockMvc.perform(post("/prices/price_pro_mensal/calculate")
                        .param("tenantId", "tenant-b"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));

        verify(tenantRepository, never()).findById(any());
    }

    @Test
    @DisplayName("POST /prices/{priceId}/calculate autenticado para próprio tenant aplica desconto na primeira compra")
    void deveCalcularPrecoComDesconto() throws Exception {
        authenticateUser("tenant-1", "ACADEMIAS_LER");
        DiscountRule rule = new DiscountRule("rule_1", "20% OFF", DiscountType.PERCENTAGE, 20L, DiscountTrigger.FIRST_PURCHASE);
        PlanPriceDocument price = new PlanPriceDocument(
                "price_pro_mensal", "personal_pro", "Pro Mensal", BillingCycle.MONTHLY, 10000L, List.of(rule)
        );

        when(planPriceRepository.findByIdAndActiveTrue("price_pro_mensal")).thenReturn(Optional.of(price));
        TenantDocument tenant = new TenantDocument();
        tenant.setId("tenant-1");
        tenant.setPriceSnapshot(null); // primeira compra
        when(tenantRepository.findById("tenant-1")).thenReturn(Optional.of(tenant));

        mockMvc.perform(post("/prices/price_pro_mensal/calculate")
                        .param("tenantId", "tenant-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.basePriceCents").value(10000))
                .andExpect(jsonPath("$.discountCentsApplied").value(2000))
                .andExpect(jsonPath("$.finalPriceCents").value(8000));
    }

    @Test
    @DisplayName("POST /prices valida PlanPriceRequest e retorna 201 com Location /api/v1/prices/{id}")
    void deveCriarPrecoComDtoValidado() throws Exception {
        PlanPriceRequest req = new PlanPriceRequest(
                "personal_pro", "Pro Mensal", BillingCycle.MONTHLY, 8990L,
                "   ", "BRL", true, null, null, List.of());

        when(planPriceRepository.save(any(PlanPriceDocument.class))).thenAnswer(inv -> {
            PlanPriceDocument d = inv.getArgument(0);
            d.setId("price-generated");
            return d;
        });

        mockMvc.perform(post("/prices")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/prices/price-generated"))
                .andExpect(jsonPath("$.id").value("price-generated"))
                .andExpect(jsonPath("$.planId").value("personal_pro"));

        PlanPriceRequest invalid = new PlanPriceRequest(
                "", "", null, -10L, null, null, null, null, null, null);
        mockMvc.perform(post("/prices")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalid)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
    }

    @Test
    @DisplayName("PUT /prices/{priceId} atualiza preço existente")
    void deveAtualizarPreco() throws Exception {
        PlanPriceDocument price = new PlanPriceDocument(
                "price_pro_mensal", "personal_pro", "Pro Mensal", BillingCycle.MONTHLY, 8990L, List.of()
        );
        when(planPriceRepository.findById("price_pro_mensal")).thenReturn(Optional.of(price));
        when(planPriceRepository.save(any(PlanPriceDocument.class))).thenAnswer(inv -> inv.getArgument(0));

        PlanPriceRequest req = new PlanPriceRequest(
                "personal_pro", "Pro Anual", BillingCycle.ANNUAL, 89900L,
                null, "BRL", false, null, null, List.of());

        mockMvc.perform(put("/prices/price_pro_mensal")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("price_pro_mensal"))
                .andExpect(jsonPath("$.name").value("Pro Anual"))
                .andExpect(jsonPath("$.billingCycle").value("ANNUAL"))
                .andExpect(jsonPath("$.priceCents").value(89900))
                .andExpect(jsonPath("$.active").value(false));

        ArgumentCaptor<PlanPriceDocument> captor = ArgumentCaptor.forClass(PlanPriceDocument.class);
        verify(planPriceRepository).save(captor.capture());
        assertThat(captor.getValue().isActive()).isFalse();
        assertThat(captor.getValue().getPriceCents()).isEqualTo(89900L);
    }

    @Test
    @DisplayName("PUT /prices/{priceId} retorna 404 para preço inexistente")
    void deveRetornar404AoAtualizarPrecoInexistente() throws Exception {
        when(planPriceRepository.findById("inexistente")).thenReturn(Optional.empty());

        PlanPriceRequest req = new PlanPriceRequest(
                "personal_pro", "Pro Anual", BillingCycle.ANNUAL, 89900L,
                null, "BRL", true, null, null, List.of());

        mockMvc.perform(put("/prices/inexistente")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("DELETE /prices/{priceId} inativa o preço")
    void deveInativarPreco() throws Exception {
        PlanPriceDocument price = new PlanPriceDocument(
                "price_pro_mensal", "personal_pro", "Pro Mensal", BillingCycle.MONTHLY, 8990L, List.of()
        );
        when(planPriceRepository.findById("price_pro_mensal")).thenReturn(Optional.of(price));
        when(planPriceRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        mockMvc.perform(delete("/prices/price_pro_mensal"))
                .andExpect(status().isNoContent());

        ArgumentCaptor<PlanPriceDocument> captor = ArgumentCaptor.forClass(PlanPriceDocument.class);
        verify(planPriceRepository).save(captor.capture());
        assertThat(captor.getValue().isActive()).isFalse();
    }
}
