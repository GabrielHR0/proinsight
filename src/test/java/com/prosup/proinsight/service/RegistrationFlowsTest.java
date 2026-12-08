package com.prosup.proinsight.service;

import com.prosup.proinsight.api.dto.request.RegisterRequest;
import com.prosup.proinsight.bootstrap.RoleInitializer;
import com.prosup.proinsight.config.JwtTokenProvider;
import com.prosup.proinsight.domain.enums.Permissao;
import com.prosup.proinsight.domain.model.CustomUserDetails;
import com.prosup.proinsight.domain.model.User;
import com.prosup.proinsight.infrastructure.persistence.document.RoleDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantType;
import com.prosup.proinsight.infrastructure.persistence.document.UserDocument;
import com.prosup.proinsight.infrastructure.persistence.repository.TenantRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.UserRepository;
import com.prosup.proinsight.infrastructure.transaction.MongoTransactionExecutor;
import com.prosup.proinsight.testutil.TestDocumentGenerator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Testes de validação dos fluxos de autorização:
 * 0. Tenantless user (simplificado) — registra sem tenant/CREF/CPF -> 0 tenants
 * 1. Personal user (explícito) — registra com TenantType.PERSONAL_AUTONOMO -> TenantType.PERSONAL_AUTONOMO
 * 2. Academia owner (com academia) — registra com nome de academia -> TenantType.ACADEMIA
 * 3. Invited user (convidado) — criado por admin via UserService
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RegistrationFlowsTest {

    @Mock private UserRepository userRepository;
    @Mock private TenantRepository tenantRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private RefreshTokenService refreshTokenService;
    @Mock private JwtTokenProvider jwtTokenProvider;
    @Mock private CustomUserDetailsService userDetailsService;
    @Mock private MongoTransactionExecutor transactionExecutor;

    private RegistrationService registrationService;
    private UserDocument savedUser;

    @BeforeEach
    void setUp() {
        AuthTokenService authTokenService = new AuthTokenService(
                userDetailsService, refreshTokenService, jwtTokenProvider);
        registrationService = new RegistrationService(
                userRepository, tenantRepository, passwordEncoder, authTokenService, transactionExecutor);

        savedUser = new UserDocument();
        savedUser.setId("user-123");
        savedUser.setUserName("testuser");
        savedUser.setEmail("test@test.com");
        savedUser.setPassword("hashed-pw");
        savedUser.setTenantIds(new HashSet<>());
        savedUser.setAcademiaRoles(new HashMap<>());

        when(transactionExecutor.execute(any(Supplier.class)))
                .thenAnswer(invocation -> ((Supplier<?>) invocation.getArgument(0)).get());
        when(passwordEncoder.encode(any())).thenReturn("hashed-pw");
        when(userRepository.findByEmail(any())).thenReturn(Optional.empty());
        when(userRepository.findByUserName(any())).thenReturn(Optional.empty());
        when(userRepository.save(any(UserDocument.class))).thenAnswer(inv -> {
            UserDocument doc = inv.getArgument(0);
            if (doc.getId() == null) {
                doc.setId("user-123");
            }
            savedUser = doc;
            return doc;
        });

        when(refreshTokenService.createRefreshToken(any())).thenReturn("refresh-token-123");
        when(jwtTokenProvider.generateToken(any())).thenReturn("jwt-token-xyz");
        when(jwtTokenProvider.getExpirationMs()).thenReturn(86400000L);

        when(userDetailsService.toUserDetails(any(User.class))).thenAnswer(inv -> {
            User domain = inv.getArgument(0);
            Map<String, Set<Permissao>> perms = new HashMap<>();
            if (domain.getAcademiaRoles() != null) {
                for (String tenantId : domain.getAcademiaRoles().keySet()) {
                    perms.put(tenantId, Set.of(Permissao.CLIENTES_LER, Permissao.PROTOCOLOS_LER));
                }
            }
            return new CustomUserDetails(
                    domain,
                    List.of(new SimpleGrantedAuthority("CLIENTES_LER")),
                    perms
            );
        });
    }

    private RegisterRequest buildRequest(String userName, String academiaNome) {
        var request = new RegisterRequest();
        request.setUserName(userName);
        request.setEmail(userName + "@test.com");
        request.setPassword("senha12345");
        request.setCref("CREF-001");
        request.setCpf(TestDocumentGenerator.nextValidCpf());
        if (academiaNome != null) {
            request.setAcademiaNome(academiaNome);
        } else {
            request.setTenantType(TenantType.PERSONAL_AUTONOMO);
        }
        return request;
    }

    @Nested
    @DisplayName("Flow 0: Tenantless User (simplificado)")
    class TenantlessUserFlow {

        @Test
        @DisplayName("registro sem tenant/CREF normaliza CPF formatado e não cria TenantDocument")
        void deveRegistrarSemTenantESemCrefECpf() {
            var request = new RegisterRequest();
            request.setUserName("novo_usuario");
            request.setEmail("novo@test.com");
            request.setPassword("senha12345");
            request.setCpf(" 529.982.247-25 ");

            var response = registrationService.register(request);

            verify(tenantRepository, never()).save(any());
            verify(userRepository, times(1)).save(any(UserDocument.class));
            assertThat(savedUser.getCref()).isNull();
            assertThat(savedUser.getCpf()).isEqualTo("52998224725");
            assertThat(savedUser.getTenantIds()).isEmpty();
            assertThat(savedUser.getAcademiaRoles()).isEmpty();
            assertThat(response.academiaPermissoes()).isEmpty();
        }
    }

    // ============================================================
    // FLOW 1: Personal User (sem academia)
    // ============================================================
    @Nested
    @DisplayName("Flow 1: Personal User (sem academia)")
    class PersonalUserFlow {

        @Test
        @DisplayName("deve criar TenantDocument com nome 'Personal - {userName}' e tipo PERSONAL_AUTONOMO")
        void deveCriarAcademiaPessoal() {
            var tenantDoc = new TenantDocument();
            tenantDoc.setId("personal-acad-001");
            when(tenantRepository.save(any())).thenReturn(tenantDoc);

            var request = buildRequest("personal_user", null);
            registrationService.register(request);

            var tenantCaptor = ArgumentCaptor.forClass(TenantDocument.class);
            verify(tenantRepository).save(tenantCaptor.capture());
            var savedTenant = tenantCaptor.getValue();

            assertThat(savedTenant.getType()).isEqualTo(TenantType.PERSONAL_AUTONOMO);
            assertThat(savedTenant.getName()).isEqualTo("Personal - personal_user");
            assertThat(savedTenant.getOwnerId()).isEqualTo("user-123");
            assertThat(savedTenant.getSettings().isAllowStaffSharing()).isFalse();
        }

        @Test
        @DisplayName("deve setar tenantIds no UserDocument com o ID do tenant pessoal")
        void deveSetarAcademiaIdsNoUser() {
            var tenantDoc = new TenantDocument();
            tenantDoc.setId("personal-acad-001");
            when(tenantRepository.save(any())).thenReturn(tenantDoc);

            var request = buildRequest("personal_user", null);
            registrationService.register(request);

            var userCaptor = ArgumentCaptor.forClass(UserDocument.class);
            verify(userRepository, times(2)).save(userCaptor.capture());

            var secondSave = userCaptor.getAllValues().get(1);
            assertThat(secondSave.getTenantIds()).contains("personal-acad-001");
        }

        @Test
        @DisplayName("deve setar academiaRoles com role_admin no tenant pessoal")
        void deveSetarAcademiaRolesComAdmin() {
            var tenantDoc = new TenantDocument();
            tenantDoc.setId("personal-acad-001");
            when(tenantRepository.save(any())).thenReturn(tenantDoc);

            var request = buildRequest("personal_user", null);
            registrationService.register(request);

            var userCaptor = ArgumentCaptor.forClass(UserDocument.class);
            verify(userRepository, times(2)).save(userCaptor.capture());

            var secondSave = userCaptor.getAllValues().get(1);
            assertThat(secondSave.getAcademiaRoles()).containsKey("personal-acad-001");
            assertThat(secondSave.getAcademiaRoles().get("personal-acad-001"))
                    .contains(RoleInitializer.ROLE_ADMIN_ID);
        }

        @Test
        @DisplayName("academiaPermissoes na resposta deve conter o tenantId como key")
        void deveRetornarPermissoesComAcademiaId() {
            var tenantDoc = new TenantDocument();
            tenantDoc.setId("personal-acad-001");
            when(tenantRepository.save(any())).thenReturn(tenantDoc);

            var request = buildRequest("personal_user", null);
            var response = registrationService.register(request);

            assertThat(response.academiaPermissoes()).containsKey("personal-acad-001");
            assertThat(response.academiaPermissoes().get("personal-acad-001")).isNotEmpty();
        }

        @Test
        @DisplayName("cref e cpf devem ser persistidos")
        void devePersistirCrefECpf() {
            var tenantDoc = new TenantDocument();
            tenantDoc.setId("personal-acad-001");
            when(tenantRepository.save(any())).thenReturn(tenantDoc);

            var request = buildRequest("personal_user", null);
            request.setCpf(" 529.982.247-25 ");
            registrationService.register(request);

            var userCaptor = ArgumentCaptor.forClass(UserDocument.class);
            verify(userRepository, times(2)).save(userCaptor.capture());

            var firstSave = userCaptor.getAllValues().get(0);
            assertThat(firstSave.getCref()).isEqualTo("CREF-001");
            assertThat(firstSave.getCpf()).isEqualTo("52998224725");
        }
    }

    // ============================================================
    // FLOW 2: Academia Owner (com academia)
    // ============================================================
    @Nested
    @DisplayName("Flow 2: Academia Owner (com academia)")
    class AcademiaOwnerFlow {

        @Test
        @DisplayName("deve criar TenantDocument com dados informados pelo user e tipo ACADEMIA")
        void deveCriarAcademiaComDadosInformados() {
            var tenantDoc = new TenantDocument();
            tenantDoc.setId("academia-xyz");
            when(tenantRepository.save(any())).thenReturn(tenantDoc);

            var request = buildRequest("gym_owner", "GymPower");
            request.setRazaoSocial("GymPower LTDA");
            request.setCnpj("12345678000195");
            request.setTelefone("11999998888");
            registrationService.register(request);

            var tenantCaptor = ArgumentCaptor.forClass(TenantDocument.class);
            verify(tenantRepository).save(tenantCaptor.capture());
            var savedTenant = tenantCaptor.getValue();

            assertThat(savedTenant.getType()).isEqualTo(TenantType.ACADEMIA);
            assertThat(savedTenant.getName()).isEqualTo("GymPower");
            assertThat(savedTenant.getRazaoSocial()).isEqualTo("GymPower LTDA");
            assertThat(savedTenant.getDocumentNumber()).isEqualTo("12345678000195");
            assertThat(savedTenant.getOwnerId()).isEqualTo("user-123");
            assertThat(savedTenant.getSettings().isAllowStaffSharing()).isTrue();
        }

        @Test
        @DisplayName("deve setar tenantIds no UserDocument")
        void deveSetarAcademiaIdsNoUser() {
            var tenantDoc = new TenantDocument();
            tenantDoc.setId("academia-xyz");
            when(tenantRepository.save(any())).thenReturn(tenantDoc);

            var request = buildRequest("gym_owner", "GymPower");
            registrationService.register(request);

            var userCaptor = ArgumentCaptor.forClass(UserDocument.class);
            verify(userRepository, times(2)).save(userCaptor.capture());

            var secondSave = userCaptor.getAllValues().get(1);
            assertThat(secondSave.getTenantIds()).contains("academia-xyz");
        }

        @Test
        @DisplayName("deve setar academiaRoles com role_admin")
        void deveSetarAcademiaRolesComAdmin() {
            var tenantDoc = new TenantDocument();
            tenantDoc.setId("academia-xyz");
            when(tenantRepository.save(any())).thenReturn(tenantDoc);

            var request = buildRequest("gym_owner", "GymPower");
            registrationService.register(request);

            var userCaptor = ArgumentCaptor.forClass(UserDocument.class);
            verify(userRepository, times(2)).save(userCaptor.capture());

            var secondSave = userCaptor.getAllValues().get(1);
            assertThat(secondSave.getAcademiaRoles()).containsKey("academia-xyz");
            assertThat(secondSave.getAcademiaRoles().get("academia-xyz"))
                    .contains(RoleInitializer.ROLE_ADMIN_ID);
        }

        @Test
        @DisplayName("academiaPermissoes na resposta deve conter o tenantId como key")
        void deveRetornarPermissoesComAcademiaId() {
            var tenantDoc = new TenantDocument();
            tenantDoc.setId("academia-xyz");
            when(tenantRepository.save(any())).thenReturn(tenantDoc);

            var request = buildRequest("gym_owner", "GymPower");
            var response = registrationService.register(request);

            assertThat(response.academiaPermissoes()).containsKey("academia-xyz");
            assertThat(response.academiaPermissoes().get("academia-xyz")).isNotEmpty();
        }
    }

    // ============================================================
    // FLOW 3: Invited User (convidado) — tested via UserService
    // ============================================================
    @Nested
    @DisplayName("Flow 3: Invited User (via UserService)")
    class InvitedUserFlow {

        @Test
        @DisplayName("UserService.register deve setar tenantIds no UserDocument")
        void deveSetarAcademiaIdsParaUserConvidado() {
            var academiaRoles = Map.of(
                "existing-academia-id", Set.of(RoleInitializer.ROLE_EMPLOYEE_ID)
            );

            var mockRoleRepo = mock(com.prosup.proinsight.infrastructure.persistence.repository.RoleRepository.class);
            var mockUserRepo = mock(com.prosup.proinsight.infrastructure.persistence.repository.UserRepository.class);
            var mockPasswordEncoder = mock(PasswordEncoder.class);

            when(mockRoleRepo.findAllById(any())).thenReturn(List.of(
                    new RoleDocument(RoleInitializer.ROLE_ADMIN_ID, "admin", null, Set.of()),
                    new RoleDocument(RoleInitializer.ROLE_EMPLOYEE_ID, "employee", null, Set.of())));
            when(mockPasswordEncoder.encode(any())).thenReturn("hashed-pw");

            when(mockUserRepo.save(any(UserDocument.class))).thenAnswer(inv -> {
                UserDocument arg = inv.getArgument(0);
                arg.setId("invited-user-456");
                return arg;
            });

            var userService = new com.prosup.proinsight.service.UserService(
                    mockUserRepo, mockRoleRepo, mockPasswordEncoder);

            userService.register(
                    "trainer_jane", "jane@gym.com", "password123",
                    academiaRoles, null, TestDocumentGenerator.nextValidCpf());

            var userCaptor = ArgumentCaptor.forClass(UserDocument.class);
            verify(mockUserRepo).save(userCaptor.capture());
            var savedDoc = userCaptor.getValue();

            assertThat(savedDoc.getTenantIds()).contains("existing-academia-id");
            assertThat(savedDoc.getAcademiaRoles()).containsKey("existing-academia-id");
        }

        @Test
        @DisplayName("UserService.register deve setar cref e cpf quando fornecidos")
        void deveSetarCrefECpfParaUserConvidado() {
            var academiaRoles = Map.of(
                "existing-academia-id", Set.of(RoleInitializer.ROLE_EMPLOYEE_ID)
            );

            var mockRoleRepo = mock(com.prosup.proinsight.infrastructure.persistence.repository.RoleRepository.class);
            var mockUserRepo = mock(com.prosup.proinsight.infrastructure.persistence.repository.UserRepository.class);
            var mockPasswordEncoder = mock(PasswordEncoder.class);

            when(mockRoleRepo.findAllById(any())).thenReturn(List.of(
                    new RoleDocument(RoleInitializer.ROLE_ADMIN_ID, "admin", null, Set.of()),
                    new RoleDocument(RoleInitializer.ROLE_EMPLOYEE_ID, "employee", null, Set.of())));
            when(mockPasswordEncoder.encode(any())).thenReturn("hashed-pw");

            when(mockUserRepo.save(any(UserDocument.class))).thenAnswer(inv -> {
                UserDocument arg = inv.getArgument(0);
                arg.setId("invited-user-456");
                return arg;
            });

            var userService = new com.prosup.proinsight.service.UserService(
                    mockUserRepo, mockRoleRepo, mockPasswordEncoder);

            userService.register(
                    "trainer_jane", "jane@gym.com", "password123",
                    academiaRoles, "CREF-999", "529.982.247-25");

            var userCaptor = ArgumentCaptor.forClass(UserDocument.class);
            verify(mockUserRepo).save(userCaptor.capture());
            var savedDoc = userCaptor.getValue();

            assertThat(savedDoc.getCref()).isEqualTo("CREF-999");
            assertThat(savedDoc.getCpf()).isEqualTo("52998224725");
        }

        @Test
        @DisplayName("UserService.register deve setar tenantIds para múltiplas academias")
        void deveSetarAcademiaIdsMultiplasAcademias() {
            var academiaRoles = Map.of(
                "academia-a", Set.of(RoleInitializer.ROLE_ADMIN_ID),
                "academia-b", Set.of(RoleInitializer.ROLE_EMPLOYEE_ID)
            );

            var mockRoleRepo = mock(com.prosup.proinsight.infrastructure.persistence.repository.RoleRepository.class);
            var mockUserRepo = mock(com.prosup.proinsight.infrastructure.persistence.repository.UserRepository.class);
            var mockPasswordEncoder = mock(PasswordEncoder.class);

            when(mockRoleRepo.findAllById(any())).thenReturn(List.of(
                    new RoleDocument(RoleInitializer.ROLE_ADMIN_ID, "admin", null, Set.of()),
                    new RoleDocument(RoleInitializer.ROLE_EMPLOYEE_ID, "employee", null, Set.of())));
            when(mockPasswordEncoder.encode(any())).thenReturn("hashed-pw");

            when(mockUserRepo.save(any(UserDocument.class))).thenAnswer(inv -> {
                UserDocument arg = inv.getArgument(0);
                arg.setId("multi-acad-user");
                return arg;
            });

            var userService = new com.prosup.proinsight.service.UserService(
                    mockUserRepo, mockRoleRepo, mockPasswordEncoder);

            userService.register(
                    "multi_user", "multi@test.com", "password123",
                    academiaRoles, null, TestDocumentGenerator.nextValidCpf());

            var userCaptor = ArgumentCaptor.forClass(UserDocument.class);
            verify(mockUserRepo).save(userCaptor.capture());
            var savedDoc = userCaptor.getValue();

            assertThat(savedDoc.getTenantIds()).containsExactlyInAnyOrder("academia-a", "academia-b");
            assertThat(savedDoc.getAcademiaRoles()).containsKey("academia-a");
            assertThat(savedDoc.getAcademiaRoles()).containsKey("academia-b");
        }

        @Test
        @DisplayName("UserService.register deve rejeitar role inexistente")
        void deveRejeitarRoleInexistente() {
            var academiaRoles = Map.of(
                "existing-academia-id", Set.of("role_inexistente")
            );

            var mockRoleRepo = mock(com.prosup.proinsight.infrastructure.persistence.repository.RoleRepository.class);
            var mockUserRepo = mock(com.prosup.proinsight.infrastructure.persistence.repository.UserRepository.class);
            var mockPasswordEncoder = mock(PasswordEncoder.class);

            when(mockRoleRepo.findAllById(Set.of("role_inexistente"))).thenReturn(List.of());

            var userService = new com.prosup.proinsight.service.UserService(
                    mockUserRepo, mockRoleRepo, mockPasswordEncoder);

            var ex = org.junit.jupiter.api.Assertions.assertThrows(
                    IllegalArgumentException.class,
                    () -> userService.register(
                            "bad_user", "bad@test.com", "password123",
                            academiaRoles, null, TestDocumentGenerator.nextValidCpf()));

            assertThat(ex.getMessage()).contains("Role id not found: role_inexistente");
        }
    }
}
