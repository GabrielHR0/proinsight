package com.prosup.proinsight.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.prosup.proinsight.api.controller.api.v1.AdminUserController;
import com.prosup.proinsight.api.handler.GlobalExceptionHandler;
import com.prosup.proinsight.infrastructure.persistence.document.UserDocument;
import com.prosup.proinsight.infrastructure.persistence.repository.UserRepository;
import com.prosup.proinsight.service.RefreshTokenService;
import com.prosup.proinsight.service.UserPermissionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(MockitoExtension.class)
class AdminUserControllerTest {

    private MockMvc mockMvc;

    @Mock
    private UserRepository userRepository;
    @Mock
    private UserPermissionService userPermissionService;
    @Mock
    private RefreshTokenService refreshTokenService;

    @BeforeEach
    void setUp() {
        AdminUserController controller = new AdminUserController(
                userRepository, userPermissionService, refreshTokenService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("GET /admin/users lista todos os usuários do sistema")
    void deveListarTodosOsUsuarios() throws Exception {
        UserDocument u1 = new UserDocument("u-1", "admin", "admin@sec.com", "hash", Map.of(), true);
        UserDocument u2 = new UserDocument("u-2", "beta", "beta@sec.com", "hash", Map.of(), true);
        PageImpl<UserDocument> page = new PageImpl<>(
                List.of(u1, u2), PageRequest.of(0, 20), 2);
        when(userRepository.findAll(any(Pageable.class))).thenReturn(page);

        mockMvc.perform(get("/admin/users"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].email").value("admin@sec.com"))
                .andExpect(jsonPath("$.content[1].email").value("beta@sec.com"))
                .andExpect(jsonPath("$.hasMore").value(false))
                .andExpect(jsonPath("$.totalElements").value(2));

        verify(userRepository).findAll(any(Pageable.class));
    }

    @Test
    @DisplayName("GET /admin/users/{id} retorna dados do usuário")
    void deveRetornarUsuarioPorId() throws Exception {
        UserDocument u = new UserDocument("u-1", "admin", "admin@sec.com", "hash", Map.of(), true);
        when(userRepository.findById("u-1")).thenReturn(Optional.of(u));

        mockMvc.perform(get("/admin/users/u-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("u-1"))
                .andExpect(jsonPath("$.userName").value("admin"));
    }

    @Test
    @DisplayName("PATCH /admin/users/{id}/toggle-active alterna o status ativo do usuário")
    void deveAlternarStatusAtivo() throws Exception {
        UserDocument u = new UserDocument("u-1", "admin", "admin@sec.com", "hash", Map.of(), true);
        when(userRepository.findById("u-1")).thenReturn(Optional.of(u));
        when(userRepository.save(any(UserDocument.class))).thenAnswer(inv -> inv.getArgument(0));

        mockMvc.perform(patch("/admin/users/u-1/toggle-active"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));

        assertThat(u.isActive()).isFalse();
        assertThat(u.getTokenValidAfter()).isNotNull();
        verify(userRepository).save(u);
        verify(userPermissionService).evict("u-1");
        verify(refreshTokenService).revokeAllByUserId("u-1");
    }

    @Test
    @DisplayName("PATCH /admin/users/{id}/toggle-active ao reativar evicta cache mas não revoga refresh tokens")
    void deveReativarUsuarioSemRevogarTokens() throws Exception {
        UserDocument u = new UserDocument("u-1", "admin", "admin@sec.com", "hash", Map.of(), false);
        when(userRepository.findById("u-1")).thenReturn(Optional.of(u));
        when(userRepository.save(any(UserDocument.class))).thenAnswer(inv -> inv.getArgument(0));

        mockMvc.perform(patch("/admin/users/u-1/toggle-active"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true));

        assertThat(u.isActive()).isTrue();
        assertThat(u.getTokenValidAfter()).isNull();
        verify(userPermissionService).evict("u-1");
        verify(refreshTokenService, never()).revokeAllByUserId(any());
    }
}
