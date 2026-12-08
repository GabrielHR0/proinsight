package com.prosup.proinsight.infrastructure.persistence.repository;

import com.prosup.proinsight.infrastructure.persistence.document.TenantDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantType;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface TenantRepository extends MongoRepository<TenantDocument, String> {

    List<TenantDocument> findByOwnerId(String ownerId);

    List<TenantDocument> findByOwnerIdIn(List<String> ownerIds);

    List<TenantDocument> findByMembersIn(Collection<String> memberIds);

    Optional<TenantDocument> findBySlug(String slug);

    Optional<TenantDocument> findByDocumentNumber(String documentNumber);

    boolean existsBySlug(String slug);

    boolean existsByDocumentNumber(String documentNumber);

    List<TenantDocument> findByMembersContaining(String userId);

    List<TenantDocument> findByType(TenantType type);

    boolean existsByIdAndOwnerId(String id, String ownerId);
}
