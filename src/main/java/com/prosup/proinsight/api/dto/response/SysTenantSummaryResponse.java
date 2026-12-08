package com.prosup.proinsight.api.dto.response;

import com.prosup.proinsight.infrastructure.persistence.document.PriceSnapshot;
import com.prosup.proinsight.infrastructure.persistence.document.TenantEntitlement;
import com.prosup.proinsight.infrastructure.persistence.document.TenantType;
import com.prosup.proinsight.infrastructure.persistence.document.UsageCounter;

import java.time.Instant;
import java.util.Map;
import java.util.Set;

public record SysTenantSummaryResponse(
        String id,
        String name,
        TenantType type,
        String slug,
        String documentNumber,
        boolean active,
        String activePlanKey,
        String ownerId,
        String ownerName,
        String ownerEmail,
        int membersCount,
        long clientesCount,
        Set<TenantEntitlement> entitlements,
        Map<String, UsageCounter> usageCounters,
        PriceSnapshot priceSnapshot,
        Instant createdAt
) {
}
