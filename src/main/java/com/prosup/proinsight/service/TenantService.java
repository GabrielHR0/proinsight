package com.prosup.proinsight.service;

import com.prosup.proinsight.api.dto.request.MinhaAcademiaRequest;
import com.prosup.proinsight.api.dto.request.TenantRequest;
import com.prosup.proinsight.api.dto.response.TenantMemberResponse;
import com.prosup.proinsight.api.dto.response.TenantResponse;
import com.prosup.proinsight.bootstrap.PlanInitializer;
import com.prosup.proinsight.bootstrap.RoleInitializer;
import com.prosup.proinsight.domain.enums.FeatureKey;
import com.prosup.proinsight.domain.enums.Permissao;
import com.prosup.proinsight.domain.model.Endereco;
import com.prosup.proinsight.domain.model.PriceCalculationResult;
import com.prosup.proinsight.domain.model.PricingContext;
import com.prosup.proinsight.domain.util.DocumentNumberUtils;
import com.prosup.proinsight.infrastructure.persistence.document.EntitlementSource;
import com.prosup.proinsight.infrastructure.persistence.document.PlanDocument;
import com.prosup.proinsight.infrastructure.persistence.document.PlanPriceDocument;
import com.prosup.proinsight.infrastructure.persistence.document.PriceSnapshot;
import com.prosup.proinsight.infrastructure.persistence.document.RoleDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantBranding;
import com.prosup.proinsight.infrastructure.persistence.document.TenantContact;
import com.prosup.proinsight.infrastructure.persistence.document.TenantDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantEntitlement;
import com.prosup.proinsight.infrastructure.persistence.document.TenantSettings;
import com.prosup.proinsight.infrastructure.persistence.document.TenantType;
import com.prosup.proinsight.infrastructure.persistence.document.UsageCounter;
import com.prosup.proinsight.infrastructure.persistence.document.UserDocument;
import com.prosup.proinsight.infrastructure.persistence.mapper.TenantMapper;
import com.prosup.proinsight.infrastructure.persistence.repository.AcademiaRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.PlanPriceRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.PlanRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.RoleRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.TenantInviteRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.TenantRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.UserRepository;
import com.prosup.proinsight.infrastructure.transaction.MongoTransactionExecutor;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.text.Normalizer;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;

@Service
public class TenantService {

    private final TenantRepository tenantRepository;
    private final UserRepository userRepository;
    private final PlanRepository planRepository;
    private final PlanPriceRepository planPriceRepository;
    private final RoleRepository roleRepository;
    private final UserPermissionService userPermissionService;
    private final MongoTransactionExecutor transactionExecutor;
    private final TenantMapper tenantMapper;

    /**
     * Serializa verificação + incremento de quota por tenant dentro da JVM,
     * evitando lost updates no padrão read-modify-write. As chaves usam weak
     * values para não crescerem indefinidamente. Em múltiplas instâncias ainda
     * é necessário um contador atômico no banco (dívida técnica conhecida).
     */
    private final Cache<String, ReentrantLock> quotaLocks = Caffeine.newBuilder()
            .maximumSize(10_000)
            .weakValues()
            .build();

    @Autowired(required = false)
    private TenantInviteRepository tenantInviteRepository;

    @Autowired(required = false)
    private AcademiaRepository academiaRepository;

    public void setTenantInviteRepository(TenantInviteRepository tenantInviteRepository) {
        this.tenantInviteRepository = tenantInviteRepository;
    }

    public void setAcademiaRepository(AcademiaRepository academiaRepository) {
        this.academiaRepository = academiaRepository;
    }

    public TenantService(TenantRepository tenantRepository,
                         UserRepository userRepository,
                         PlanRepository planRepository,
                         PlanPriceRepository planPriceRepository,
                         RoleRepository roleRepository,
                         UserPermissionService userPermissionService,
                         MongoTransactionExecutor transactionExecutor,
                         TenantMapper tenantMapper) {
        this.tenantRepository = tenantRepository;
        this.userRepository = userRepository;
        this.planRepository = planRepository;
        this.planPriceRepository = planPriceRepository;
        this.roleRepository = roleRepository;
        this.userPermissionService = userPermissionService;
        this.transactionExecutor = transactionExecutor;
        this.tenantMapper = tenantMapper;
    }

    public TenantResponse create(String ownerId, TenantRequest request) {
        if (!userRepository.existsById(ownerId)) {
            throw new NoSuchElementException("User not found: " + ownerId);
        }

        TenantType type = request.type() != null ? request.type() : TenantType.ACADEMIA;
        boolean isAcademia = type == TenantType.ACADEMIA;
        String normalizedDoc = DocumentNumberUtils.normalizeDigits(request.documentNumber());
        if (isAcademia && !DocumentNumberUtils.isValidCnpj(normalizedDoc)) {
            throw new IllegalArgumentException("CNPJ é obrigatório e deve ser válido para ACADEMIA");
        }
        if (normalizedDoc != null && tenantRepository.existsByDocumentNumber(normalizedDoc)) {
            throw new DuplicateKeyException(
                    "Conflito ao salvar dados. Verifique se já existe um registro com os mesmos dados.");
        }

        var doc = new TenantDocument();
        doc.setOwnerId(ownerId);
        doc.setType(type);
        doc.setName(request.name().trim());
        doc.setSlug(generateUniqueSlug(request.name()));
        doc.setDocumentNumber(normalizedDoc);
        doc.setRazaoSocial(normalizeBlank(request.razaoSocial()));
        doc.setContact(new TenantContact(
                normalizeBlank(request.email()),
                normalizeBlank(request.phone()),
                request.address()));
        doc.setBranding(new TenantBranding(
                normalizeBlank(request.logoUrl()),
                normalizeBlank(request.primaryColor()),
                normalizeBlank(request.website())));
        doc.setSettings(new TenantSettings(isAcademia, false));
        doc.setActive(true);
        doc.setMembers(new HashSet<>(Set.of(ownerId)));
        doc.setActivePlanKey(PlanInitializer.PLAN_BETA);

        Instant trialExpiresAt = Instant.now().plus(Duration.ofDays(90));
        Set<TenantEntitlement> entitlements = new HashSet<>();
        entitlements.add(new TenantEntitlement(FeatureKey.CLIENTES.getKey(), 100L, EntitlementSource.TRIAL, trialExpiresAt));
        entitlements.add(new TenantEntitlement(FeatureKey.AVALIACOES_MES.getKey(), 500L, EntitlementSource.TRIAL, trialExpiresAt));
        entitlements.add(new TenantEntitlement(FeatureKey.SEATS.getKey(), isAcademia ? 5L : 1L, EntitlementSource.TRIAL, trialExpiresAt));
        doc.setTenantEntitlements(entitlements);

        TenantDocument saved = transactionExecutor.execute(() -> {
            TenantDocument savedTenant = tenantRepository.save(doc);
            UserDocument owner = userRepository.findById(ownerId)
                    .orElseThrow(() -> new NoSuchElementException("User not found: " + ownerId));

            Set<String> tenantIds = owner.getTenantIds() != null
                    ? new HashSet<>(owner.getTenantIds()) : new HashSet<>();
            tenantIds.add(savedTenant.getId());
            owner.setTenantIds(tenantIds);

            Map<String, Set<String>> academiaRoles = owner.getAcademiaRoles() != null
                    ? new HashMap<>(owner.getAcademiaRoles()) : new HashMap<>();
            Set<String> ownerRoles = academiaRoles.get(savedTenant.getId()) != null
                    ? new HashSet<>(academiaRoles.get(savedTenant.getId())) : new HashSet<>();
            ownerRoles.add(RoleInitializer.ROLE_ADMIN_ID);
            academiaRoles.put(savedTenant.getId(), ownerRoles);
            owner.setAcademiaRoles(academiaRoles);

            userRepository.save(owner);
            return savedTenant;
        });

        userPermissionService.evict(ownerId);
        return tenantMapper.toResponse(saved);
    }

    public TenantDocument findDocumentById(String id) {
        return tenantRepository.findById(id)
                .orElseThrow(() -> new NoSuchElementException("Tenant não encontrado: " + id));
    }

    public TenantResponse findById(String id) {
        return tenantMapper.toResponse(findDocumentById(id));
    }

    /**
     * Lista os membros com dados de exibição. Os vínculos ficam em
     * {@code TenantDocument.members} e as roles por tenant em
     * {@code UserDocument.academiaRoles}; por isso as duas coleções são
     * carregadas em lote para evitar N+1.
     */
    public List<TenantMemberResponse> listMembers(String tenantId) {
        TenantDocument tenant = findDocumentById(tenantId);
        Set<String> memberIds = new HashSet<>();
        if (tenant.getMembers() != null) {
            memberIds.addAll(tenant.getMembers());
        }
        if (tenant.getOwnerId() != null && !tenant.getOwnerId().isBlank()) {
            memberIds.add(tenant.getOwnerId());
        }
        if (memberIds.isEmpty()) {
            return List.of();
        }

        Map<String, UserDocument> usersById = userRepository.findAllById(memberIds).stream()
                .filter(Objects::nonNull)
                .filter(user -> user.getId() != null)
                .collect(Collectors.toMap(UserDocument::getId, user -> user, (first, ignored) -> first));

        Set<String> roleIds = usersById.values().stream()
                .map(user -> rolesForTenant(user, tenantId))
                .flatMap(Set::stream)
                .collect(Collectors.toSet());

        Map<String, String> roleNamesById = roleIds.isEmpty()
                ? Map.of()
                : roleRepository.findAllById(roleIds).stream()
                        .filter(role -> role.getId() != null)
                        .collect(Collectors.toMap(
                                RoleDocument::getId,
                                role -> role.getNome() != null && !role.getNome().isBlank()
                                        ? role.getNome() : role.getId(),
                                (first, ignored) -> first));

        return usersById.values().stream()
                .map(user -> {
                    Set<String> userRoleIds = new TreeSet<>(rolesForTenant(user, tenantId));
                    Map<String, String> userRoleNames = new LinkedHashMap<>();
                    userRoleIds.forEach(roleId ->
                            userRoleNames.put(roleId, roleNamesById.getOrDefault(roleId, roleId)));
                    return new TenantMemberResponse(
                            user.getId(),
                            user.getUserName(),
                            user.getEmail(),
                            Objects.equals(tenant.getOwnerId(), user.getId()),
                            user.isActive(),
                            Set.copyOf(userRoleIds),
                            Map.copyOf(userRoleNames));
                })
                .sorted(Comparator.comparing(TenantMemberResponse::owner).reversed()
                        .thenComparing(
                                member -> member.userName() == null ? "" : member.userName(),
                                String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    private static Set<String> rolesForTenant(UserDocument user, String tenantId) {
        if (user.getAcademiaRoles() == null) {
            return Set.of();
        }
        Set<String> roles = user.getAcademiaRoles().get(tenantId);
        return roles != null ? roles : Set.of();
    }

    public List<TenantResponse> findByOwnerId(String ownerId) {
        return tenantRepository.findByOwnerId(ownerId).stream()
                .map(tenantMapper::toResponse)
                .toList();
    }

    public TenantResponse findFirstByOwnerId(String ownerId) {
        return tenantRepository.findByOwnerId(ownerId).stream()
                .findFirst()
                .map(tenantMapper::toResponse)
                .orElse(null);
    }

    public List<TenantResponse> findAvailableForUser(String userId) {
        Map<String, TenantDocument> byId = new LinkedHashMap<>();
        for (TenantDocument owned : tenantRepository.findByOwnerId(userId)) {
            byId.put(owned.getId(), owned);
        }
        for (TenantDocument memberOf : tenantRepository.findByMembersContaining(userId)) {
            byId.putIfAbsent(memberOf.getId(), memberOf);
        }

        userRepository.findById(userId).ifPresent(user -> {
            Set<String> candidateIds = new HashSet<>();
            if (user.getTenantIds() != null) {
                candidateIds.addAll(user.getTenantIds());
            }
            if (user.getAcademiaRoles() != null) {
                candidateIds.addAll(user.getAcademiaRoles().keySet());
            }
            candidateIds.removeAll(byId.keySet());
            if (!candidateIds.isEmpty()) {
                for (TenantDocument extra : tenantRepository.findAllById(candidateIds)) {
                    byId.putIfAbsent(extra.getId(), extra);
                }
            }
        });

        return byId.values().stream()
                .map(tenantMapper::toResponse)
                .toList();
    }

    public TenantResponse update(String id, TenantRequest request) {
        var doc = findDocumentById(id);
        if (!doc.isActive()) {
            throw new IllegalStateException("Organização inativa");
        }

        if (request.name() != null && !request.name().isBlank()) {
            doc.setName(request.name());
        }
        if (request.type() != null && doc.getType() != null && request.type() != doc.getType()) {
            throw new IllegalStateException("Não é possível alterar o tipo da organização após a criação.");
        }
        if (request.type() != null && doc.getType() == null) {
            doc.setType(request.type());
        }
        if (request.documentNumber() != null) {
            String normalizedDoc = DocumentNumberUtils.normalizeDigits(request.documentNumber());
            TenantType effectiveType = doc.getType() != null ? doc.getType() : request.type();
            if (effectiveType == TenantType.ACADEMIA) {
                if (!DocumentNumberUtils.isValidCnpj(normalizedDoc)) {
                    throw new IllegalArgumentException("CNPJ inválido para ACADEMIA");
                }
            } else if (effectiveType == TenantType.PERSONAL_AUTONOMO) {
                if (!DocumentNumberUtils.isValidCpf(normalizedDoc)
                        && !DocumentNumberUtils.isValidCnpj(normalizedDoc)) {
                    throw new IllegalArgumentException("CPF/CNPJ inválido para PERSONAL_AUTONOMO");
                }
            }
            if (normalizedDoc != null) {
                tenantRepository.findByDocumentNumber(normalizedDoc)
                        .filter(existing -> !existing.getId().equals(doc.getId()))
                        .ifPresent(existing -> {
                            throw new DuplicateKeyException(
                                    "Conflito ao salvar dados. Verifique se já existe um registro com os mesmos dados.");
                        });
            }
            doc.setDocumentNumber(normalizedDoc);
        }
        if (request.razaoSocial() != null) {
            doc.setRazaoSocial(request.razaoSocial());
        }

        TenantContact contact = doc.getContact() != null ? doc.getContact() : new TenantContact();
        if (request.email() != null) contact.setEmail(request.email());
        if (request.phone() != null) contact.setPhone(request.phone());
        if (request.address() != null) contact.setAddress(request.address());
        doc.setContact(contact);

        TenantBranding branding = doc.getBranding() != null ? doc.getBranding() : new TenantBranding();
        if (request.logoUrl() != null) branding.setLogoUrl(request.logoUrl());
        if (request.primaryColor() != null) branding.setPrimaryColor(request.primaryColor());
        if (request.website() != null) branding.setWebsite(request.website());
        doc.setBranding(branding);

        return tenantMapper.toResponse(tenantRepository.save(doc));
    }

    public TenantResponse updateFromSelf(String tenantId, MinhaAcademiaRequest request) {
        var doc = findDocumentById(tenantId);
        if (!doc.isActive()) {
            throw new IllegalStateException("Organização inativa");
        }

        doc.setName(request.getNomeFantasia());
        if (request.getCnpj() != null) {
            String normalizedCnpj = DocumentNumberUtils.normalizeDigits(request.getCnpj());
            TenantType effectiveType = doc.getType() != null ? doc.getType() : TenantType.ACADEMIA;
            if (effectiveType == TenantType.ACADEMIA) {
                if (!DocumentNumberUtils.isValidCnpj(normalizedCnpj)) {
                    throw new IllegalArgumentException("CNPJ inválido para ACADEMIA");
                }
            } else if (effectiveType == TenantType.PERSONAL_AUTONOMO) {
                if (!DocumentNumberUtils.isValidCpf(normalizedCnpj)
                        && !DocumentNumberUtils.isValidCnpj(normalizedCnpj)) {
                    throw new IllegalArgumentException("CPF/CNPJ inválido para PERSONAL_AUTONOMO");
                }
            }
            if (normalizedCnpj != null) {
                tenantRepository.findByDocumentNumber(normalizedCnpj)
                        .filter(existing -> !existing.getId().equals(doc.getId()))
                        .ifPresent(existing -> {
                            throw new DuplicateKeyException(
                                    "Conflito ao salvar dados. Verifique se já existe um registro com os mesmos dados.");
                        });
            }
            doc.setDocumentNumber(normalizedCnpj);
        }
        if (request.getRazaoSocial() != null) doc.setRazaoSocial(request.getRazaoSocial());

        TenantContact contact = doc.getContact() != null ? doc.getContact() : new TenantContact();
        if (request.getTelefone() != null) contact.setPhone(request.getTelefone());

        if (request.getEndereco() != null) {
            var e = request.getEndereco();
            contact.setAddress(new Endereco(e.getRua(), e.getNumero(), e.getCidade(), e.getEstado(), e.getCep()));
        }
        doc.setContact(contact);

        return tenantMapper.toResponse(tenantRepository.save(doc));
    }

    /**
     * Compra/ativa um plano do catálogo para o tenant informado.
     * Substitui todos os entitlements de source=PLAN mantendo ADDON e OVERRIDE intactos.
     */
    public TenantResponse purchasePlan(String tenantId, String planKey) {
        return purchasePlan(tenantId, planKey, null, null);
    }

    /**
     * Compra/ativa um plano com resolução da tabela de preço e cálculo de descontos (PriceSnapshot).
     */
    public TenantResponse purchasePlan(String tenantId, String planKey, String priceId, String couponCode) {
        TenantDocument tenant = findDocumentById(tenantId);
        PlanDocument plan = planRepository.findByIdAndActiveTrue(planKey)
                .orElseThrow(() -> new NoSuchElementException("Plano ativo não encontrado: " + planKey));

        if (PlanInitializer.PLAN_BETA.equalsIgnoreCase(plan.getId())) {
            throw new IllegalArgumentException(
                    "O plano Beta é exclusivo para o trial inicial e não pode ser adquirido via compra.");
        }

        if (plan.getTargetType() != null && tenant.getType() != null
                && plan.getTargetType() != tenant.getType()) {
            throw new IllegalArgumentException(
                    "O plano '" + plan.getName() + "' é exclusivo para " + plan.getTargetType()
                            + " e não pode ser aplicado a um tenant do tipo " + tenant.getType());
        }

        // Resolução de Preço e Snapshot Imutável
        PlanPriceDocument priceDoc = null;
        if (priceId != null && !priceId.isBlank()) {
            priceDoc = planPriceRepository.findByIdAndActiveTrue(priceId)
                    .orElseThrow(() -> new NoSuchElementException("Preço ativo não encontrado: " + priceId));
            if (!plan.getId().equals(priceDoc.getPlanId())) {
                throw new IllegalArgumentException("O preço informado não pertence ao plano " + plan.getId());
            }
            if (!priceDoc.isCurrentlyValid(LocalDate.now())) {
                throw new IllegalStateException("A tabela de preço informada está fora da janela de vigência.");
            }
        } else if (planPriceRepository != null) {
            List<PlanPriceDocument> activePrices = planPriceRepository.findByPlanIdAndActiveTrue(plan.getId());
            LocalDate today = LocalDate.now();
            // Sem priceId explícito, só aceita uma tabela dentro da janela de vigência,
            // priorizando a mais recente (evita escolher preço expirado ou arbitrário).
            priceDoc = activePrices.stream()
                    .filter(p -> p.isCurrentlyValid(today))
                    .max(Comparator.comparing(PlanPriceDocument::getValidFrom,
                            Comparator.nullsFirst(Comparator.naturalOrder())))
                    .orElse(null);
        }

        int durationDays = plan.getDurationDays();
        if (priceDoc != null && priceDoc.getBillingCycle() != null) {
            durationDays = priceDoc.getBillingCycle().getDays();
        }

        Instant expiresAt = durationDays > 0
                ? Instant.now().plus(Duration.ofDays(durationDays))
                : null;

        if (priceDoc != null) {
            // Primeira compra = nenhum snapshot anterior E nenhum direito de PLAN já ativo.
            // Assim, uma compra sem tabela de preço não reaplica o desconto de estreia depois.
            boolean isFirstPurchase = tenant.getPriceSnapshot() == null
                    && (tenant.getTenantEntitlements() == null
                        || tenant.getTenantEntitlements().stream()
                            .noneMatch(e -> e.getSource() == EntitlementSource.PLAN));
            PricingContext pricingContext = PricingContext.of(isFirstPurchase, couponCode);
            PriceCalculationResult calcResult = priceDoc.calculateFinalPrice(pricingContext);

            PriceSnapshot snapshot = new PriceSnapshot(
                    priceDoc.getId(),
                    plan.getId(),
                    priceDoc.getBillingCycle(),
                    calcResult.basePriceCents(),
                    calcResult.finalPriceCents(),
                    calcResult.discountCentsApplied(),
                    calcResult.appliedDiscountRuleName(),
                    Instant.now(),
                    expiresAt
            );
            tenant.setPriceSnapshot(snapshot);
        }

        Set<TenantEntitlement> entitlements = tenant.getTenantEntitlements();
        if (entitlements == null) {
            entitlements = new HashSet<>();
        } else {
            entitlements = new HashSet<>(entitlements);
        }

        // Remove apenas os direitos do plano anterior, preservando ADDON e OVERRIDE
        // Ao contratar/ativar plano, remove direitos anteriores de PLAN e TRIAL base, preservando ADDON e OVERRIDE
        entitlements.removeIf(e -> e.getSource() == EntitlementSource.PLAN || e.getSource() == EntitlementSource.TRIAL);

        if (plan.getGrants() != null) {
            for (var entry : plan.getGrants().entrySet()) {
                Long limitValue = entry.getValue();
                if (tenant.getType() == TenantType.PERSONAL_AUTONOMO
                        && FeatureKey.SEATS.getKey().equals(entry.getKey())
                        && (limitValue == null || limitValue > 1L)) {
                    limitValue = 1L;
                }
                entitlements.add(new TenantEntitlement(
                        entry.getKey(),
                        limitValue,
                        EntitlementSource.PLAN,
                        expiresAt
                ));
            }
        }

        tenant.setTenantEntitlements(entitlements);
        tenant.setActivePlanKey(plan.getId());

        return tenantMapper.toResponse(tenantRepository.save(tenant));
    }

    public TenantResponse addMember(String tenantId, String userId) {
        return addMember(tenantId, userId, RoleInitializer.ROLE_EVALUATOR_ID);
    }

    public TenantResponse addMember(String tenantId, String userId, String roleId) {
        String resolvedRoleId = (roleId == null || roleId.isBlank())
                ? RoleInitializer.ROLE_EVALUATOR_ID : roleId.trim();
        RoleDocument role = roleRepository.findById(resolvedRoleId)
                .orElseThrow(() -> new IllegalArgumentException("Role inválida: " + resolvedRoleId));
        if (role.getPermissoes() != null && role.getPermissoes().contains(Permissao.SUPER_ADMIN)) {
            throw new IllegalArgumentException("Não é permitido atribuir role com permissão SUPER_ADMIN");
        }

        TenantDocument saved = transactionExecutor.execute(() -> {
            UserDocument user = userRepository.findById(userId)
                    .orElseThrow(() -> new NoSuchElementException("Usuário não encontrado: " + userId));
            TenantDocument tenant = findDocumentById(tenantId);
            if (!tenant.isActive()) {
                throw new IllegalStateException("Organização inativa");
            }
            if (tenant.getType() == TenantType.PERSONAL_AUTONOMO) {
                throw new IllegalStateException(
                        "Organizações do tipo PERSONAL_AUTONOMO não permitem adicionar membros");
            }
            Instant now = Instant.now();

            if (!tenant.hasFeature("seats", now)) {
                throw new IllegalStateException("É necessário possuir um plano ativo com suporte a equipe (seats) para adicionar membros");
            }

            Set<String> members = tenant.getMembers() != null
                    ? new HashSet<>(tenant.getMembers()) : new HashSet<>();
            if (!members.contains(userId)) {
                Long seatLimit = tenant.getEffectiveLimit("seats", now);
                if (seatLimit != null && (seatLimit <= 1 || members.size() >= seatLimit)) {
                    throw new IllegalStateException("Limite de membros da equipe (" + seatLimit + ") atingido no plano atual");
                }
                members.add(userId);
                tenant.setMembers(members);
                tenant = tenantRepository.save(tenant);
            }

            Set<String> tenantIds = user.getTenantIds() != null
                    ? new HashSet<>(user.getTenantIds()) : new HashSet<>();
            tenantIds.add(tenantId);
            user.setTenantIds(tenantIds);

            Map<String, Set<String>> academiaRoles = user.getAcademiaRoles() != null
                    ? new HashMap<>(user.getAcademiaRoles()) : new HashMap<>();
            Set<String> userRoles = academiaRoles.get(tenantId) != null
                    ? new HashSet<>(academiaRoles.get(tenantId)) : new HashSet<>();
            userRoles.add(resolvedRoleId);
            academiaRoles.put(tenantId, userRoles);
            user.setAcademiaRoles(academiaRoles);

            userRepository.save(user);
            return tenant;
        });

        userPermissionService.evict(userId);
        return tenantMapper.toResponse(saved);
    }

    public TenantResponse removeMember(String tenantId, String userId) {
        TenantDocument saved = transactionExecutor.execute(() -> {
            TenantDocument tenant = findDocumentById(tenantId);
            if (userId.equals(tenant.getOwnerId())) {
                throw new IllegalStateException("Não é possível remover o proprietário da organização");
            }

            Set<String> members = tenant.getMembers() != null
                    ? new HashSet<>(tenant.getMembers()) : new HashSet<>();
            members.remove(userId);
            tenant.setMembers(members);
            TenantDocument updatedTenant = tenantRepository.save(tenant);

            userRepository.findById(userId).ifPresent(user -> {
                if (user.getTenantIds() != null) {
                    Set<String> tenantIds = new HashSet<>(user.getTenantIds());
                    tenantIds.remove(tenantId);
                    user.setTenantIds(tenantIds);
                }
                if (user.getAcademiaRoles() != null) {
                    Map<String, Set<String>> academiaRoles = new HashMap<>(user.getAcademiaRoles());
                    academiaRoles.remove(tenantId);
                    user.setAcademiaRoles(academiaRoles);
                }
                userRepository.save(user);
            });

            return updatedTenant;
        });

        userPermissionService.evict(userId);
        return tenantMapper.toResponse(saved);
    }

    private static String normalizeBlank(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public void verifyLimitAvailable(String tenantId, String featureKey) {
        TenantDocument tenant = findDocumentById(tenantId);
        Instant now = Instant.now();

        if (!tenant.hasFeature(featureKey, now)) {
            throw new IllegalStateException(
                    "É necessário adquirir um plano ativo com suporte a '" + featureKey + "' para realizar esta operação");
        }
        if (!tenant.canConsumeQuota(featureKey, now)) {
            Long limit = tenant.getEffectiveLimit(featureKey, now);
            throw new IllegalStateException(
                    "Limite do plano para '" + featureKey + "' (" + limit + ") atingido. Faça upgrade do seu plano.");
        }
    }

    public void checkAndConsumeQuota(String tenantId, String featureKey) {
        ReentrantLock lock = quotaLocks.get(tenantId, k -> new ReentrantLock());
        lock.lock();
        try {
            verifyLimitAvailable(tenantId, featureKey);
            TenantDocument tenant = findDocumentById(tenantId);

            Map<String, UsageCounter> counters = tenant.getUsageCounters();
            if (counters == null) {
                counters = new HashMap<>();
                tenant.setUsageCounters(counters);
            }
            UsageCounter counter = counters.computeIfAbsent(
                    featureKey, k -> new UsageCounter(LocalDate.now().withDayOfMonth(1), 0L));
            counter.checkAndResetPeriod(LocalDate.now());
            counter.increment();
            tenantRepository.save(tenant);
        } finally {
            lock.unlock();
        }
    }

    public void delete(String id) {
        Set<String> affectedUserIds = transactionExecutor.execute(() -> {
            Set<String> userIdsToEvict = new HashSet<>();
            TenantDocument tenant = tenantRepository.findById(id).orElse(null);
            if (tenant != null) {
                if (tenant.getOwnerId() != null && !tenant.getOwnerId().isBlank()) {
                    userIdsToEvict.add(tenant.getOwnerId());
                }
                if (tenant.getMembers() != null) {
                    userIdsToEvict.addAll(tenant.getMembers());
                }
            }
            List<UserDocument> linkedUsers = userRepository.findByTenantIdsContaining(id);
            if (linkedUsers != null) {
                for (UserDocument u : linkedUsers) {
                    if (u.getId() != null) {
                        userIdsToEvict.add(u.getId());
                    }
                }
            }
            if (!userIdsToEvict.isEmpty()) {
                for (UserDocument u : userRepository.findAllById(userIdsToEvict)) {
                    boolean changed = false;
                    if (u.getTenantIds() != null && u.getTenantIds().contains(id)) {
                        Set<String> tIds = new HashSet<>(u.getTenantIds());
                        tIds.remove(id);
                        u.setTenantIds(tIds);
                        changed = true;
                    }
                    if (u.getAcademiaRoles() != null && u.getAcademiaRoles().containsKey(id)) {
                        Map<String, Set<String>> roles = new HashMap<>(u.getAcademiaRoles());
                        roles.remove(id);
                        u.setAcademiaRoles(roles);
                        changed = true;
                    }
                    if (changed) {
                        userRepository.save(u);
                    }
                }
            }
            if (tenantInviteRepository != null) {
                tenantInviteRepository.deleteByTenantId(id);
            }
            tenantRepository.deleteById(id);
            if (academiaRepository != null) {
                academiaRepository.deleteById(id);
            }
            return userIdsToEvict;
        });

        for (String userId : affectedUserIds) {
            userPermissionService.evict(userId);
        }
    }

    public String generateUniqueSlug(String rawName) {
        String base = slugify(rawName);
        if (!tenantRepository.existsBySlug(base)) {
            return base;
        }
        return base + "-" + UUID.randomUUID().toString().substring(0, 6);
    }

    public static String slugify(String input) {
        if (input == null || input.isBlank()) {
            return "tenant-" + UUID.randomUUID().toString().substring(0, 6);
        }
        String normalized = Normalizer.normalize(input.trim(), Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "");
        String slug = normalized.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-|-$)", "");
        return slug.isEmpty() ? "tenant-" + UUID.randomUUID().toString().substring(0, 6) : slug;
    }
}
