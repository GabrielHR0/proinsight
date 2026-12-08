package com.prosup.proinsight.service;

import com.prosup.proinsight.domain.enums.FeatureKey;
import com.prosup.proinsight.domain.enums.Permissao;
import com.prosup.proinsight.domain.model.User;
import com.prosup.proinsight.domain.util.DocumentNumberUtils;
import com.prosup.proinsight.infrastructure.persistence.document.TenantDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantType;
import com.prosup.proinsight.infrastructure.persistence.mapper.UserMapper;
import com.prosup.proinsight.infrastructure.persistence.repository.RoleRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.TenantRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.UserRepository;
import com.prosup.proinsight.infrastructure.transaction.MongoTransactionExecutor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;

@Service
public class UserService {

    private final UserRepository userRepo;
    private final RoleRepository roleRepo;
    private final PasswordEncoder passwordEncoder;
    private final EntitlementService entitlementService;
    private final TenantRepository tenantRepository;
    private final MongoTransactionExecutor transactionExecutor;

    @Autowired
    public UserService(
            UserRepository userRepo,
            RoleRepository roleRepo,
            PasswordEncoder passwordEncoder,
            @Autowired(required = false) EntitlementService entitlementService,
            @Autowired(required = false) TenantRepository tenantRepository,
            @Autowired(required = false) MongoTransactionExecutor transactionExecutor) {
        this.userRepo = userRepo;
        this.roleRepo = roleRepo;
        this.passwordEncoder = passwordEncoder;
        this.entitlementService = entitlementService;
        this.tenantRepository = tenantRepository;
        this.transactionExecutor = transactionExecutor;
    }

    public UserService(
            UserRepository userRepo,
            RoleRepository roleRepo,
            PasswordEncoder passwordEncoder,
            EntitlementService entitlementService,
            TenantRepository tenantRepository) {
        this(userRepo, roleRepo, passwordEncoder, entitlementService, tenantRepository, null);
    }

    public UserService(
            UserRepository userRepo,
            RoleRepository roleRepo,
            PasswordEncoder passwordEncoder) {
        this(userRepo, roleRepo, passwordEncoder, null, null, null);
    }

    public User register(String userName, String email, String plainPassword,
                         Map<String, Set<String>> academiaRoles,
                         String cref, String cpf) {
        String pwHash = passwordEncoder.encode(plainPassword == null ? "" : plainPassword);

        validateRoles(academiaRoles);

        String normalizedCpf = DocumentNumberUtils.normalizeDigits(cpf);
        if (normalizedCpf != null && userRepo.findByCpf(normalizedCpf).isPresent()) {
            throw new DuplicateKeyException(
                    "Conflito ao salvar dados. Verifique se já existe um registro com os mesmos dados.");
        }

        var doc = UserMapper.toDocument(userName, email, pwHash, academiaRoles);

        // Sincroniza academiaIds com as chaves de academiaRoles
        if (academiaRoles != null) {
            for (String academiaId : academiaRoles.keySet()) {
                doc.addAcademiaId(academiaId);
            }
        }

        if (cref != null && !cref.isBlank()) {
            doc.setCref(cref.trim());
        }
        if (normalizedCpf != null) {
            doc.setCpf(normalizedCpf);
        }

        var saved = executeInTx(() -> {
            List<TenantDocument> tenantsToSync = new ArrayList<>();
            if (academiaRoles != null && !academiaRoles.isEmpty() && tenantRepository != null) {
                Instant now = Instant.now();
                for (String tId : academiaRoles.keySet()) {
                    TenantDocument tenant = tenantRepository.findById(tId)
                            .orElseThrow(() -> new NoSuchElementException("Tenant não encontrado: " + tId));
                    if (!tenant.isActive()) {
                        throw new IllegalStateException("Organização inativa: " + tId);
                    }
                    if (tenant.getType() == TenantType.PERSONAL_AUTONOMO) {
                        throw new IllegalStateException(
                                "Organizações do tipo PERSONAL_AUTONOMO não permitem adicionar usuários/equipe");
                    }
                    if (!tenant.hasFeature(FeatureKey.SEATS.getKey(), now)) {
                        throw new IllegalStateException(
                                "Organização não possui plano ativo com suporte a usuários/equipe (seats): " + tId);
                    }
                    Long seatLimit = tenant.getEffectiveLimit(FeatureKey.SEATS.getKey(), now);
                    int currentMembers = tenant.getMembers() != null ? tenant.getMembers().size() : 0;
                    if (seatLimit != null && (seatLimit <= 1 || currentMembers >= seatLimit)) {
                        throw new IllegalStateException(
                                "Limite de assentos/usuários (SEATS) atingido para a academia/tenant: " + tId);
                    }
                    tenantsToSync.add(tenant);
                }
            } else if (academiaRoles != null && !academiaRoles.isEmpty() && entitlementService != null) {
                for (String tId : academiaRoles.keySet()) {
                    if (!entitlementService.canAddSeat(tId)) {
                        throw new IllegalStateException(
                                "Limite de assentos/usuários (SEATS) atingido para a academia/tenant: " + tId);
                    }
                }
            }

            var persistedUser = userRepo.save(doc);
            for (TenantDocument tenant : tenantsToSync) {
                Set<String> members = tenant.getMembers() != null
                        ? new HashSet<>(tenant.getMembers()) : new HashSet<>();
                if (members.add(persistedUser.getId())) {
                    tenant.setMembers(members);
                    tenantRepository.save(tenant);
                }
            }
            return persistedUser;
        });

        return UserMapper.toDomain(saved);
    }

    private <T> T executeInTx(java.util.function.Supplier<T> action) {
        return transactionExecutor != null ? transactionExecutor.execute(action) : action.get();
    }

    private void validateRoles(Map<String, Set<String>> academiaRoles) {
        if (academiaRoles == null) {
            return;
        }

        Set<String> roleIds = new LinkedHashSet<>();
        for (Set<String> rolesDaAcademia : academiaRoles.values()) {
            if (rolesDaAcademia != null) {
                for (String rid : rolesDaAcademia) {
                    if (rid == null) {
                        throw new IllegalArgumentException("Role id not found: null");
                    }
                    roleIds.add(rid);
                }
            }
        }

        if (roleIds.isEmpty()) {
            return;
        }

        // Uma única consulta para todos os ids, em vez de um existsById por role.
        Set<String> encontrados = new HashSet<>();
        for (var role : roleRepo.findAllById(roleIds)) {
            if (role.getPermissoes() != null && role.getPermissoes().contains(Permissao.SUPER_ADMIN)) {
                throw new IllegalArgumentException(
                        "Não é permitido atribuir role com permissão SUPER_ADMIN: " + role.getId());
            }
            encontrados.add(role.getId());
        }

        for (String rid : roleIds) {
            if (!encontrados.contains(rid)) {
                throw new IllegalArgumentException("Role id not found: " + rid);
            }
        }
    }

    public Optional<User> findById(String id) {
        return userRepo.findById(id).map(UserMapper::toDomain);
    }
}
