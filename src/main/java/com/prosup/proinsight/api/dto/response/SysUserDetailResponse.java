package com.prosup.proinsight.api.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

public record SysUserDetailResponse(
        String id,
        String userName,
        String email,
        boolean active,
        String cref,
        String cpf,
        Instant createdAt,
        Instant updatedAt,
        Map<String, Set<String>> academiaRoles,
        List<SysTenantSummaryResponse> ownedTenants,
        List<SysTenantSummaryResponse> memberTenants
) {
}
