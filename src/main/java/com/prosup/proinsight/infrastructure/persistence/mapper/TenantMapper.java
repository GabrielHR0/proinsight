package com.prosup.proinsight.infrastructure.persistence.mapper;

import com.prosup.proinsight.api.dto.response.TenantResponse;
import com.prosup.proinsight.infrastructure.persistence.document.TenantDocument;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;

@Component
public class TenantMapper {

    public TenantResponse toResponse(TenantDocument doc) {
        if (doc == null) {
            return null;
        }
        return new TenantResponse(
                doc.getId(),
                doc.getType(),
                doc.getName(),
                doc.getSlug(),
                doc.getDocumentNumber(),
                doc.getRazaoSocial(),
                doc.getOwnerId(),
                doc.isActive(),
                doc.getActivePlanKey(),
                doc.getBranding(),
                doc.getContact(),
                doc.getSettings(),
                doc.getMembers() != null ? Set.copyOf(doc.getMembers()) : Set.of(),
                doc.getTenantEntitlements() != null ? Set.copyOf(doc.getTenantEntitlements()) : Set.of(),
                doc.getUsageCounters() != null ? Map.copyOf(doc.getUsageCounters()) : Map.of(),
                doc.getPriceSnapshot(),
                doc.getCreatedAt(),
                doc.getUpdatedAt()
        );
    }
}
