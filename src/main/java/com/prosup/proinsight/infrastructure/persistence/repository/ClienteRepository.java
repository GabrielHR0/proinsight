package com.prosup.proinsight.infrastructure.persistence.repository;

import com.prosup.proinsight.infrastructure.persistence.document.ClienteDocument;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ClienteRepository extends MongoRepository<ClienteDocument, String> {
    List<ClienteDocument> findByAcademiaId(String academiaId);
    Page<ClienteDocument> findByAcademiaId(String academiaId, Pageable pageable);
    List<ClienteDocument> findByAvaliadorId(String avaliadorId);
    Page<ClienteDocument> findByAvaliadorId(String avaliadorId, Pageable pageable);
    List<ClienteDocument> findByAvaliadorIdAndAcademiaId(String avaliadorId, String academiaId);
    Page<ClienteDocument> findByAvaliadorIdAndAcademiaId(String avaliadorId, String academiaId, Pageable pageable);
    long countByAcademiaId(String academiaId);
    Optional<ClienteDocument> findByAcademiaIdAndCpf(String academiaId, String cpf);
    boolean existsByAcademiaIdAndCpf(String academiaId, String cpf);
}
