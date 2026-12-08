package com.prosup.proinsight.service;

import com.prosup.proinsight.api.dto.request.AcademiaRequest;
import com.prosup.proinsight.api.dto.request.MinhaAcademiaRequest;
import com.prosup.proinsight.api.dto.response.AcademiaResponse;
import com.prosup.proinsight.bootstrap.PlanInitializer;
import com.prosup.proinsight.bootstrap.RoleInitializer;
import com.prosup.proinsight.domain.enums.FeatureKey;
import com.prosup.proinsight.domain.model.Endereco;
import com.prosup.proinsight.domain.util.DocumentNumberUtils;
import com.prosup.proinsight.infrastructure.persistence.document.AcademiaDocument;
import com.prosup.proinsight.infrastructure.persistence.document.EntitlementSource;
import com.prosup.proinsight.infrastructure.persistence.document.TenantContact;
import com.prosup.proinsight.infrastructure.persistence.document.TenantDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantEntitlement;
import com.prosup.proinsight.infrastructure.persistence.document.TenantSettings;
import com.prosup.proinsight.infrastructure.persistence.document.TenantType;
import com.prosup.proinsight.infrastructure.persistence.document.UserDocument;
import com.prosup.proinsight.infrastructure.persistence.mapper.AcademiaMapper;
import com.prosup.proinsight.infrastructure.persistence.repository.AcademiaRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.TenantRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.UserRepository;
import com.prosup.proinsight.infrastructure.transaction.MongoTransactionExecutor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

@Service
public class AcademiaService {

    private final AcademiaRepository repo;
    private final UserRepository userRepo;
    private final AcademiaMapper mapper;

    @Autowired(required = false)
    private TenantRepository tenantRepository;

    @Autowired(required = false)
    private UserPermissionService userPermissionService;

    @Autowired(required = false)
    private MongoTransactionExecutor transactionExecutor;

    @Autowired(required = false)
    @Lazy
    private TenantService tenantService;

    public void setTenantRepository(TenantRepository tenantRepository) {
        this.tenantRepository = tenantRepository;
    }

    public void setUserPermissionService(UserPermissionService userPermissionService) {
        this.userPermissionService = userPermissionService;
    }

    public void setTransactionExecutor(MongoTransactionExecutor transactionExecutor) {
        this.transactionExecutor = transactionExecutor;
    }

    public void setTenantService(TenantService tenantService) {
        this.tenantService = tenantService;
    }

    public AcademiaService(AcademiaRepository repo, UserRepository userRepo, AcademiaMapper mapper) {
        this.repo = repo;
        this.userRepo = userRepo;
        this.mapper = mapper;
    }

    public AcademiaResponse create(AcademiaRequest request) {
        if (tenantRepository == null) {
            if (!userRepo.existsById(request.getOwnerId())) {
                throw new NoSuchElementException("User not found: " + request.getOwnerId());
            }
            var doc = mapper.toDocument(request);
            var saved = repo.save(doc);
            return mapper.toResponse(saved);
        }

        UserDocument owner = userRepo.findById(request.getOwnerId())
                .orElseThrow(() -> new NoSuchElementException("User not found: " + request.getOwnerId()));

        String normalizedCnpj = DocumentNumberUtils.normalizeDigits(request.getCnpj());
        if (normalizedCnpj != null && tenantRepository.existsByDocumentNumber(normalizedCnpj)) {
            throw new DuplicateKeyException(
                    "Conflito ao salvar dados. Verifique se já existe um registro com os mesmos dados.");
        }

        String name = request.getNomeFantasia() != null ? request.getNomeFantasia().trim() : null;
        var tenant = new TenantDocument();
        tenant.setType(TenantType.ACADEMIA);
        tenant.setOwnerId(owner.getId());
        tenant.setName(name);
        tenant.setSlug(generateUniqueSlug(name));
        tenant.setDocumentNumber(normalizedCnpj);
        tenant.setRazaoSocial(request.getRazaoSocial());
        tenant.setContact(new TenantContact(null, request.getTelefone(), toEndereco(request.getEndereco())));
        tenant.setSettings(new TenantSettings(true, false));
        tenant.setActive(true);
        tenant.setMembers(new HashSet<>(Set.of(owner.getId())));
        tenant.setActivePlanKey(PlanInitializer.PLAN_BETA);

        Instant trialExpiresAt = Instant.now().plus(Duration.ofDays(90));
        Set<TenantEntitlement> entitlements = new HashSet<>();
        entitlements.add(new TenantEntitlement(FeatureKey.CLIENTES.getKey(), 100L, EntitlementSource.TRIAL, trialExpiresAt));
        entitlements.add(new TenantEntitlement(FeatureKey.AVALIACOES_MES.getKey(), 500L, EntitlementSource.TRIAL, trialExpiresAt));
        entitlements.add(new TenantEntitlement(FeatureKey.SEATS.getKey(), 5L, EntitlementSource.TRIAL, trialExpiresAt));
        tenant.setTenantEntitlements(entitlements);

        TenantDocument savedTenant = executeInTx(() -> {
            TenantDocument persisted = tenantRepository.save(tenant);

            Set<String> tenantIds = owner.getTenantIds() != null
                    ? new HashSet<>(owner.getTenantIds()) : new HashSet<>();
            tenantIds.add(persisted.getId());
            owner.setTenantIds(tenantIds);

            Map<String, Set<String>> academiaRoles = owner.getAcademiaRoles() != null
                    ? new HashMap<>(owner.getAcademiaRoles()) : new HashMap<>();
            Set<String> ownerRoles = academiaRoles.get(persisted.getId()) != null
                    ? new HashSet<>(academiaRoles.get(persisted.getId())) : new HashSet<>();
            ownerRoles.add(RoleInitializer.ROLE_ADMIN_ID);
            academiaRoles.put(persisted.getId(), ownerRoles);
            owner.setAcademiaRoles(academiaRoles);

            userRepo.save(owner);
            return persisted;
        });

        if (userPermissionService != null) {
            userPermissionService.evict(owner.getId());
        }
        return toAcademiaResponse(savedTenant);
    }

    public List<AcademiaResponse> findByOwnerId(String ownerId) {
        if (tenantRepository == null) {
            return repo.findByOwnerId(ownerId).stream()
                    .map(mapper::toResponse)
                    .toList();
        }
        Map<String, AcademiaResponse> merged = new LinkedHashMap<>();
        for (TenantDocument t : tenantRepository.findByOwnerId(ownerId)) {
            if (t.getType() == TenantType.ACADEMIA) {
                merged.put(t.getId(), toAcademiaResponse(t));
            }
        }
        for (AcademiaDocument legacy : repo.findByOwnerId(ownerId)) {
            merged.putIfAbsent(legacy.getId(), mapper.toResponse(legacy));
        }
        return List.copyOf(merged.values());
    }

    public List<AcademiaResponse> findByOwnerIdIn(List<String> ownerIds) {
        if (tenantRepository == null) {
            return repo.findByOwnerIdIn(ownerIds).stream()
                    .map(mapper::toResponse)
                    .toList();
        }
        Map<String, AcademiaResponse> merged = new LinkedHashMap<>();
        for (TenantDocument t : tenantRepository.findByOwnerIdIn(ownerIds)) {
            if (t.getType() == TenantType.ACADEMIA) {
                merged.put(t.getId(), toAcademiaResponse(t));
            }
        }
        for (AcademiaDocument legacy : repo.findByOwnerIdIn(ownerIds)) {
            merged.putIfAbsent(legacy.getId(), mapper.toResponse(legacy));
        }
        return List.copyOf(merged.values());
    }

    public AcademiaResponse findById(String id) {
        if (tenantRepository != null) {
            var fromTenant = tenantRepository.findById(id)
                    .filter(t -> t.getType() == TenantType.ACADEMIA)
                    .map(this::toAcademiaResponse);
            if (fromTenant.isPresent()) {
                return fromTenant.get();
            }
        }
        return repo.findById(id)
                .map(mapper::toResponse)
                .orElseThrow(() -> new NoSuchElementException("Academia não encontrada"));
    }

    public AcademiaResponse update(String id, AcademiaRequest request) {
        if (tenantRepository != null) {
            var tenantOpt = tenantRepository.findById(id);
            if (tenantOpt.isPresent()) {
                TenantDocument tenant = tenantOpt.get();
                if (tenant.getType() != TenantType.ACADEMIA) {
                    throw new NoSuchElementException("Academia não encontrada");
                }
                if (!tenant.isActive()) {
                    throw new IllegalStateException("Organização inativa");
                }
                String normalizedCnpj = DocumentNumberUtils.normalizeDigits(request.getCnpj());
                if (request.getCnpj() != null && !DocumentNumberUtils.isValidCnpj(normalizedCnpj)) {
                    throw new IllegalArgumentException("CNPJ inválido para ACADEMIA");
                }
                if (normalizedCnpj != null) {
                    tenantRepository.findByDocumentNumber(normalizedCnpj)
                            .filter(existing -> !existing.getId().equals(id))
                            .ifPresent(existing -> {
                                throw new DuplicateKeyException(
                                        "Conflito ao salvar dados. Verifique se já existe um registro com os mesmos dados.");
                            });
                }
                if (request.getNomeFantasia() != null && !request.getNomeFantasia().isBlank()) {
                    tenant.setName(request.getNomeFantasia().trim());
                }
                if (request.getRazaoSocial() != null) {
                    tenant.setRazaoSocial(request.getRazaoSocial());
                }
                if (normalizedCnpj != null) {
                    tenant.setDocumentNumber(normalizedCnpj);
                }
                TenantContact contact = tenant.getContact() != null ? tenant.getContact() : new TenantContact();
                if (request.getTelefone() != null) {
                    contact.setPhone(request.getTelefone());
                }
                if (request.getEndereco() != null) {
                    contact.setAddress(toEndereco(request.getEndereco()));
                }
                tenant.setContact(contact);
                return toAcademiaResponse(tenantRepository.save(tenant));
            }
        }

        var document = repo.findById(id)
                .orElseThrow(() -> new NoSuchElementException("Academia não encontrada"));
        String preservedOwnerId = document.getOwnerId();
        var newDocument = mapper.toDocument(request);
        newDocument.setId(document.getId());
        newDocument.setOwnerId(preservedOwnerId);

        if (tenantRepository != null && newDocument.getCnpj() != null) {
            tenantRepository.findByDocumentNumber(newDocument.getCnpj())
                    .filter(existing -> !existing.getId().equals(id))
                    .ifPresent(existing -> {
                        throw new DuplicateKeyException(
                                "Conflito ao salvar dados. Verifique se já existe um registro com os mesmos dados.");
                    });
        }

        return mapper.toResponse(repo.save(newDocument));
    }

    public AcademiaResponse findFirstByOwnerId(String ownerId) {
        return findByOwnerId(ownerId).stream().findFirst().orElse(null);
    }

    public AcademiaResponse updateFromSelf(String academiaId, MinhaAcademiaRequest request) {
        if (tenantRepository != null) {
            var tenantOpt = tenantRepository.findById(academiaId);
            if (tenantOpt.isPresent()) {
                TenantDocument tenant = tenantOpt.get();
                if (tenant.getType() != TenantType.ACADEMIA) {
                    throw new NoSuchElementException("Academia não encontrada");
                }
                if (!tenant.isActive()) {
                    throw new IllegalStateException("Organização inativa");
                }
                if (request.getCnpj() != null) {
                    String normalizedCnpj = DocumentNumberUtils.normalizeDigits(request.getCnpj());
                    if (!DocumentNumberUtils.isValidCnpj(normalizedCnpj)) {
                        throw new IllegalArgumentException("CNPJ inválido para ACADEMIA");
                    }
                    if (normalizedCnpj != null) {
                        tenantRepository.findByDocumentNumber(normalizedCnpj)
                                .filter(existing -> !existing.getId().equals(academiaId))
                                .ifPresent(existing -> {
                                    throw new DuplicateKeyException(
                                            "Conflito ao salvar dados. Verifique se já existe um registro com os mesmos dados.");
                                });
                    }
                    tenant.setDocumentNumber(normalizedCnpj);
                }
                tenant.setName(request.getNomeFantasia());
                if (request.getRazaoSocial() != null) {
                    tenant.setRazaoSocial(request.getRazaoSocial());
                }
                TenantContact contact = tenant.getContact() != null ? tenant.getContact() : new TenantContact();
                if (request.getTelefone() != null) {
                    contact.setPhone(request.getTelefone());
                }
                if (request.getEndereco() != null) {
                    var e = request.getEndereco();
                    contact.setAddress(new Endereco(e.getRua(), e.getNumero(), e.getCidade(), e.getEstado(), e.getCep()));
                }
                tenant.setContact(contact);
                return toAcademiaResponse(tenantRepository.save(tenant));
            }
        }

        var doc = repo.findById(academiaId)
                .orElseThrow(() -> new NoSuchElementException("Academia não encontrada"));

        doc.setNomeFantasia(request.getNomeFantasia());
        if (request.getCnpj() != null) doc.setCnpj(DocumentNumberUtils.normalizeDigits(request.getCnpj()));
        if (request.getRazaoSocial() != null) doc.setRazaoSocial(request.getRazaoSocial());
        if (request.getTelefone() != null) doc.setTelefone(request.getTelefone());

        if (request.getEndereco() != null) {
            var e = request.getEndereco();
            var endereco = new AcademiaDocument.Endereco();
            endereco.setRua(e.getRua());
            endereco.setNumero(e.getNumero());
            endereco.setCidade(e.getCidade());
            endereco.setEstado(e.getEstado());
            endereco.setCep(e.getCep());
            doc.setEndereco(endereco);
        }

        return mapper.toResponse(repo.save(doc));
    }

    public void delete(String id) {
        if (tenantService != null && tenantRepository != null && tenantRepository.existsById(id)) {
            tenantService.delete(id);
            return;
        }
        repo.deleteById(id);
    }

    private <T> T executeInTx(Supplier<T> action) {
        return transactionExecutor != null ? transactionExecutor.execute(action) : action.get();
    }

    private String generateUniqueSlug(String rawName) {
        String base = TenantService.slugify(rawName);
        if (!tenantRepository.existsBySlug(base)) {
            return base;
        }
        return base + "-" + UUID.randomUUID().toString().substring(0, 6);
    }

    private static Endereco toEndereco(AcademiaRequest.EnderecoRequest er) {
        if (er == null) {
            return null;
        }
        return new Endereco(er.getRua(), er.getNumero(), er.getCidade(), er.getEstado(), er.getCep());
    }

    private AcademiaResponse toAcademiaResponse(TenantDocument t) {
        AcademiaResponse.EnderecoResponse endereco = null;
        if (t.getContact() != null && t.getContact().getAddress() != null) {
            Endereco ed = t.getContact().getAddress();
            endereco = new AcademiaResponse.EnderecoResponse(
                    ed.getRua(), ed.getNumero(), ed.getCidade(), ed.getEstado(), ed.getCep());
        }
        String telefone = t.getContact() != null ? t.getContact().getPhone() : null;
        return new AcademiaResponse(
                t.getId(),
                t.getOwnerId(),
                t.getName(),
                t.getRazaoSocial(),
                t.getDocumentNumber(),
                endereco,
                telefone,
                t.getCreatedAt(),
                t.getUpdatedAt());
    }
}
