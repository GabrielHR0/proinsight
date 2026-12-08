package com.prosup.proinsight.config;

import com.prosup.proinsight.service.AuthorizationService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.NoSuchElementException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SysManagementAccessInterceptorTest {

    private final AuthorizationService authorizationService = Mockito.mock(AuthorizationService.class);
    private final SysManagementAccessInterceptor interceptor =
            new SysManagementAccessInterceptor(authorizationService);

    @Test
    @DisplayName("Não-super-admin recebe 404 (stealth) mesmo sem passar pelo controller")
    void nonSuperAdmin_isRejectedAsNotFound() {
        Mockito.when(authorizationService.isSuperAdmin()).thenReturn(false);

        assertThatThrownBy(() -> interceptor.preHandle(
                new MockHttpServletRequest("GET", "/api/v1/sys-mgmt/v1/overview"),
                new MockHttpServletResponse(),
                new Object()))
                .isInstanceOf(NoSuchElementException.class);
    }

    @Test
    @DisplayName("Super-admin segue para o handler")
    void superAdmin_isAllowed() {
        Mockito.when(authorizationService.isSuperAdmin()).thenReturn(true);

        boolean allowed = interceptor.preHandle(
                new MockHttpServletRequest("GET", "/api/v1/sys-mgmt/v1/overview"),
                new MockHttpServletResponse(),
                new Object());

        assertThat(allowed).isTrue();
    }
}
