package com.prosup.proinsight.api.controller.api.v1;

import com.prosup.proinsight.api.annotation.Audited;
import com.prosup.proinsight.api.dto.response.AdminUserResponse;
import com.prosup.proinsight.api.dto.response.PageResponse;
import com.prosup.proinsight.api.pagination.PageQuery;
import com.prosup.proinsight.api.pagination.PaginationSupport;
import com.prosup.proinsight.infrastructure.persistence.document.UserDocument;
import com.prosup.proinsight.infrastructure.persistence.repository.UserRepository;
import com.prosup.proinsight.service.RefreshTokenService;
import com.prosup.proinsight.service.UserPermissionService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;

/**
 * Controller restrito e confidencial para gestão global de usuários do sistema.
 * Acessível exclusivamente para a autoridade SUPER_ADMIN.
 */
@RestController
@RequestMapping("/admin/users")
@PreAuthorize("hasAuthority('SUPER_ADMIN')")
public class AdminUserController {

    private final UserRepository userRepository;
    private final UserPermissionService userPermissionService;
    private final RefreshTokenService refreshTokenService;

    public AdminUserController(UserRepository userRepository,
                               UserPermissionService userPermissionService,
                               RefreshTokenService refreshTokenService) {
        this.userRepository = userRepository;
        this.userPermissionService = userPermissionService;
        this.refreshTokenService = refreshTokenService;
    }

    @GetMapping
    @Audited
    public ResponseEntity<PageResponse<AdminUserResponse>> listAllUsers(
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer page) {
        PageQuery query = PageQuery.of(size, cursor, page);
        Pageable pageable = PageRequest.of(
                query.offset() / query.limit(),
                query.limit(),
                Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.ASC, "id")));
        Page<UserDocument> users = userRepository.findAll(pageable);
        return ResponseEntity.ok(PaginationSupport.fromSpringPage(users.map(this::toResponse)));
    }

    @GetMapping("/{id}")
    @Audited
    public ResponseEntity<AdminUserResponse> getUserById(@PathVariable String id) {
        UserDocument user = userRepository.findById(id)
                .orElseThrow(() -> new NoSuchElementException("Usuário não encontrado: " + id));
        return ResponseEntity.ok(toResponse(user));
    }

    @PatchMapping("/{id}/toggle-active")
    @Audited
    public ResponseEntity<AdminUserResponse> toggleActive(@PathVariable String id) {
        UserDocument user = userRepository.findById(id)
                .orElseThrow(() -> new NoSuchElementException("Usuário não encontrado: " + id));

        user.setActive(!user.isActive());
        if (!user.isActive()) {
            // Invalida imediatamente qualquer JWT emitido antes da desativação.
            // Sem isso, o access token antigo voltaria a valer se a conta fosse reativada.
            user.setTokenValidAfter(Instant.now().truncatedTo(ChronoUnit.MILLIS));
        }
        UserDocument updated = userRepository.save(user);
        userPermissionService.evict(id);
        if (!updated.isActive()) {
            refreshTokenService.revokeAllByUserId(id);
        }
        return ResponseEntity.ok(toResponse(updated));
    }

    private AdminUserResponse toResponse(UserDocument u) {
        return new AdminUserResponse(
                u.getId(),
                u.getUserName(),
                u.getEmail(),
                u.isActive(),
                u.getCref(),
                u.getCpf(),
                u.getTenantIds() != null ? u.getTenantIds() : Set.of(),
                u.getAcademiaRoles() != null ? u.getAcademiaRoles() : Map.of(),
                u.getFailedLoginAttempts(),
                u.getLockedUntil(),
                u.getCreatedAt(),
                u.getUpdatedAt()
        );
    }
}
