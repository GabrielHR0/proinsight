package com.prosup.proinsight.api.controller.api.v1;

import com.prosup.proinsight.api.annotation.Audited;
import com.prosup.proinsight.api.dto.request.SysAssignPlanRequest;
import com.prosup.proinsight.api.dto.response.PageResponse;
import com.prosup.proinsight.api.pagination.PaginationSupport;
import com.prosup.proinsight.api.dto.response.SysTenantSummaryResponse;
import com.prosup.proinsight.api.dto.response.SysUserDetailResponse;
import com.prosup.proinsight.infrastructure.persistence.document.*;
import com.prosup.proinsight.infrastructure.persistence.repository.*;
import com.prosup.proinsight.service.AuthorizationService;
import com.prosup.proinsight.service.RefreshTokenService;
import com.prosup.proinsight.service.TenantService;
import com.prosup.proinsight.service.UserPermissionService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Controller Confidencial / Stealth Console para Governança Global da Plataforma.
 * Se o solicitante não for SUPER_ADMIN, retorna propositalmente HTTP 404 (Not Found),
 * simulando que a rota e os recursos não existem no sistema.
 */
@RestController
@RequestMapping("/sys-mgmt/v1")
public class SysManagementController {

    private final UserRepository userRepository;
    private final TenantRepository tenantRepository;
    private final PlanRepository planRepository;
    private final PlanPriceRepository planPriceRepository;
    private final ClienteRepository clienteRepository;
    private final TenantService tenantService;
    private final AuthorizationService authorizationService;
    private final UserPermissionService userPermissionService;
    private final RefreshTokenService refreshTokenService;

    public SysManagementController(UserRepository userRepository,
                                   TenantRepository tenantRepository,
                                   PlanRepository planRepository,
                                   PlanPriceRepository planPriceRepository,
                                   ClienteRepository clienteRepository,
                                   TenantService tenantService,
                                   AuthorizationService authorizationService,
                                   UserPermissionService userPermissionService,
                                   RefreshTokenService refreshTokenService) {
        this.userRepository = userRepository;
        this.tenantRepository = tenantRepository;
        this.planRepository = planRepository;
        this.planPriceRepository = planPriceRepository;
        this.clienteRepository = clienteRepository;
        this.tenantService = tenantService;
        this.authorizationService = authorizationService;
        this.userPermissionService = userPermissionService;
        this.refreshTokenService = refreshTokenService;
    }

    private void assertSuperAdmin() {
        if (!authorizationService.isSuperAdmin()) {
            throw new NoSuchElementException("Recurso não encontrado");
        }
    }

    @GetMapping("/overview")
    @Audited
    public ResponseEntity<Map<String, Object>> getOverview() {
        assertSuperAdmin();

        long totalUsers = userRepository.count();
        long totalTenants = tenantRepository.count();
        long totalClientes = clienteRepository.count();
        long totalPlans = planRepository.count();
        long totalPrices = planPriceRepository.count();

        List<TenantDocument> allTenants = tenantRepository.findAll();
        long activeTenants = allTenants.stream().filter(TenantDocument::isActive).count();
        long activePlansAssigned = allTenants.stream().filter(t -> t.getActivePlanKey() != null).count();

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("totalUsers", totalUsers);
        stats.put("totalTenants", totalTenants);
        stats.put("activeTenants", activeTenants);
        stats.put("activePlansAssigned", activePlansAssigned);
        stats.put("totalClientes", totalClientes);
        stats.put("totalPlansCatalog", totalPlans);
        stats.put("totalPricesCatalog", totalPrices);

        return ResponseEntity.ok(stats);
    }

    @GetMapping("/users")
    @Audited
    public ResponseEntity<PageResponse<SysUserDetailResponse>> listUsersWithTenants(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        assertSuperAdmin();

        int safePage = Math.max(page, 0);
        int safeSize = Math.clamp(size, 1, 100);
        Pageable pageable = PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "createdAt"));

        Page<UserDocument> userPage = userRepository.findAll(pageable);
        List<UserDocument> pageUsers = userPage.getContent();
        List<String> pageUserIds = pageUsers.stream()
                .map(UserDocument::getId)
                .filter(Objects::nonNull)
                .toList();

        List<TenantDocument> ownedTenants = pageUserIds.isEmpty()
                ? List.of() : tenantRepository.findByOwnerIdIn(pageUserIds);
        List<TenantDocument> memberTenants = pageUserIds.isEmpty()
                ? List.of() : tenantRepository.findByMembersIn(pageUserIds);

        Map<String, UserDocument> userMap = new HashMap<>();
        for (UserDocument u : pageUsers) {
            userMap.put(u.getId(), u);
        }
        Set<String> missingOwnerIds = new HashSet<>();
        for (TenantDocument t : memberTenants) {
            if (t.getOwnerId() != null && !userMap.containsKey(t.getOwnerId())) {
                missingOwnerIds.add(t.getOwnerId());
            }
        }
        if (!missingOwnerIds.isEmpty()) {
            userRepository.findAllById(missingOwnerIds).forEach(u -> userMap.put(u.getId(), u));
        }

        Map<String, List<TenantDocument>> ownedByOwner = ownedTenants.stream()
                .filter(t -> t.getOwnerId() != null)
                .collect(Collectors.groupingBy(TenantDocument::getOwnerId));

        Map<String, SysTenantSummaryResponse> summaryCache = new HashMap<>();
        Page<SysUserDetailResponse> mapped = userPage.map(u -> {
            List<TenantDocument> owned = ownedByOwner.getOrDefault(u.getId(), List.of());
            List<TenantDocument> member = memberTenants.stream()
                    .filter(t -> t.getMembers() != null && t.getMembers().contains(u.getId()))
                    .filter(t -> !Objects.equals(t.getOwnerId(), u.getId()))
                    .toList();

            List<SysTenantSummaryResponse> ownedSummaries = owned.stream()
                    .map(t -> summaryCache.computeIfAbsent(t.getId(), k -> toTenantSummary(t, userMap)))
                    .toList();

            List<SysTenantSummaryResponse> memberSummaries = member.stream()
                    .map(t -> summaryCache.computeIfAbsent(t.getId(), k -> toTenantSummary(t, userMap)))
                    .toList();

            return new SysUserDetailResponse(
                    u.getId(),
                    u.getUserName(),
                    u.getEmail(),
                    u.isActive(),
                    u.getCref(),
                    u.getCpf(),
                    u.getCreatedAt(),
                    u.getUpdatedAt(),
                    u.getAcademiaRoles() != null ? u.getAcademiaRoles() : Map.of(),
                    ownedSummaries,
                    memberSummaries
            );
        });

        return ResponseEntity.ok(PaginationSupport.fromSpringPage(mapped));
    }

    @GetMapping("/tenants")
    @Audited
    public ResponseEntity<PageResponse<SysTenantSummaryResponse>> listAllTenants(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        assertSuperAdmin();

        int safePage = Math.max(page, 0);
        int safeSize = Math.clamp(size, 1, 100);
        Pageable pageable = PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "createdAt"));

        Page<TenantDocument> tenantPage = tenantRepository.findAll(pageable);
        Set<String> ownerIds = tenantPage.getContent().stream()
                .map(TenantDocument::getOwnerId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<String, UserDocument> userMap = new HashMap<>();
        if (!ownerIds.isEmpty()) {
            userRepository.findAllById(ownerIds).forEach(u -> userMap.put(u.getId(), u));
        }

        Page<SysTenantSummaryResponse> mapped = tenantPage.map(t -> toTenantSummary(t, userMap));
        return ResponseEntity.ok(PaginationSupport.fromSpringPage(mapped));
    }

    @PatchMapping("/users/{userId}/toggle-active")
    @Audited
    public ResponseEntity<Map<String, Object>> toggleUserActive(@PathVariable String userId) {
        assertSuperAdmin();

        UserDocument user = userRepository.findById(userId)
                .orElseThrow(() -> new NoSuchElementException("Usuário não encontrado: " + userId));

        user.setActive(!user.isActive());
        if (!user.isActive()) {
            // Invalida imediatamente qualquer JWT emitido antes da desativação.
            // Sem isso, o access token antigo voltaria a valer se a conta fosse reativada.
            user.setTokenValidAfter(Instant.now().truncatedTo(ChronoUnit.MILLIS));
        }
        userRepository.save(user);
        userPermissionService.evict(userId);
        if (!user.isActive()) {
            refreshTokenService.revokeAllByUserId(userId);
        }

        return ResponseEntity.ok(Map.of(
                "userId", user.getId(),
                "active", user.isActive(),
                "message", "Status do usuário alterado com sucesso"
        ));
    }

    @PatchMapping("/tenants/{tenantId}/toggle-active")
    @Audited
    public ResponseEntity<Map<String, Object>> toggleTenantActive(@PathVariable String tenantId) {
        assertSuperAdmin();

        TenantDocument tenant = tenantRepository.findById(tenantId)
                .orElseThrow(() -> new NoSuchElementException("Tenant não encontrado: " + tenantId));

        tenant.setActive(!tenant.isActive());
        tenantRepository.save(tenant);
        if (!tenant.isActive()) {
            invalidateTenantUsersAccess(tenant);
        }

        return ResponseEntity.ok(Map.of(
                "tenantId", tenant.getId(),
                "active", tenant.isActive(),
                "message", "Status do tenant alterado com sucesso"
        ));
    }

    /**
     * Revoga refresh tokens, invalida JWTs emitidos antes da desativação e limpa o cache
     * de permissões de todos os usuários vinculados a um tenant desativado.
     */
    private void invalidateTenantUsersAccess(TenantDocument tenant) {
        Set<String> affectedUserIds = new HashSet<>();
        if (tenant.getOwnerId() != null && !tenant.getOwnerId().isBlank()) {
            affectedUserIds.add(tenant.getOwnerId());
        }
        if (tenant.getMembers() != null) {
            affectedUserIds.addAll(tenant.getMembers());
        }
        List<UserDocument> linkedUsers = userRepository.findByTenantIdsContaining(tenant.getId());
        if (linkedUsers != null) {
            linkedUsers.stream().map(UserDocument::getId).filter(Objects::nonNull).forEach(affectedUserIds::add);
        }
        if (affectedUserIds.isEmpty()) {
            return;
        }
        Instant cutoff = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        for (UserDocument user : userRepository.findAllById(affectedUserIds)) {
            user.setTokenValidAfter(cutoff);
            userRepository.save(user);
            userPermissionService.evict(user.getId());
            refreshTokenService.revokeAllByUserId(user.getId());
        }
    }

    @PostMapping("/tenants/{tenantId}/assign-plan")
    @Audited
    public ResponseEntity<SysTenantSummaryResponse> assignPlanToTenant(
            @PathVariable String tenantId,
            @Valid @RequestBody SysAssignPlanRequest request
    ) {
        assertSuperAdmin();

        TenantDocument tenant = tenantRepository.findById(tenantId)
                .orElseThrow(() -> new NoSuchElementException("Tenant não encontrado: " + tenantId));

        PlanDocument plan = planRepository.findByIdAndActiveTrue(request.planKey())
                .orElseThrow(() -> new NoSuchElementException("Plano não encontrado: " + request.planKey()));

        // Ativa o plano via TenantService
        tenantService.purchasePlan(tenantId, request.planKey(), request.priceId(), request.couponCode());

        // Se o Super Admin solicitou sobrescrever a duração dos dias:
        if (request.overrideDurationDays() != null && request.overrideDurationDays() > 0) {
            TenantDocument reloaded = tenantRepository.findById(tenantId).orElseThrow();
            Instant newExpires = Instant.now().plus(Duration.ofDays(request.overrideDurationDays()));

            if (reloaded.getTenantEntitlements() != null) {
                for (TenantEntitlement e : reloaded.getTenantEntitlements()) {
                    if (e.getSource() == EntitlementSource.PLAN) {
                        e.setExpiresAt(newExpires);
                    }
                }
            }
            if (reloaded.getPriceSnapshot() != null) {
                reloaded.getPriceSnapshot().setExpiresAt(newExpires);
            }
            tenantRepository.save(reloaded);
        }

        TenantDocument updatedTenant = tenantRepository.findById(tenantId).orElseThrow();
        Map<String, UserDocument> userMap = updatedTenant.getOwnerId() != null
                ? userRepository.findById(updatedTenant.getOwnerId())
                        .map(u -> Map.of(u.getId(), u))
                        .orElse(Map.of())
                : Map.of();

        return ResponseEntity.ok(toTenantSummary(updatedTenant, userMap));
    }

    @GetMapping("/plans")
    @Audited
    public ResponseEntity<Map<String, Object>> listPlansAndPrices() {
        assertSuperAdmin();

        List<PlanDocument> plans = planRepository.findAll();
        List<PlanPriceDocument> prices = planPriceRepository.findAll();

        return ResponseEntity.ok(Map.of(
                "plans", plans,
                "prices", prices
        ));
    }

    private SysTenantSummaryResponse toTenantSummary(TenantDocument t, Map<String, UserDocument> userMap) {
        UserDocument owner = t.getOwnerId() != null ? userMap.get(t.getOwnerId()) : null;
        long clientesCount = clienteRepository.countByAcademiaId(t.getId());
        int membersCount = t.getMembers() != null ? t.getMembers().size() : 0;

        return new SysTenantSummaryResponse(
                t.getId(),
                t.getName(),
                t.getType(),
                t.getSlug(),
                t.getDocumentNumber(),
                t.isActive(),
                t.getActivePlanKey(),
                t.getOwnerId(),
                owner != null ? owner.getUserName() : "Desconhecido",
                owner != null ? owner.getEmail() : "—",
                membersCount,
                clientesCount,
                t.getTenantEntitlements() != null ? t.getTenantEntitlements() : Set.of(),
                t.getUsageCounters() != null ? t.getUsageCounters() : Map.of(),
                t.getPriceSnapshot(),
                t.getCreatedAt()
        );
    }
}
