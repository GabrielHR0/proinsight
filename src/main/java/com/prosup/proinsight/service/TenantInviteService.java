package com.prosup.proinsight.service;

import com.prosup.proinsight.api.dto.request.CreateInviteRequest;
import com.prosup.proinsight.api.dto.response.TenantInviteResponse;
import com.prosup.proinsight.api.dto.response.TenantResponse;
import com.prosup.proinsight.bootstrap.RoleInitializer;
import com.prosup.proinsight.domain.enums.FeatureKey;
import com.prosup.proinsight.domain.enums.Permissao;
import com.prosup.proinsight.infrastructure.persistence.document.RoleDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantInviteDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantType;
import com.prosup.proinsight.infrastructure.persistence.document.UserDocument;
import com.prosup.proinsight.infrastructure.persistence.mapper.TenantMapper;
import com.prosup.proinsight.infrastructure.persistence.repository.RoleRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.TenantInviteRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.TenantRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.UserRepository;
import com.prosup.proinsight.infrastructure.transaction.MongoTransactionExecutor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;

@Service
public class TenantInviteService {

    private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int CODE_LENGTH = 8;
    private static final int MAX_CODE_RETRIES = 5;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final TenantInviteRepository tenantInviteRepository;
    private final TenantRepository tenantRepository;
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final UserPermissionService userPermissionService;
    private final MongoTransactionExecutor transactionExecutor;
    private final MongoTemplate mongoTemplate;
    private final TenantMapper tenantMapper;

    public TenantInviteService(TenantInviteRepository tenantInviteRepository,
                               TenantRepository tenantRepository,
                               UserRepository userRepository,
                               RoleRepository roleRepository,
                               UserPermissionService userPermissionService,
                               MongoTransactionExecutor transactionExecutor,
                               MongoTemplate mongoTemplate,
                               TenantMapper tenantMapper) {
        this.tenantInviteRepository = tenantInviteRepository;
        this.tenantRepository = tenantRepository;
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.userPermissionService = userPermissionService;
        this.transactionExecutor = transactionExecutor;
        this.mongoTemplate = mongoTemplate;
        this.tenantMapper = tenantMapper;
    }

    public TenantInviteResponse createInvite(String tenantId, String actorUserId, CreateInviteRequest request) {
        TenantDocument tenant = tenantRepository.findById(tenantId)
                .orElseThrow(() -> new NoSuchElementException("Tenant não encontrado: " + tenantId));
        if (!tenant.isActive()) {
            throw new IllegalStateException("Organização inativa");
        }
        if (tenant.getType() == TenantType.PERSONAL_AUTONOMO) {
            throw new IllegalStateException("Organizações do tipo PERSONAL_AUTONOMO não podem criar convites de equipe");
        }
        Instant now = Instant.now();
        if (!tenant.hasFeature(FeatureKey.SEATS.getKey(), now)) {
            throw new IllegalStateException("Organização não possui plano ativo com suporte a equipe (seats)");
        }
        Long seatLimit = tenant.getEffectiveLimit(FeatureKey.SEATS.getKey(), now);
        if (seatLimit != null && seatLimit <= 1) {
            throw new IllegalStateException("Plano atual permite apenas 1 assento e não suporta convites de equipe");
        }

        String roleId = (request != null && request.roleId() != null && !request.roleId().isBlank())
                ? request.roleId().trim()
                : RoleInitializer.ROLE_EVALUATOR_ID;

        RoleDocument role = roleRepository.findById(roleId)
                .orElseThrow(() -> new IllegalArgumentException("Role inválida: " + roleId));
        if (role.getPermissoes() != null && role.getPermissoes().contains(Permissao.SUPER_ADMIN)) {
            throw new IllegalArgumentException("Não é permitido criar convites com permissão SUPER_ADMIN");
        }

        int maxUses = (request != null && request.maxUses() != null) ? request.maxUses() : 1;
        int expiresInHours = (request != null && request.expiresInHours() != null) ? request.expiresInHours() : 72;
        Instant expiresAt = Instant.now().plus(Duration.ofHours(expiresInHours));

        for (int attempt = 0; attempt < MAX_CODE_RETRIES; attempt++) {
            String code = generateUniqueCode();
            var doc = new TenantInviteDocument();
            doc.setCode(code);
            doc.setTenantId(tenant.getId());
            doc.setTenantName(tenant.getName());
            doc.setRoleId(roleId);
            doc.setCreatedByUserId(actorUserId);
            doc.setMaxUses(maxUses);
            doc.setUsedCount(0);
            doc.setExpiresAt(expiresAt);
            doc.setActive(true);
            try {
                return toResponse(tenantInviteRepository.save(doc));
            } catch (DuplicateKeyException e) {
                if (attempt == MAX_CODE_RETRIES - 1) {
                    throw new IllegalStateException("Não foi possível gerar um código de convite único", e);
                }
            }
        }
        throw new IllegalStateException("Não foi possível gerar um código de convite único");
    }

    public List<TenantInviteResponse> listInvites(String tenantId) {
        if (!tenantRepository.existsById(tenantId)) {
            throw new NoSuchElementException("Tenant não encontrado: " + tenantId);
        }
        return tenantInviteRepository.findByTenantIdOrderByCreatedAtDesc(tenantId).stream()
                .map(TenantInviteService::toResponse)
                .toList();
    }

    public void revokeInvite(String tenantId, String inviteId) {
        TenantInviteDocument invite = tenantInviteRepository.findById(inviteId)
                .orElseThrow(() -> new NoSuchElementException("Convite não encontrado: " + inviteId));
        if (!tenantId.equals(invite.getTenantId())) {
            throw new NoSuchElementException("Convite não encontrado: " + inviteId);
        }
        invite.setActive(false);
        tenantInviteRepository.save(invite);
    }

    public TenantResponse acceptInvite(String userId, String rawCode) {
        if (rawCode == null || rawCode.isBlank()) {
            throw new IllegalArgumentException("Código de convite é obrigatório");
        }
        String code = rawCode.trim().toUpperCase(Locale.ROOT);

        TenantDocument savedTenant = transactionExecutor.execute(() -> {
            TenantInviteDocument invite = tenantInviteRepository.findByCode(code)
                    .orElseThrow(() -> new NoSuchElementException("Código de convite não encontrado"));

            Instant now = Instant.now();
            if (!invite.isActive()) {
                throw new IllegalStateException("Este código de convite foi revogado");
            }
            if (invite.getExpiresAt() != null && invite.getExpiresAt().isBefore(now)) {
                throw new IllegalStateException("Este código de convite expirou");
            }
            if (invite.getUsedCount() >= invite.getMaxUses()) {
                throw new IllegalStateException("Este código de convite já atingiu o limite máximo de usos");
            }

            TenantDocument tenant = tenantRepository.findById(invite.getTenantId())
                    .orElseThrow(() -> new IllegalStateException("Organização do convite não encontrada"));
            if (!tenant.isActive()) {
                throw new IllegalStateException("Organização inativa");
            }
            if (tenant.getType() == TenantType.PERSONAL_AUTONOMO) {
                throw new IllegalStateException("Organizações do tipo PERSONAL_AUTONOMO não aceitam membros");
            }

            if (invite.getRoleId() != null) {
                roleRepository.findById(invite.getRoleId()).ifPresent(role -> {
                    if (role.getPermissoes() != null && role.getPermissoes().contains(Permissao.SUPER_ADMIN)) {
                        throw new IllegalArgumentException(
                                "Não é permitido aceitar convites com permissão SUPER_ADMIN");
                    }
                });
            }

            UserDocument user = userRepository.findById(userId)
                    .orElseThrow(() -> new NoSuchElementException("Usuário não encontrado: " + userId));

            if (userId.equals(tenant.getOwnerId())
                    || (tenant.getMembers() != null && tenant.getMembers().contains(userId))
                    || (user.getAcademiaRoles() != null && user.getAcademiaRoles().containsKey(tenant.getId()))) {
                throw new IllegalStateException("Você já faz parte desta organização");
            }

            if (!tenant.hasFeature(FeatureKey.SEATS.getKey(), now)) {
                throw new IllegalStateException("A organização não possui plano ativo com suporte a novos membros (seats)");
            }
            Long seatLimit = tenant.getEffectiveLimit(FeatureKey.SEATS.getKey(), now);
            int currentMembers = tenant.getMembers() != null ? tenant.getMembers().size() : 0;
            if (seatLimit != null && (seatLimit <= 1 || currentMembers >= seatLimit)) {
                throw new IllegalStateException("Limite de membros da equipe (" + seatLimit + ") atingido para esta organização");
            }

            Query query = Query.query(new Criteria().andOperator(
                    Criteria.where("_id").is(invite.getId()),
                    Criteria.where("active").is(true),
                    Criteria.where("usedCount").lt(invite.getMaxUses()),
                    new Criteria().orOperator(
                            Criteria.where("expiresAt").is(null),
                            Criteria.where("expiresAt").gt(now)
                    )
            ));
            Update update = new Update()
                    .inc("usedCount", 1)
                    .set("updatedAt", now);
            TenantInviteDocument updatedInvite = mongoTemplate.findAndModify(
                    query,
                    update,
                    FindAndModifyOptions.options().returnNew(true),
                    TenantInviteDocument.class);
            if (updatedInvite == null) {
                throw new IllegalStateException("Código de convite inválido, expirado ou sem usos disponíveis");
            }

            Set<String> members = tenant.getMembers() != null
                    ? new HashSet<>(tenant.getMembers()) : new HashSet<>();
            members.add(userId);
            tenant.setMembers(members);
            TenantDocument persistedTenant = tenantRepository.save(tenant);

            Set<String> tenantIds = user.getTenantIds() != null
                    ? new HashSet<>(user.getTenantIds()) : new HashSet<>();
            tenantIds.add(persistedTenant.getId());
            user.setTenantIds(tenantIds);

            Map<String, Set<String>> academiaRoles = user.getAcademiaRoles() != null
                    ? new HashMap<>(user.getAcademiaRoles()) : new HashMap<>();
            Set<String> rolesForTenant = academiaRoles.get(persistedTenant.getId()) != null
                    ? new HashSet<>(academiaRoles.get(persistedTenant.getId())) : new HashSet<>();
            rolesForTenant.add(invite.getRoleId());
            academiaRoles.put(persistedTenant.getId(), rolesForTenant);
            user.setAcademiaRoles(academiaRoles);

            userRepository.save(user);
            return persistedTenant;
        });

        userPermissionService.evict(userId);
        return tenantMapper.toResponse(savedTenant);
    }

    private String generateUniqueCode() {
        for (int attempt = 0; attempt < MAX_CODE_RETRIES; attempt++) {
            String candidate = randomCode();
            if (!tenantInviteRepository.existsByCode(candidate)) {
                return candidate;
            }
        }
        return randomCode();
    }

    private static String randomCode() {
        StringBuilder sb = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            sb.append(CODE_ALPHABET.charAt(RANDOM.nextInt(CODE_ALPHABET.length())));
        }
        return sb.toString();
    }

    public static TenantInviteResponse toResponse(TenantInviteDocument doc) {
        return new TenantInviteResponse(
                doc.getId(),
                doc.getCode(),
                doc.getTenantId(),
                doc.getTenantName(),
                doc.getRoleId(),
                doc.getCreatedByUserId(),
                doc.getMaxUses(),
                doc.getUsedCount(),
                doc.getExpiresAt(),
                doc.isActive(),
                doc.getCreatedAt()
        );
    }
}
