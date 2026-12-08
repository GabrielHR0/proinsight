package com.prosup.proinsight.infrastructure.persistence.repository;

import com.prosup.proinsight.infrastructure.persistence.document.ClienteDocument;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ClienteRepository extends MongoRepository<ClienteDocument, String> {
    List<ClienteDocument> findByAcademiaId(String academiaId);
    List<ClienteDocument> findByAvaliadorId(String avaliadorId);
    List<ClienteDocument> findByAvaliadorIdAndAcademiaId(String avaliadorId, String academiaId);
    long countByAcademiaId(String academiaId);
    Optional<ClienteDocument> findByAcademiaIdAndCpf(String academiaId, String cpf);
    boolean existsByAcademiaIdAndCpf(String academiaId, String cpf);
}
