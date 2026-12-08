package com.prosup.proinsight.api.dto.response;

import java.time.Instant;
import java.util.Map;
import java.util.Set;

public record AdminUserResponse(
        String id,
        String userName,
        String email,
        boolean active,
        String cref,
        String cpf,
        Set<String> tenantIds,
        Map<String, Set<String>> academiaRoles,
        Integer failedLoginAttempts,
        Instant lockedUntil,
        Instant createdAt,
        Instant updatedAt
) {
}
