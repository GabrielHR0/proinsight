package com.prosup.proinsight.api.dto.response;

import com.prosup.proinsight.infrastructure.persistence.document.PriceSnapshot;
import com.prosup.proinsight.infrastructure.persistence.document.TenantBranding;
import com.prosup.proinsight.infrastructure.persistence.document.TenantContact;
import com.prosup.proinsight.infrastructure.persistence.document.TenantEntitlement;
import com.prosup.proinsight.infrastructure.persistence.document.TenantSettings;
import com.prosup.proinsight.infrastructure.persistence.document.TenantType;
import com.prosup.proinsight.infrastructure.persistence.document.UsageCounter;

import java.time.Instant;
import java.util.Map;
import java.util.Set;

public record TenantResponse(
        String id,
        TenantType type,
        String name,
        String slug,
        String documentNumber,
        String razaoSocial,
        String ownerId,
        boolean active,
        String activePlanKey,
        TenantBranding branding,
        TenantContact contact,
        TenantSettings settings,
        Set<String> members,
        Set<TenantEntitlement> tenantEntitlements,
        Map<String, UsageCounter> usageCounters,
        PriceSnapshot priceSnapshot,
        Instant createdAt,
        Instant updatedAt
) {
}
