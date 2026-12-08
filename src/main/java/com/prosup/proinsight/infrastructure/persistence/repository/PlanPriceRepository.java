package com.prosup.proinsight.infrastructure.persistence.repository;

import com.prosup.proinsight.infrastructure.persistence.document.PlanPriceDocument;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface PlanPriceRepository extends MongoRepository<PlanPriceDocument, String> {

    List<PlanPriceDocument> findByPlanIdAndActiveTrue(String planId);

    List<PlanPriceDocument> findByActiveTrue();

    Optional<PlanPriceDocument> findByIdAndActiveTrue(String id);
}
