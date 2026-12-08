package com.prosup.proinsight.service;

import com.prosup.proinsight.config.TenantContext;
import com.prosup.proinsight.domain.enums.Permissao;
import com.prosup.proinsight.domain.model.CustomUserDetails;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Set;

@Component("auth")
public class AuthorizationService {

    public boolean hasAcademiaAccess(String academiaId) {
        String contextId = TenantContext.getAcademiaId();
        String effectiveId = (academiaId != null && !academiaId.isBlank()) ? academiaId : contextId;
        if (effectiveId == null || effectiveId.isBlank()) {
            return false;
        }
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!isAuthenticated(authentication)) {
            return false;
        }
        if (isSuperAdmin()) {
            return true;
        }
        if (contextId != null && !contextId.isBlank()) {
            if (!contextId.equals(effectiveId)) {
                return false;
            }
        } else if (TenantContext.isInHttpRequest()) {
            return false;
        }
        Object principal = authentication.getPrincipal();
        if (principal instanceof CustomUserDetails userDetails) {
            if (userDetails.getAcademiaPermissoes() == null) {
                return false;
            }
            Set<Permissao> perms = userDetails.getAcademiaPermissoes().get(effectiveId);
            return perms != null && !perms.isEmpty();
        }
        if (principal instanceof String p && p.startsWith("api-key:")) {
            return contextId != null && contextId.equals(effectiveId);
        }
        return false;
    }

    public boolean hasAnyAcademiaAccess(Collection<String> academiaIds) {
        if (academiaIds == null || academiaIds.isEmpty()) {
            return false;
        }
        for (String id : academiaIds) {
            if (id == null || id.isBlank()) {
                return false;
            }
        }
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!isAuthenticated(authentication)) {
            return false;
        }
        if (isSuperAdmin()) {
            return true;
        }
        String contextId = TenantContext.getAcademiaId();
        if (contextId != null && !contextId.isBlank()) {
            if (!academiaIds.stream().allMatch(contextId::equals)) {
                return false;
            }
        } else if (TenantContext.isInHttpRequest()) {
            return false;
        }
        Object principal = authentication.getPrincipal();
        if (principal instanceof CustomUserDetails userDetails) {
            if (userDetails.getAcademiaPermissoes() == null) {
                return false;
            }
            for (String id : academiaIds) {
                Set<Permissao> perms = userDetails.getAcademiaPermissoes().get(id);
                if (perms == null || perms.isEmpty()) {
                    return false;
                }
            }
            return true;
        }
        if (principal instanceof String p && p.startsWith("api-key:")) {
            return contextId != null && academiaIds.stream().allMatch(contextId::equals);
        }
        return false;
    }

    public boolean isCurrentUser(String userId) {
        if (userId == null) return false;
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!isAuthenticated(authentication)) return false;
        if (authentication.getPrincipal() instanceof CustomUserDetails userDetails) {
            return userId.equals(userDetails.getUser().getId());
        }
        return false;
    }

    public boolean isSuperAdmin() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!isAuthenticated(authentication)) return false;
        return authentication.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("SUPER_ADMIN"));
    }

    public boolean hasNoTenants() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!isAuthenticated(authentication)) {
            return false;
        }
        if (authentication.getPrincipal() instanceof CustomUserDetails userDetails) {
            return userDetails.getAcademiaPermissoes() == null
                    || userDetails.getAcademiaPermissoes().isEmpty();
        }
        return false;
    }

    private static boolean isAuthenticated(Authentication auth) {
        return auth != null
                && auth.isAuthenticated()
                && !(auth instanceof AnonymousAuthenticationToken)
                && !"anonymousUser".equals(auth.getPrincipal());
    }
}
