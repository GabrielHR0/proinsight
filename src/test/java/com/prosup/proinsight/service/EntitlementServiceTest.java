package com.prosup.proinsight.service;

import com.prosup.proinsight.config.TenantContext;
import com.prosup.proinsight.domain.enums.FeatureKey;
import com.prosup.proinsight.infrastructure.persistence.document.EntitlementSource;
import com.prosup.proinsight.infrastructure.persistence.document.TenantDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantEntitlement;
import com.prosup.proinsight.infrastructure.persistence.document.TenantType;
import com.prosup.proinsight.infrastructure.persistence.document.UsageCounter;
import com.prosup.proinsight.infrastructure.persistence.repository.TenantRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EntitlementServiceTest {

    @Mock
    private TenantRepository tenantRepository;

    @InjectMocks
    private EntitlementService entitlementService;

    private TenantDocument tenant;

    @BeforeEach
    void setUp() {
        tenant = new TenantDocument();
        tenant.setId("tenant-123");
        tenant.setName("Academia Fit");
        tenant.setMembers(new HashSet<>());
        tenant.setTenantEntitlements(new HashSet<>());
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("hasFeature retorna true quando tenant possui o direito ativo e não expirado")
    void hasFeatureRetornaTrueQuandoAtivo() {
        tenant.getTenantEntitlements().add(new TenantEntitlement(
                FeatureKey.CLIENTES.getKey(), 50L, EntitlementSource.PLAN, Instant.now().plus(Duration.ofDays(30))
        ));
        when(tenantRepository.findById("tenant-123")).thenReturn(Optional.of(tenant));

        boolean result = entitlementService.hasFeature("tenant-123", FeatureKey.CLIENTES);

        assertThat(result).isTrue();
    }

    @Test
    @DisplayName("hasFeature retorna false quando direito expirou")
    void hasFeatureRetornaFalseQuandoExpirado() {
        tenant.getTenantEntitlements().add(new TenantEntitlement(
                FeatureKey.CLIENTES.getKey(), 50L, EntitlementSource.PLAN, Instant.now().minus(Duration.ofDays(1))
        ));
        when(tenantRepository.findById("tenant-123")).thenReturn(Optional.of(tenant));

        boolean result = entitlementService.hasFeature("tenant-123", FeatureKey.CLIENTES.getKey());

        assertThat(result).isFalse();
    }

    @Test
    @DisplayName("canConsumeQuota retorna true quando uso é menor que o limite")
    void canConsumeQuotaRetornaTrueComSaldo() {
        tenant.getTenantEntitlements().add(new TenantEntitlement(
                FeatureKey.CLIENTES.getKey(), 50L, EntitlementSource.PLAN, Instant.now().plus(Duration.ofDays(30))
        ));
        tenant.getUsageCounters().put(FeatureKey.CLIENTES.getKey(), new UsageCounter(LocalDate.now(), 10L));
        when(tenantRepository.findById("tenant-123")).thenReturn(Optional.of(tenant));

        boolean result = entitlementService.canConsumeQuota("tenant-123", FeatureKey.CLIENTES);

        assertThat(result).isTrue();
    }

    @Test
    @DisplayName("canConsumeQuota retorna false quando quota atingiu o limite")
    void canConsumeQuotaRetornaFalseQuandoEsgotado() {
        tenant.getTenantEntitlements().add(new TenantEntitlement(
                FeatureKey.CLIENTES.getKey(), 50L, EntitlementSource.PLAN, Instant.now().plus(Duration.ofDays(30))
        ));
        tenant.getUsageCounters().put(FeatureKey.CLIENTES.getKey(), new UsageCounter(LocalDate.now(), 50L));
        when(tenantRepository.findById("tenant-123")).thenReturn(Optional.of(tenant));

        boolean result = entitlementService.canConsumeQuota("tenant-123", FeatureKey.CLIENTES);

        assertThat(result).isFalse();
    }

    @Test
    @DisplayName("canConsumeQuota usa o TenantContext quando tenantId explícito não é informado")
    void canConsumeQuotaUsaTenantContext() {
        TenantContext.setAcademiaId("tenant-123");
        tenant.getTenantEntitlements().add(new TenantEntitlement(
                FeatureKey.AVALIACOES_MES.getKey(), 100L, EntitlementSource.PLAN, Instant.now().plus(Duration.ofDays(30))
        ));
        when(tenantRepository.findById("tenant-123")).thenReturn(Optional.of(tenant));

        boolean result = entitlementService.canConsumeQuota(FeatureKey.AVALIACOES_MES);

        assertThat(result).isTrue();
    }

    @Test
    @DisplayName("canAddSeat respeita o limite de membros do tenant")
    void canAddSeatValidaLimiteDeMembros() {
        tenant.getTenantEntitlements().add(new TenantEntitlement(
                FeatureKey.SEATS.getKey(), 2L, EntitlementSource.PLAN, Instant.now().plus(Duration.ofDays(30))
        ));
        tenant.getMembers().add("user-1");
        when(tenantRepository.findById("tenant-123")).thenReturn(Optional.of(tenant));

        assertThat(entitlementService.canAddSeat("tenant-123")).isTrue();

        tenant.getMembers().add("user-2");
        assertThat(entitlementService.canAddSeat("tenant-123")).isFalse();
    }

    @Test
    @DisplayName("getRemainingQuota calcula saldo restante corretamente")
    void getRemainingQuotaCalculaCorretamente() {
        tenant.getTenantEntitlements().add(new TenantEntitlement(
                FeatureKey.CLIENTES.getKey(), 100L, EntitlementSource.PLAN, Instant.now().plus(Duration.ofDays(30))
        ));
        tenant.getUsageCounters().put(FeatureKey.CLIENTES.getKey(), new UsageCounter(LocalDate.now(), 35L));
        when(tenantRepository.findById("tenant-123")).thenReturn(Optional.of(tenant));

        Long saldo = entitlementService.getRemainingQuota("tenant-123", FeatureKey.CLIENTES.getKey());

        assertThat(saldo).isEqualTo(65L);
    }

    @Test
    @DisplayName("getRemainingQuota reseta contador de mês anterior e persiste o novo ciclo")
    void getRemainingQuotaResetaPeriodoAnterior() {
        tenant.getTenantEntitlements().add(new TenantEntitlement(
                FeatureKey.CLIENTES.getKey(), 100L, EntitlementSource.PLAN, Instant.now().plus(Duration.ofDays(30))
        ));
        LocalDate lastMonth = LocalDate.now().minusMonths(1).withDayOfMonth(1);
        tenant.getUsageCounters().put(FeatureKey.CLIENTES.getKey(), new UsageCounter(lastMonth, 35L));
        when(tenantRepository.findById("tenant-123")).thenReturn(Optional.of(tenant));

        Long saldo = entitlementService.getRemainingQuota("tenant-123", FeatureKey.CLIENTES.getKey());

        assertThat(saldo).isEqualTo(100L);
        verify(tenantRepository).save(tenant);
    }

    @Test
    @DisplayName("canAddSeat retorna false para PERSONAL_AUTONOMO, inativo ou seatLimit <= 1")
    void canAddSeatBloqueiaPersonalInativoESeatLimit1() {
        tenant.getTenantEntitlements().add(new TenantEntitlement(
                FeatureKey.SEATS.getKey(), 5L, EntitlementSource.PLAN, Instant.now().plus(Duration.ofDays(30))
        ));
        tenant.setType(TenantType.PERSONAL_AUTONOMO);
        when(tenantRepository.findById("tenant-123")).thenReturn(Optional.of(tenant));
        assertThat(entitlementService.canAddSeat("tenant-123")).isFalse();

        tenant.setType(TenantType.ACADEMIA);
        tenant.setActive(false);
        assertThat(entitlementService.canAddSeat("tenant-123")).isFalse();

        tenant.setActive(true);
        tenant.getTenantEntitlements().clear();
        tenant.getTenantEntitlements().add(new TenantEntitlement(
                FeatureKey.SEATS.getKey(), 1L, EntitlementSource.PLAN, Instant.now().plus(Duration.ofDays(30))
        ));
        assertThat(entitlementService.canAddSeat("tenant-123")).isFalse();
    }
}
