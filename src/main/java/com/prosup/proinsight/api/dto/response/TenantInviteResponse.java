package com.prosup.proinsight.api.dto.response;

import java.time.Instant;

public record TenantInviteResponse(
        String id,
        String code,
        String tenantId,
        String tenantName,
        String roleId,
        String createdByUserId,
        int maxUses,
        int usedCount,
        Instant expiresAt,
        boolean active,
        Instant createdAt
) {
}
