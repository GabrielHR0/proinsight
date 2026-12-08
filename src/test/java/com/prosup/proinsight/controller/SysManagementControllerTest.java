package com.prosup.proinsight.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.prosup.proinsight.api.controller.api.v1.SysManagementController;
import com.prosup.proinsight.api.dto.request.SysAssignPlanRequest;
import com.prosup.proinsight.api.handler.GlobalExceptionHandler;
import com.prosup.proinsight.infrastructure.persistence.document.PlanDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantType;
import com.prosup.proinsight.infrastructure.persistence.document.UserDocument;
import com.prosup.proinsight.infrastructure.persistence.repository.*;
import com.prosup.proinsight.service.AuthorizationService;
import com.prosup.proinsight.service.RefreshTokenService;
import com.prosup.proinsight.service.TenantService;
import com.prosup.proinsight.service.UserPermissionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.*;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(MockitoExtension.class)
class SysManagementControllerTest {

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Mock
    private UserRepository userRepository;

    @Mock
    private TenantRepository tenantRepository;

    @Mock
    private PlanRepository planRepository;

    @Mock
    private PlanPriceRepository planPriceRepository;

    @Mock
    private ClienteRepository clienteRepository;

    @Mock
    private TenantService tenantService;

    @Mock
    private AuthorizationService authorizationService;

    @Mock
    private UserPermissionService userPermissionService;

    @Mock
    private RefreshTokenService refreshTokenService;

    @BeforeEach
    void setUp() {
        SysManagementController controller = new SysManagementController(
                userRepository,
                tenantRepository,
                planRepository,
                planPriceRepository,
                clienteRepository,
                tenantService,
                authorizationService,
                userPermissionService,
                refreshTokenService
        );

        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private TenantDocument createTenant(String id, String name, TenantType type, String ownerId) {
        TenantDocument t = new TenantDocument(id, type, name, name.toLowerCase().replace(" ", "-"), "00000000000100", name, ownerId);
        t.setActive(true);
        return t;
    }

    @Test
    @DisplayName("Acesso negado: Retorna 404 (Not Found) quando solicitante NÃO é SUPER_ADMIN")
    void deveRetornar404QuandoNaoForSuperAdmin() throws Exception {
        when(authorizationService.isSuperAdmin()).thenReturn(false);

        mockMvc.perform(get("/sys-mgmt/v1/overview"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));

        mockMvc.perform(get("/sys-mgmt/v1/users"))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/sys-mgmt/v1/tenants"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("GET /sys-mgmt/v1/overview retorna métricas globais quando for SUPER_ADMIN")
    void deveRetornarOverviewComSucesso() throws Exception {
        when(authorizationService.isSuperAdmin()).thenReturn(true);
        when(userRepository.count()).thenReturn(15L);
        when(tenantRepository.count()).thenReturn(5L);
        when(clienteRepository.count()).thenReturn(120L);
        when(planRepository.count()).thenReturn(4L);
        when(planPriceRepository.count()).thenReturn(8L);

        TenantDocument t1 = createTenant("t-1", "Academia Fit", TenantType.ACADEMIA, "u-1");
        t1.setActivePlanKey("pro");
        when(tenantRepository.findAll()).thenReturn(List.of(t1));

        mockMvc.perform(get("/sys-mgmt/v1/overview"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalUsers").value(15))
                .andExpect(jsonPath("$.totalTenants").value(5))
                .andExpect(jsonPath("$.activeTenants").value(1))
                .andExpect(jsonPath("$.activePlansAssigned").value(1))
                .andExpect(jsonPath("$.totalClientes").value(120));
    }

    @Test
    @DisplayName("GET /sys-mgmt/v1/users lista usuários paginados com tenants agregados e clamp de size")
    void deveListarUsuariosComTenants() throws Exception {
        when(authorizationService.isSuperAdmin()).thenReturn(true);

        UserDocument user = new UserDocument("u-1", "Gabriel", "gabriel@test.com", "pass", Map.of(), true);
        when(userRepository.findAll(any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(user)));

        TenantDocument tenant = createTenant("t-1", "Studio Pro", TenantType.PERSONAL_AUTONOMO, "u-1");
        tenant.setActivePlanKey("starter");
        when(tenantRepository.findByOwnerIdIn(List.of("u-1"))).thenReturn(List.of(tenant));
        when(tenantRepository.findByMembersIn(List.of("u-1"))).thenReturn(List.of());
        when(clienteRepository.countByAcademiaId("t-1")).thenReturn(10L);

        mockMvc.perform(get("/sys-mgmt/v1/users")
                        .param("page", "-1")
                        .param("size", "500"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].email").value("gabriel@test.com"))
                .andExpect(jsonPath("$.content[0].ownedTenants.length()").value(1))
                .andExpect(jsonPath("$.content[0].ownedTenants[0].name").value("Studio Pro"))
                .andExpect(jsonPath("$.totalElements").value(1));

        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(userRepository).findAll(pageableCaptor.capture());
        org.assertj.core.api.Assertions.assertThat(pageableCaptor.getValue().getPageNumber()).isZero();
        org.assertj.core.api.Assertions.assertThat(pageableCaptor.getValue().getPageSize()).isEqualTo(100);
    }

    @Test
    @DisplayName("GET /sys-mgmt/v1/tenants lista tenants paginados")
    void deveListarTenants() throws Exception {
        when(authorizationService.isSuperAdmin()).thenReturn(true);

        UserDocument owner = new UserDocument("u-1", "Dono", "dono@test.com", "pass", Map.of(), true);
        when(userRepository.findAllById(Set.of("u-1"))).thenReturn(List.of(owner));

        TenantDocument tenant = createTenant("t-1", "Gym Alpha", TenantType.ACADEMIA, "u-1");
        when(tenantRepository.findAll(any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(tenant)));
        when(clienteRepository.countByAcademiaId("t-1")).thenReturn(45L);

        mockMvc.perform(get("/sys-mgmt/v1/tenants")
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].name").value("Gym Alpha"))
                .andExpect(jsonPath("$.content[0].ownerName").value("Dono"))
                .andExpect(jsonPath("$.content[0].clientesCount").value(45))
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    @DisplayName("PATCH /sys-mgmt/v1/users/{id}/toggle-active alterna status do usuário")
    void deveAlternarStatusUsuario() throws Exception {
        when(authorizationService.isSuperAdmin()).thenReturn(true);

        UserDocument user = new UserDocument("u-1", "User", "user@test.com", "pass", Map.of(), true);
        when(userRepository.findById("u-1")).thenReturn(Optional.of(user));

        mockMvc.perform(patch("/sys-mgmt/v1/users/u-1/toggle-active"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value("u-1"))
                .andExpect(jsonPath("$.active").value(false));

        verify(userRepository).save(argThat(u -> !u.isActive() && u.getTokenValidAfter() != null));
        verify(userPermissionService).evict("u-1");
        verify(refreshTokenService).revokeAllByUserId("u-1");
    }

    @Test
    @DisplayName("PATCH /sys-mgmt/v1/users/{id}/toggle-active ao reativar evicta cache sem revogar tokens")
    void deveReativarUsuarioSemRevogarTokens() throws Exception {
        when(authorizationService.isSuperAdmin()).thenReturn(true);

        UserDocument user = new UserDocument("u-1", "User", "user@test.com", "pass", Map.of(), false);
        when(userRepository.findById("u-1")).thenReturn(Optional.of(user));

        mockMvc.perform(patch("/sys-mgmt/v1/users/u-1/toggle-active"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value("u-1"))
                .andExpect(jsonPath("$.active").value(true));

        verify(userPermissionService).evict("u-1");
        verify(refreshTokenService, never()).revokeAllByUserId(any());
    }

    @Test
    @DisplayName("PATCH /sys-mgmt/v1/tenants/{id}/toggle-active alterna status do tenant")
    void deveAlternarStatusTenant() throws Exception {
        when(authorizationService.isSuperAdmin()).thenReturn(true);

        TenantDocument tenant = createTenant("t-1", "Gym", TenantType.ACADEMIA, "u-1");
        tenant.setActive(true);
        tenant.setMembers(new HashSet<>(Set.of("u-1", "u-2")));
        when(tenantRepository.findById("t-1")).thenReturn(Optional.of(tenant));

        UserDocument owner = new UserDocument("u-1", "Owner", "owner@test.com", "pass", Map.of(), true);
        UserDocument member = new UserDocument("u-2", "Member", "member@test.com", "pass", Map.of(), true);
        when(userRepository.findAllById(any())).thenReturn(List.of(owner, member));

        mockMvc.perform(patch("/sys-mgmt/v1/tenants/t-1/toggle-active"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tenantId").value("t-1"))
                .andExpect(jsonPath("$.active").value(false));

        verify(tenantRepository).save(argThat(t -> !t.isActive()));
        verify(userRepository, times(2)).save(argThat(u -> u.getTokenValidAfter() != null));
        verify(userPermissionService).evict("u-1");
        verify(userPermissionService).evict("u-2");
        verify(refreshTokenService).revokeAllByUserId("u-1");
        verify(refreshTokenService).revokeAllByUserId("u-2");
    }

    @Test
    @DisplayName("POST /sys-mgmt/v1/tenants/{id}/assign-plan atribui plano ao tenant")
    void deveAtribuirPlanoAoTenant() throws Exception {
        when(authorizationService.isSuperAdmin()).thenReturn(true);

        TenantDocument tenant = createTenant("t-1", "Gym", TenantType.ACADEMIA, "u-1");
        tenant.setActivePlanKey("pro");
        when(tenantRepository.findById("t-1")).thenReturn(Optional.of(tenant));

        PlanDocument plan = new PlanDocument();
        plan.setId("pro");
        when(planRepository.findByIdAndActiveTrue("pro")).thenReturn(Optional.of(plan));

        UserDocument owner = new UserDocument("u-1", "Owner", "owner@test.com", "pass", Map.of(), true);
        when(userRepository.findById("u-1")).thenReturn(Optional.of(owner));

        SysAssignPlanRequest req = new SysAssignPlanRequest("pro", null, 60, null, "Manual Override");

        mockMvc.perform(post("/sys-mgmt/v1/tenants/t-1/assign-plan")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("t-1"));

        verify(tenantService).purchasePlan("t-1", "pro", null, null);
    }
}
