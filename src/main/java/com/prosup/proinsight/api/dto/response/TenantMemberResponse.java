package com.prosup.proinsight.api.dto.response;

import java.util.Map;
import java.util.Set;

public record TenantMemberResponse(
        String id,
        String userName,
        String email,
        boolean owner,
        boolean active,
        Set<String> roleIds,
        Map<String, String> roleNames
) {
}
