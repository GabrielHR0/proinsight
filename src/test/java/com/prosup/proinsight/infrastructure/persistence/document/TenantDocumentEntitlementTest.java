package com.prosup.proinsight.infrastructure.persistence.document;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class TenantDocumentEntitlementTest {

    @Test
    @DisplayName("addOrReplaceEntitlement substitui limite/expiração da mesma feature+fonte")
    void addOrReplaceEntitlement_replacesSameFeatureAndSource() {
        TenantDocument tenant = new TenantDocument();
        Instant firstExpiry = Instant.parse("2026-01-01T00:00:00Z");
        Instant secondExpiry = Instant.parse("2026-06-01T00:00:00Z");

        tenant.addOrReplaceEntitlement(
                new TenantEntitlement("clientes", 100L, EntitlementSource.TRIAL, firstExpiry));
        tenant.addOrReplaceEntitlement(
                new TenantEntitlement("clientes", 250L, EntitlementSource.TRIAL, secondExpiry));

        Set<TenantEntitlement> entitlements = tenant.getTenantEntitlements();
        assertThat(entitlements).hasSize(1);
        TenantEntitlement only = entitlements.iterator().next();
        assertThat(only.getLimitValue()).isEqualTo(250L);
        assertThat(only.getExpiresAt()).isEqualTo(secondExpiry);
    }

    @Test
    @DisplayName("addOrReplaceEntitlement mantém fontes diferentes para a mesma feature")
    void addOrReplaceEntitlement_keepsDistinctSources() {
        TenantDocument tenant = new TenantDocument();

        tenant.addOrReplaceEntitlement(
                new TenantEntitlement("clientes", 100L, EntitlementSource.PLAN, null));
        tenant.addOrReplaceEntitlement(
                new TenantEntitlement("clientes", 50L, EntitlementSource.ADDON, null));

        assertThat(tenant.getTenantEntitlements()).hasSize(2);
        assertThat(tenant.getEffectiveLimit("clientes", Instant.now())).isEqualTo(150L);
    }

    @Test
    @DisplayName("addOrReplaceEntitlement ignora entradas inválidas")
    void addOrReplaceEntitlement_ignoresInvalid() {
        TenantDocument tenant = new TenantDocument();

        tenant.addOrReplaceEntitlement(null);
        tenant.addOrReplaceEntitlement(new TenantEntitlement(null, 1L, EntitlementSource.PLAN, null));
        tenant.addOrReplaceEntitlement(new TenantEntitlement("clientes", 1L, null, null));

        assertThat(tenant.getTenantEntitlements()).isEmpty();
    }
}
