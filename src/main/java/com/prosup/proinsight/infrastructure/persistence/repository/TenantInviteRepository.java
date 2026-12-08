package com.prosup.proinsight.infrastructure.persistence.repository;

import com.prosup.proinsight.infrastructure.persistence.document.TenantInviteDocument;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface TenantInviteRepository extends MongoRepository<TenantInviteDocument, String> {

    Optional<TenantInviteDocument> findByCode(String code);

    boolean existsByCode(String code);

    List<TenantInviteDocument> findByTenantIdOrderByCreatedAtDesc(String tenantId);

    void deleteByTenantId(String tenantId);
}
