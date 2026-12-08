package com.prosup.proinsight.service;

import com.prosup.proinsight.api.dto.request.CreateInviteRequest;
import com.prosup.proinsight.api.dto.response.TenantInviteResponse;
import com.prosup.proinsight.api.dto.response.TenantResponse;
import com.prosup.proinsight.bootstrap.RoleInitializer;
import com.prosup.proinsight.domain.enums.Permissao;
import com.prosup.proinsight.infrastructure.persistence.document.EntitlementSource;
import com.prosup.proinsight.infrastructure.persistence.document.RoleDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantEntitlement;
import com.prosup.proinsight.infrastructure.persistence.document.TenantInviteDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantType;
import com.prosup.proinsight.infrastructure.persistence.document.UserDocument;
import com.prosup.proinsight.infrastructure.persistence.mapper.TenantMapper;
import com.prosup.proinsight.infrastructure.persistence.repository.RoleRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.TenantInviteRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.TenantRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.UserRepository;
import com.prosup.proinsight.infrastructure.transaction.MongoTransactionExecutor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TenantInviteServiceTest {

    @Mock private TenantInviteRepository tenantInviteRepository;
    @Mock private TenantRepository tenantRepository;
    @Mock private UserRepository userRepository;
    @Mock private RoleRepository roleRepository;
    @Mock private UserPermissionService userPermissionService;
    @Mock private MongoTransactionExecutor transactionExecutor;
    @Mock private MongoTemplate mongoTemplate;

    private final TenantMapper tenantMapper = new TenantMapper();
    private TenantInviteService service;

    @BeforeEach
    void setUp() {
        lenient().when(transactionExecutor.execute(any(Supplier.class)))
                .thenAnswer(inv -> ((Supplier<?>) inv.getArgument(0)).get());
        service = new TenantInviteService(
                tenantInviteRepository,
                tenantRepository,
                userRepository,
                roleRepository,
                userPermissionService,
                transactionExecutor,
                mongoTemplate,
                tenantMapper);
    }

    @Test
    @DisplayName("createInvite usa role_evaluator, maxUses=1 e 72h por padrão")
    void createInvite_padroes() {
        TenantDocument tenant = new TenantDocument("t-1", TenantType.ACADEMIA, "Iron", "iron", null, null, "owner-1");
        tenant.getTenantEntitlements().add(new TenantEntitlement("seats", 5L, EntitlementSource.TRIAL, Instant.now().plusSeconds(3600)));
        RoleDocument evalRole = new RoleDocument(RoleInitializer.ROLE_EVALUATOR_ID, "evaluator", null, Set.of(Permissao.PROTOCOLOS_LER));

        when(tenantRepository.findById("t-1")).thenReturn(Optional.of(tenant));
        when(roleRepository.findById(RoleInitializer.ROLE_EVALUATOR_ID)).thenReturn(Optional.of(evalRole));
        when(tenantInviteRepository.existsByCode(any())).thenReturn(false);
        when(tenantInviteRepository.save(any(TenantInviteDocument.class))).thenAnswer(inv -> {
            TenantInviteDocument doc = inv.getArgument(0);
            doc.setId("inv-1");
            return doc;
        });

        TenantInviteResponse resp = service.createInvite("t-1", "owner-1", null);

        assertThat(resp.id()).isEqualTo("inv-1");
        assertThat(resp.code()).hasSize(8).matches("^[A-Z0-9]{8}$");
        assertThat(resp.roleId()).isEqualTo(RoleInitializer.ROLE_EVALUATOR_ID);
        assertThat(resp.maxUses()).isEqualTo(1);
        assertThat(resp.usedCount()).isZero();
        assertThat(resp.active()).isTrue();
        assertThat(resp.expiresAt()).isAfter(Instant.now().plusSeconds(70 * 3600));
    }

    @Test
    @DisplayName("createInvite rejeita role com SUPER_ADMIN")
    void createInvite_rejeitaSuperAdmin() {
        TenantDocument tenant = new TenantDocument("t-1", TenantType.ACADEMIA, "Iron", "iron", null, null, "owner-1");
        tenant.getTenantEntitlements().add(new TenantEntitlement("seats", 5L, EntitlementSource.TRIAL, Instant.now().plusSeconds(3600)));
        RoleDocument superRole = new RoleDocument("super_admin_role", "super", null, Set.of(Permissao.SUPER_ADMIN));

        when(tenantRepository.findById("t-1")).thenReturn(Optional.of(tenant));
        when(roleRepository.findById("super_admin_role")).thenReturn(Optional.of(superRole));

        assertThatThrownBy(() -> service.createInvite("t-1", "owner-1", new CreateInviteRequest("super_admin_role", 1, 24)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("SUPER_ADMIN");
    }

    @Test
    @DisplayName("revokeInvite impede IDOR entre tenants diferentes")
    void revokeInvite_impedeIdor() {
        TenantInviteDocument invite = new TenantInviteDocument();
        invite.setId("inv-1");
        invite.setTenantId("t-other");
        invite.setActive(true);
        when(tenantInviteRepository.findById("inv-1")).thenReturn(Optional.of(invite));

        assertThatThrownBy(() -> service.revokeInvite("t-1", "inv-1"))
                .isInstanceOf(NoSuchElementException.class);
    }

    @Test
    @DisplayName("acceptInvite rejeita código revogado, expirado, esgotado e limite de seats")
    void acceptInvite_validacoesDeNegocio() {
        TenantInviteDocument invite = new TenantInviteDocument();
        invite.setId("inv-1");
        invite.setCode("CODE1234");
        invite.setTenantId("t-1");
        invite.setRoleId(RoleInitializer.ROLE_EVALUATOR_ID);
        invite.setMaxUses(1);
        invite.setUsedCount(0);
        invite.setActive(false);
        invite.setExpiresAt(Instant.now().plusSeconds(3600));
        when(tenantInviteRepository.findByCode("CODE1234")).thenReturn(Optional.of(invite));

        assertThatThrownBy(() -> service.acceptInvite("u-1", "code1234"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("revogado");

        invite.setActive(true);
        invite.setExpiresAt(Instant.now().minusSeconds(60));
        assertThatThrownBy(() -> service.acceptInvite("u-1", "CODE1234"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("expirou");

        invite.setExpiresAt(Instant.now().plusSeconds(3600));
        invite.setUsedCount(1);
        assertThatThrownBy(() -> service.acceptInvite("u-1", "CODE1234"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("limite máximo de usos");

        invite.setUsedCount(0);
        TenantDocument tenant = new TenantDocument("t-1", TenantType.ACADEMIA, "Iron", "iron", null, null, "owner-1");
        tenant.setMembers(new HashSet<>(Set.of("existing-member")));
        tenant.getTenantEntitlements().add(new TenantEntitlement("seats", 1L, EntitlementSource.TRIAL, Instant.now().plusSeconds(3600)));
        UserDocument user = new UserDocument("u-1", "user1", "u1@test.com", "pw", new HashMap<>(), true);

        when(tenantRepository.findById("t-1")).thenReturn(Optional.of(tenant));
        when(userRepository.findById("u-1")).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> service.acceptInvite("u-1", "CODE1234"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Limite de membros");
    }

    @Test
    @DisplayName("acceptInvite válido incrementa usedCount, sincroniza Tenant/User e evicta cache")
    void acceptInvite_sucesso() {
        TenantInviteDocument invite = new TenantInviteDocument();
        invite.setId("inv-1");
        invite.setCode("JOIN9999");
        invite.setTenantId("t-1");
        invite.setRoleId(RoleInitializer.ROLE_EMPLOYEE_ID);
        invite.setMaxUses(5);
        invite.setUsedCount(0);
        invite.setActive(true);
        invite.setExpiresAt(Instant.now().plusSeconds(3600));

        TenantDocument tenant = new TenantDocument("t-1", TenantType.ACADEMIA, "Iron", "iron", null, null, "owner-1");
        tenant.setMembers(new HashSet<>());
        tenant.getTenantEntitlements().add(new TenantEntitlement("seats", 5L, EntitlementSource.TRIAL, Instant.now().plusSeconds(3600)));

        UserDocument user = new UserDocument("u-2", "joao", "joao@test.com", "pw", new HashMap<>(), true);

        when(tenantInviteRepository.findByCode("JOIN9999")).thenReturn(Optional.of(invite));
        when(tenantRepository.findById("t-1")).thenReturn(Optional.of(tenant));
        when(userRepository.findById("u-2")).thenReturn(Optional.of(user));
        when(mongoTemplate.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class), eq(TenantInviteDocument.class)))
                .thenReturn(invite);
        when(tenantRepository.save(any(TenantDocument.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userRepository.save(any(UserDocument.class))).thenAnswer(inv -> inv.getArgument(0));

        TenantResponse res = service.acceptInvite("u-2", " join9999 ");

        assertThat(res.members()).contains("u-2");
        assertThat(user.getTenantIds()).contains("t-1");
        assertThat(user.getAcademiaRoles().get("t-1")).contains(RoleInitializer.ROLE_EMPLOYEE_ID);
        verify(userPermissionService).evict("u-2");
    }

    @Test
    @DisplayName("createInvite rejeita PERSONAL_AUTONOMO e seatLimit <= 1 com IllegalStateException")
    void createInvite_rejeitaPersonalESeatLimit1() {
        TenantDocument personal = new TenantDocument("t-p", TenantType.PERSONAL_AUTONOMO, "Personal", "personal", null, null, "owner-1");
        personal.getTenantEntitlements().add(new TenantEntitlement("seats", 5L, EntitlementSource.TRIAL, Instant.now().plusSeconds(3600)));
        when(tenantRepository.findById("t-p")).thenReturn(Optional.of(personal));

        assertThatThrownBy(() -> service.createInvite("t-p", "owner-1", null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("PERSONAL_AUTONOMO");

        TenantDocument singleSeatAcad = new TenantDocument("t-1s", TenantType.ACADEMIA, "Solo", "solo", null, null, "owner-1");
        singleSeatAcad.getTenantEntitlements().add(new TenantEntitlement("seats", 1L, EntitlementSource.TRIAL, Instant.now().plusSeconds(3600)));
        when(tenantRepository.findById("t-1s")).thenReturn(Optional.of(singleSeatAcad));

        assertThatThrownBy(() -> service.createInvite("t-1s", "owner-1", null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("1 assento");
    }
}
