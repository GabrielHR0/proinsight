package com.prosup.proinsight.config;

import com.prosup.proinsight.domain.model.CustomUserDetails;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

public class TenantContextFilter extends OncePerRequestFilter {

    private final AccessDeniedHandler accessDeniedHandler;

    public TenantContextFilter(AccessDeniedHandler accessDeniedHandler) {
        this.accessDeniedHandler = accessDeniedHandler;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain)
            throws ServletException, IOException {
        try {
            TenantContext.setInHttpRequest(true);
            String academiaId = request.getHeader("X-Academia-Id");
            if (academiaId != null && !academiaId.isBlank()) {
                Authentication auth = SecurityContextHolder.getContext().getAuthentication();
                if (isAuthenticated(auth)) {
                    if (!hasAccess(auth, academiaId)) {
                        accessDeniedHandler.handle(
                                request,
                                response,
                                new AccessDeniedException("Acesso à academia não permitido."));
                        return;
                    }
                    TenantContext.setAcademiaId(academiaId);
                }
            }
            filterChain.doFilter(request, response);
        } finally {
            TenantContext.clear();
        }
    }

    private static boolean isAuthenticated(Authentication auth) {
        return auth != null
                && auth.isAuthenticated()
                && !(auth instanceof AnonymousAuthenticationToken)
                && !"anonymousUser".equals(auth.getPrincipal());
    }

    private boolean hasAccess(Authentication auth, String academiaId) {
        if (auth.getPrincipal() instanceof CustomUserDetails userDetails) {
            return userDetails.getAcademiaPermissoes() != null
                    && userDetails.getAcademiaPermissoes().containsKey(academiaId);
        }

        // Autenticação por API key: o tenant é definido pela própria chave.
        String keyTenant = TenantContext.getAcademiaId();
        return keyTenant != null && keyTenant.equals(academiaId);
    }
}
