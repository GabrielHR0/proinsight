package com.prosup.proinsight.infrastructure.persistence.repository;

import com.prosup.proinsight.infrastructure.persistence.document.PlanDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantType;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface PlanRepository extends MongoRepository<PlanDocument, String> {

    List<PlanDocument> findByActiveTrue();

    @Query("{ 'active': true, $or: [ { 'targetType': ?0 }, { 'targetType': null } ] }")
    List<PlanDocument> findByTargetTypeAndActiveTrue(TenantType targetType);

    Optional<PlanDocument> findByIdAndActiveTrue(String id);
}
