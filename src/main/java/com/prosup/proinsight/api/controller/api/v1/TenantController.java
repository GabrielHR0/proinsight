package com.prosup.proinsight.api.controller.api.v1;

import com.prosup.proinsight.api.annotation.Audited;
import com.prosup.proinsight.api.dto.request.CreateInviteRequest;
import com.prosup.proinsight.api.dto.request.PurchasePlanRequest;
import com.prosup.proinsight.api.dto.request.TenantRequest;
import com.prosup.proinsight.api.dto.response.PageResponse;
import com.prosup.proinsight.api.dto.response.TenantInviteResponse;
import com.prosup.proinsight.api.dto.response.TenantMemberResponse;
import com.prosup.proinsight.api.dto.response.TenantResponse;
import com.prosup.proinsight.api.pagination.PageQuery;
import com.prosup.proinsight.api.pagination.PaginationSupport;
import com.prosup.proinsight.domain.model.CustomUserDetails;
import com.prosup.proinsight.service.TenantInviteService;
import com.prosup.proinsight.service.TenantService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/tenants")
public class TenantController {

    private final TenantService tenantService;
    private final TenantInviteService tenantInviteService;

    public TenantController(TenantService tenantService,
                            TenantInviteService tenantInviteService) {
        this.tenantService = tenantService;
        this.tenantInviteService = tenantInviteService;
    }

    @PostMapping
    @Audited
    @PreAuthorize("hasAuthority('ACADEMIAS_CRIAR')")
    public ResponseEntity<TenantResponse> create(@Valid @RequestBody TenantRequest request) {
        TenantResponse created = tenantService.create(currentUserId(), request);
        return ResponseEntity.created(URI.create("/tenants/" + created.id())).body(created);
    }

    @GetMapping("/my")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<PageResponse<TenantResponse>> getMyTenants(
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer page) {
        return ResponseEntity.ok(PaginationSupport.page(
                tenantService.findAvailableForUser(currentUserId()),
                PageQuery.of(size, cursor, page)));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('ACADEMIAS_LER') and @auth.hasAcademiaAccess(#id)")
    public ResponseEntity<TenantResponse> getById(@PathVariable String id) {
        return ResponseEntity.ok(tenantService.findById(id));
    }

    @GetMapping("/by-owner/{ownerId}")
    @PreAuthorize("@auth.isCurrentUser(#ownerId) or hasAuthority('SUPER_ADMIN')")
    public ResponseEntity<PageResponse<TenantResponse>> getByOwner(
            @PathVariable String ownerId,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer page) {
        return ResponseEntity.ok(PaginationSupport.page(
                tenantService.findByOwnerId(ownerId), PageQuery.of(size, cursor, page)));
    }

    @PutMapping("/{id}")
    @Audited
    @PreAuthorize("hasAuthority('ACADEMIAS_ATUALIZAR') and @auth.hasAcademiaAccess(#id)")
    public ResponseEntity<TenantResponse> update(@PathVariable String id,
                                                 @Valid @RequestBody TenantRequest request) {
        return ResponseEntity.ok(tenantService.update(id, request));
    }

    @PostMapping("/{id}/purchase-plan")
    @Audited
    @PreAuthorize("hasAuthority('ACADEMIAS_ATUALIZAR') and @auth.hasAcademiaAccess(#id)")
    public ResponseEntity<TenantResponse> purchasePlan(@PathVariable String id,
                                                       @Valid @RequestBody PurchasePlanRequest request) {
        return ResponseEntity.ok(tenantService.purchasePlan(id, request.planKey(), request.priceId(), request.couponCode()));
    }

    @GetMapping("/{id}/members")
    @PreAuthorize("hasAuthority('ACADEMIAS_ATUALIZAR') and @auth.hasAcademiaAccess(#id)")
    public ResponseEntity<PageResponse<TenantMemberResponse>> listMembers(
            @PathVariable String id,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer page) {
        return ResponseEntity.ok(PaginationSupport.page(
                tenantService.listMembers(id), PageQuery.of(size, cursor, page)));
    }

    @PostMapping("/{id}/members/{userId}")
    @Audited
    @PreAuthorize("hasAuthority('ACADEMIAS_ATUALIZAR') and @auth.hasAcademiaAccess(#id)")
    public ResponseEntity<TenantResponse> addMember(@PathVariable String id,
                                                    @PathVariable String userId) {
        return ResponseEntity.ok(tenantService.addMember(id, userId));
    }

    @DeleteMapping("/{id}/members/{userId}")
    @Audited
    @PreAuthorize("hasAuthority('ACADEMIAS_ATUALIZAR') and @auth.hasAcademiaAccess(#id)")
    public ResponseEntity<TenantResponse> removeMember(@PathVariable String id,
                                                       @PathVariable String userId) {
        return ResponseEntity.ok(tenantService.removeMember(id, userId));
    }

    @PostMapping("/{id}/invites")
    @Audited
    @PreAuthorize("hasAuthority('ACADEMIAS_ATUALIZAR') and @auth.hasAcademiaAccess(#id)")
    public ResponseEntity<TenantInviteResponse> createInvite(
            @PathVariable String id,
            @Valid @RequestBody(required = false) CreateInviteRequest request) {
        TenantInviteResponse created = tenantInviteService.createInvite(id, currentUserId(), request);
        return ResponseEntity
                .created(URI.create("/api/v1/tenants/" + id + "/invites/" + created.id()))
                .body(created);
    }

    @GetMapping("/{id}/invites")
    @PreAuthorize("hasAuthority('ACADEMIAS_ATUALIZAR') and @auth.hasAcademiaAccess(#id)")
    public ResponseEntity<PageResponse<TenantInviteResponse>> listInvites(
            @PathVariable String id,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer page) {
        return ResponseEntity.ok(PaginationSupport.page(
                tenantInviteService.listInvites(id), PageQuery.of(size, cursor, page)));
    }

    @DeleteMapping("/{id}/invites/{inviteId}")
    @Audited
    @PreAuthorize("hasAuthority('ACADEMIAS_ATUALIZAR') and @auth.hasAcademiaAccess(#id)")
    public ResponseEntity<Void> revokeInvite(@PathVariable String id,
                                             @PathVariable String inviteId) {
        tenantInviteService.revokeInvite(id, inviteId);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}")
    @Audited
    @PreAuthorize("hasAuthority('SUPER_ADMIN')")
    public ResponseEntity<Void> delete(@PathVariable String id) {
        tenantService.delete(id);
        return ResponseEntity.noContent().build();
    }

    private String currentUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null
                && authentication.getPrincipal() instanceof CustomUserDetails userDetails
                && userDetails.getUser() != null
                && userDetails.getUser().getId() != null) {
            return userDetails.getUser().getId();
        }
        throw new InsufficientAuthenticationException("Autenticação de usuário necessária");
    }
}
