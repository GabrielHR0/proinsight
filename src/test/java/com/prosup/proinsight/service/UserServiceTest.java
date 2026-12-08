package com.prosup.proinsight.service;

import com.prosup.proinsight.bootstrap.RoleInitializer;
import com.prosup.proinsight.domain.enums.Permissao;
import com.prosup.proinsight.infrastructure.persistence.document.EntitlementSource;
import com.prosup.proinsight.infrastructure.persistence.document.RoleDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantEntitlement;
import com.prosup.proinsight.infrastructure.persistence.document.TenantType;
import com.prosup.proinsight.infrastructure.persistence.document.UserDocument;
import com.prosup.proinsight.infrastructure.persistence.repository.RoleRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.TenantRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.UserRepository;
import com.prosup.proinsight.infrastructure.transaction.MongoTransactionExecutor;
import com.prosup.proinsight.testutil.TestDocumentGenerator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private RoleRepository roleRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    private UserService service;

    @BeforeEach
    void setUp() {
        service = new UserService(userRepository, roleRepository, passwordEncoder);
    }

    @Test
    @DisplayName("valida roles distintas com uma única consulta ao repositório")
    void validaRolesComUmaConsulta() {
        var academiaRoles = Map.of(
                "academia-a", Set.of("r1", "r2"),
                "academia-b", Set.of("r1"));
        when(roleRepository.findAllById(Set.of("r1", "r2")))
                .thenReturn(List.of(role("r1"), role("r2")));
        when(passwordEncoder.encode("senha")).thenReturn("hash");
        when(userRepository.save(any(UserDocument.class))).thenAnswer(inv -> {
            UserDocument doc = inv.getArgument(0);
            doc.setId("user-1");
            return doc;
        });

        var user = service.register(
                "trainer", "trainer@test.com", "senha",
                academiaRoles, null, TestDocumentGenerator.nextValidCpf());

        assertThat(user.getId()).isEqualTo("user-1");
        assertThat(user.getAcademiaRoles()).containsKeys("academia-a", "academia-b");
        verify(roleRepository, times(1)).findAllById(any());
        verify(roleRepository, never()).existsById(any());
    }

    @Test
    @DisplayName("rejeita role ausente após consulta em lote")
    void rejeitaRoleAusente() {
        when(roleRepository.findAllById(any())).thenReturn(List.of(role("r1")));

        assertThatThrownBy(() -> service.register(
                "trainer", "trainer@test.com", "senha",
                Map.of("academia-a", Set.of("r1", "r2")), null, TestDocumentGenerator.nextValidCpf()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Role id not found: r2");

        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("não consulta roles quando o conjunto é vazio")
    void naoConsultaQuandoNaoHaRoles() {
        when(passwordEncoder.encode("senha")).thenReturn("hash");
        when(userRepository.save(any(UserDocument.class))).thenAnswer(inv -> {
            UserDocument doc = inv.getArgument(0);
            doc.setId("user-2");
            return doc;
        });

        service.register(
                "trainer", "trainer@test.com", "senha",
                Map.of("academia-a", Set.of()), null, TestDocumentGenerator.nextValidCpf());

        verify(roleRepository, never()).findAllById(any());
        verify(roleRepository, never()).existsById(any());
    }

    @Test
    @DisplayName("normaliza CPF formatado para 11 dígitos antes de salvar")
    void normalizaCpfFormatadoAntesDeSalvar() {
        String rawCpf = TestDocumentGenerator.nextValidCpf();
        String formattedCpf = " " + TestDocumentGenerator.formatCpf(rawCpf) + " ";

        when(passwordEncoder.encode("senha")).thenReturn("hash");
        when(userRepository.findByCpf(rawCpf)).thenReturn(Optional.empty());
        when(userRepository.save(any(UserDocument.class))).thenAnswer(inv -> {
            UserDocument doc = inv.getArgument(0);
            doc.setId("user-3");
            return doc;
        });

        var user = service.register(
                "trainer3", "trainer3@test.com", "senha",
                Map.of(), null, formattedCpf);

        ArgumentCaptor<UserDocument> captor = ArgumentCaptor.forClass(UserDocument.class);
        verify(userRepository).save(captor.capture());
        assertThat(captor.getValue().getCpf()).isEqualTo(rawCpf);
        assertThat(user.getCpf()).isEqualTo(rawCpf);
    }

    @Test
    @DisplayName("rejeita CPF duplicado normalizado com DuplicateKeyException")
    void rejeitaCpfDuplicadoComDuplicateKey() {
        String rawCpf = TestDocumentGenerator.nextValidCpf();
        UserDocument existing = new UserDocument();
        existing.setId("existing-1");
        existing.setCpf(rawCpf);

        when(passwordEncoder.encode("senha")).thenReturn("hash");
        when(userRepository.findByCpf(rawCpf)).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.register(
                "dup", "dup@test.com", "senha",
                Map.of(), null, TestDocumentGenerator.formatCpf(rawCpf)))
                .isInstanceOf(DuplicateKeyException.class);

        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("rejeita role super_admin_role com IllegalArgumentException")
    void rejeitaSuperAdminRole() {
        var superRole = new RoleDocument("super_admin_role", "super", null, Set.of(Permissao.SUPER_ADMIN));
        when(roleRepository.findAllById(Set.of("super_admin_role"))).thenReturn(List.of(superRole));

        assertThatThrownBy(() -> service.register(
                "escalate", "esc@test.com", "senha",
                Map.of("academia-a", Set.of("super_admin_role")), null, TestDocumentGenerator.nextValidCpf()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("SUPER_ADMIN");

        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("rejeita role customizada que contenha Permissao.SUPER_ADMIN")
    void rejeitaRoleCustomizadaComSuperAdmin() {
        var customRole = new RoleDocument("custom_sa", "custom", null, Set.of(Permissao.CLIENTES_LER, Permissao.SUPER_ADMIN));
        when(roleRepository.findAllById(Set.of("custom_sa"))).thenReturn(List.of(customRole));

        assertThatThrownBy(() -> service.register(
                "escalate2", "esc2@test.com", "senha",
                Map.of("academia-a", Set.of("custom_sa")), null, TestDocumentGenerator.nextValidCpf()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("SUPER_ADMIN");

        verify(userRepository, never()).save(any());
    }

    private static RoleDocument role(String id) {
        return new RoleDocument(id, id, null, Set.of());
    }

    @Test
    @DisplayName("register com tenantRepository sincroniza members em ACADEMIA e bloqueia PERSONAL_AUTONOMO / seats cheios / inexistente")
    void register_withTenantRepository_syncsMembersAndEnforcesGuards() {
        TenantRepository tenantRepo = org.mockito.Mockito.mock(TenantRepository.class);
        MongoTransactionExecutor tx = org.mockito.Mockito.mock(MongoTransactionExecutor.class);
        when(tx.execute(any(Supplier.class))).thenAnswer(inv -> ((Supplier<?>) inv.getArgument(0)).get());

        UserService txService = new UserService(userRepository, roleRepository, passwordEncoder, null, tenantRepo, tx);
        RoleDocument evalRole = new RoleDocument(RoleInitializer.ROLE_EVALUATOR_ID, "evaluator", null, Set.of());
        when(roleRepository.findAllById(any())).thenReturn(List.of(evalRole));
        when(passwordEncoder.encode(any())).thenReturn("hash");

        // Nonexistent tenant -> 404 NoSuchElementException
        when(tenantRepo.findById("missing")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> txService.register(
                "u1", "u1@test.com", "pw",
                Map.of("missing", Set.of(RoleInitializer.ROLE_EVALUATOR_ID)),
                null, TestDocumentGenerator.nextValidCpf()))
                .isInstanceOf(NoSuchElementException.class);

        // PERSONAL_AUTONOMO -> 422 IllegalStateException
        TenantDocument personal = new TenantDocument("t-p", TenantType.PERSONAL_AUTONOMO, "P", "p", null, null, "own");
        when(tenantRepo.findById("t-p")).thenReturn(Optional.of(personal));
        assertThatThrownBy(() -> txService.register(
                "u2", "u2@test.com", "pw",
                Map.of("t-p", Set.of(RoleInitializer.ROLE_EVALUATOR_ID)),
                null, TestDocumentGenerator.nextValidCpf()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("PERSONAL_AUTONOMO");

        // ACADEMIA with 2 seats and 1 owner -> succeeds and adds new user id to tenant.members
        TenantDocument acad = new TenantDocument("t-a", TenantType.ACADEMIA, "Gym", "gym", null, null, "own");
        acad.setMembers(new HashSet<>(Set.of("own")));
        acad.getTenantEntitlements().add(new TenantEntitlement("seats", 2L, EntitlementSource.TRIAL, Instant.now().plusSeconds(3600)));
        when(tenantRepo.findById("t-a")).thenReturn(Optional.of(acad));
        when(userRepository.save(any(UserDocument.class))).thenAnswer(inv -> {
            UserDocument d = inv.getArgument(0);
            d.setId("new-staff-1");
            return d;
        });
        when(tenantRepo.save(any(TenantDocument.class))).thenAnswer(inv -> inv.getArgument(0));

        txService.register(
                "staff1", "staff1@test.com", "pw",
                Map.of("t-a", Set.of(RoleInitializer.ROLE_EVALUATOR_ID)),
                null, TestDocumentGenerator.nextValidCpf());

        assertThat(acad.getMembers()).containsExactlyInAnyOrder("own", "new-staff-1");

        // Now 2/2 seats full -> next register fails with IllegalStateException
        assertThatThrownBy(() -> txService.register(
                "staff2", "staff2@test.com", "pw",
                Map.of("t-a", Set.of(RoleInitializer.ROLE_EVALUATOR_ID)),
                null, TestDocumentGenerator.nextValidCpf()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SEATS");
    }
}
