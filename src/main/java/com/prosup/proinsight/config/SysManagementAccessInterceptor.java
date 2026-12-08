package com.prosup.proinsight.config;

import com.prosup.proinsight.service.AuthorizationService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.NoSuchElementException;

/**
 * Defesa em profundidade para o console de administração (/sys-mgmt).
 *
 * <p>O {@code SysManagementController} já valida SUPER_ADMIN em cada método, mas
 * essa checagem é fácil de esquecer em novos endpoints. Este interceptor garante
 * que toda a árvore de rotas exija SUPER_ADMIN, mantendo o comportamento
 * "stealth" de responder 404 para quem não é super administrador.</p>
 */
@Component
public class SysManagementAccessInterceptor implements HandlerInterceptor {

    private final AuthorizationService authorizationService;

    public SysManagementAccessInterceptor(AuthorizationService authorizationService) {
        this.authorizationService = authorizationService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request,
                             HttpServletResponse response,
                             Object handler) {
        if (!authorizationService.isSuperAdmin()) {
            throw new NoSuchElementException("Recurso não encontrado");
        }
        return true;
    }
}
