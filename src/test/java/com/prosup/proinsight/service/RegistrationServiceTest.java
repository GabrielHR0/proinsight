package com.prosup.proinsight.service;

import com.prosup.proinsight.api.dto.request.RegisterRequest;
import com.prosup.proinsight.bootstrap.PlanInitializer;
import com.prosup.proinsight.bootstrap.RoleInitializer;
import com.prosup.proinsight.config.JwtTokenProvider;
import com.prosup.proinsight.domain.enums.FeatureKey;
import com.prosup.proinsight.domain.enums.Permissao;
import com.prosup.proinsight.domain.model.CustomUserDetails;
import com.prosup.proinsight.domain.model.User;
import com.prosup.proinsight.infrastructure.persistence.document.TenantDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantType;
import com.prosup.proinsight.infrastructure.persistence.document.UserDocument;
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
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RegistrationServiceTest {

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
        savedUser.setId("user-abc-123");
        savedUser.setUserName("personaluser");
        savedUser.setEmail("personal@test.com");
        savedUser.setPassword("hashed-pw");
        savedUser.setTenantIds(new HashSet<>());
        savedUser.setAcademiaRoles(new HashMap<>());

        when(transactionExecutor.execute(any(Supplier.class)))
                .thenAnswer(invocation -> ((Supplier<?>) invocation.getArgument(0)).get());
        when(passwordEncoder.encode(any())).thenReturn("hashed-pw");
        when(userRepository.findByEmail(any())).thenReturn(Optional.empty());
        when(userRepository.findByUserName(any())).thenReturn(Optional.empty());
        when(userRepository.findByCpf(any())).thenReturn(Optional.empty());
        when(userRepository.save(any(UserDocument.class))).thenAnswer(inv -> {
            UserDocument doc = inv.getArgument(0);
            if (doc.getId() == null) {
                doc.setId("user-abc-123");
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

    @Test
    @DisplayName("registro simplificado sem tenant: não deve criar TenantDocument nem salvar User duas vezes")
    void registroSemTenant_naoCriaTenant() {
        var request = new RegisterRequest();
        request.setUserName("simpleuser");
        request.setEmail("simple@test.com");
        request.setPassword("senha12345");
        request.setCref("   ");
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

    @Test
    @DisplayName("registro com PERSONAL_AUTONOMO e tenantName customizado deve respeitar PERSONAL_AUTONOMO")
    void registroPersonalComNomeCustomizado_respeitaPersonalAutonomo() {
        var tenantDoc = new TenantDocument();
        tenantDoc.setId("personal-custom-xyz");
        when(tenantRepository.save(any())).thenReturn(tenantDoc);

        var request = new RegisterRequest();
        request.setUserName("personaluser");
        request.setEmail("personal@test.com");
        request.setPassword("senha12345");
        request.setCpf(TestDocumentGenerator.nextValidCpf());
        request.setTenantType(TenantType.PERSONAL_AUTONOMO);
        request.setTenantName("Consultoria Gabriel");

        registrationService.register(request);

        var captor = ArgumentCaptor.forClass(TenantDocument.class);
        verify(tenantRepository).save(captor.capture());
        assertThat(captor.getValue().getType()).isEqualTo(TenantType.PERSONAL_AUTONOMO);
        assertThat(captor.getValue().getName()).isEqualTo("Consultoria Gabriel");
        assertThat(captor.getValue().getSettings().isAllowStaffSharing()).isFalse();
        assertThat(captor.getValue().getActivePlanKey()).isEqualTo(PlanInitializer.PLAN_BETA);
    }

    @Test
    @DisplayName("registro PERSONAL_AUTONOMO explícito: deve criar TenantDocument pessoal")
    void registroSemAcademia_criaAcademiaPessoal() {
        var tenantDoc = new TenantDocument();
        tenantDoc.setId("personal-academia-xyz");
        when(tenantRepository.save(any())).thenReturn(tenantDoc);

        var request = new RegisterRequest();
        request.setUserName("personaluser");
        request.setEmail("personal@test.com");
        request.setPassword("senha12345");
        request.setCref("CREF-001");
        request.setCpf(TestDocumentGenerator.nextValidCpf());
        request.setTenantType(TenantType.PERSONAL_AUTONOMO);

        registrationService.register(request);

        var captor = ArgumentCaptor.forClass(TenantDocument.class);
        verify(tenantRepository).save(captor.capture());
        assertThat(captor.getValue().getType()).isEqualTo(TenantType.PERSONAL_AUTONOMO);
        assertThat(captor.getValue().getName()).isEqualTo("Personal - personaluser");
        assertThat(captor.getValue().getSlug()).startsWith("personal-personaluser-");
        assertThat(captor.getValue().getSettings().isAllowStaffSharing()).isFalse();
        assertThat(captor.getValue().getTenantEntitlements())
                .anyMatch(e -> FeatureKey.CLIENTES.getKey().equals(e.getFeatureKey()));
    }

    @Test
    @DisplayName("registro PERSONAL_AUTONOMO: deve usar tenantId como chave em academiaRoles")
    void registroSemAcademia_usaAcademiaIdComoChave() {
        var tenantDoc = new TenantDocument();
        tenantDoc.setId("personal-academia-xyz");
        when(tenantRepository.save(any())).thenReturn(tenantDoc);

        var request = new RegisterRequest();
        request.setUserName("personaluser");
        request.setEmail("personal@test.com");
        request.setPassword("senha12345");
        request.setCref("CREF-001");
        request.setCpf(TestDocumentGenerator.nextValidCpf());
        request.setTenantType(TenantType.PERSONAL_AUTONOMO);

        registrationService.register(request);

        var userCaptor = ArgumentCaptor.forClass(UserDocument.class);
        verify(userRepository, times(2)).save(userCaptor.capture());

        var secondSave = userCaptor.getAllValues().get(1);
        assertThat(secondSave.getAcademiaRoles()).containsKey("personal-academia-xyz");
        assertThat(secondSave.getAcademiaRoles().get("personal-academia-xyz"))
                .contains(RoleInitializer.ROLE_ADMIN_ID);
        assertThat(secondSave.getTenantIds()).contains("personal-academia-xyz");
    }

    @Test
    @DisplayName("registro PERSONAL_AUTONOMO: academiaPermissoes deve ter tenantId como chave")
    void registroSemAcademia_permissoesComAcademiaId() {
        var tenantDoc = new TenantDocument();
        tenantDoc.setId("personal-academia-xyz");
        when(tenantRepository.save(any())).thenReturn(tenantDoc);

        var request = new RegisterRequest();
        request.setUserName("personaluser");
        request.setEmail("personal@test.com");
        request.setPassword("senha12345");
        request.setCref("CREF-001");
        request.setCpf(TestDocumentGenerator.nextValidCpf());
        request.setTenantType(TenantType.PERSONAL_AUTONOMO);

        var response = registrationService.register(request);

        assertThat(response.academiaPermissoes()).containsKey("personal-academia-xyz");
        assertThat(response.academiaPermissoes().get("personal-academia-xyz")).isNotEmpty();
    }

    @Test
    @DisplayName("registro COM academia: deve criar TenantDocument do tipo ACADEMIA")
    void registroComAcademia_criaAcademia() {
        var tenantDoc = new TenantDocument();
        tenantDoc.setId("academia-xyz");
        when(tenantRepository.save(any())).thenReturn(tenantDoc);

        var request = new RegisterRequest();
        request.setUserName("owneruser");
        request.setEmail("owner@test.com");
        request.setPassword("senha12345");
        request.setCref("CREF-002");
        request.setCpf(TestDocumentGenerator.nextValidCpf());
        request.setAcademiaNome("Academia Teste");
        request.setCnpj(TestDocumentGenerator.nextValidCnpj());

        registrationService.register(request);

        var captor = ArgumentCaptor.forClass(TenantDocument.class);
        verify(tenantRepository).save(captor.capture());
        assertThat(captor.getValue().getType()).isEqualTo(TenantType.ACADEMIA);
        assertThat(captor.getValue().getName()).isEqualTo("Academia Teste");
        assertThat(captor.getValue().getSlug()).startsWith("academia-teste-");
        assertThat(captor.getValue().getSettings().isAllowStaffSharing()).isTrue();
    }

    @Test
    @DisplayName("registro COM academia: academiaPermissoes deve ter tenantId como chave")
    void registroComAcademia_permissoesComAcademiaId() {
        var tenantDoc = new TenantDocument();
        tenantDoc.setId("academia-xyz");
        when(tenantRepository.save(any())).thenReturn(tenantDoc);

        var request = new RegisterRequest();
        request.setUserName("owneruser");
        request.setEmail("owner@test.com");
        request.setPassword("senha12345");
        request.setCref("CREF-002");
        request.setCpf(TestDocumentGenerator.nextValidCpf());
        request.setAcademiaNome("Academia Teste");
        request.setCnpj(TestDocumentGenerator.nextValidCnpj());

        var response = registrationService.register(request);

        assertThat(response.academiaPermissoes()).containsKey("academia-xyz");
    }

    @Test
    @DisplayName("registro: cref e cpf devem ser persistidos no UserDocument com CPF normalizado")
    void registro_persisteCrefECpf() {
        var request = new RegisterRequest();
        request.setUserName("avaliadoruser");
        request.setEmail("avaliador@test.com");
        request.setPassword("senha12345");
        request.setCref("  CREF-123  ");
        request.setCpf(" 529.982.247-25 ");

        registrationService.register(request);

        var userCaptor = ArgumentCaptor.forClass(UserDocument.class);
        verify(userRepository, times(1)).save(userCaptor.capture());

        var primeiroSave = userCaptor.getValue();
        assertThat(primeiroSave.getCref()).isEqualTo("CREF-123");
        assertThat(primeiroSave.getCpf()).isEqualTo("52998224725");
    }

    @Test
    @DisplayName("A1 anti-enumeração: colisão de email, userName, CPF, CNPJ ou ambos lança DuplicateKeyException com mensagem idêntica")
    void register_antiEnumeration_uniformConflictAcrossAllFields() {
        String cpf = TestDocumentGenerator.nextValidCpf();
        String cnpj = TestDocumentGenerator.nextValidCnpj();

        RegisterRequest baseReq = new RegisterRequest();
        baseReq.setUserName("dupuser");
        baseReq.setEmail("dup@test.com");
        baseReq.setPassword("senha12345");
        baseReq.setCpf(TestDocumentGenerator.formatCpf(cpf));
        baseReq.setAcademiaNome("Dup Gym");
        baseReq.setCnpj(TestDocumentGenerator.formatCnpj(cnpj));

        when(userRepository.findByEmail("dup@test.com")).thenReturn(Optional.of(savedUser));
        Throwable emailEx = captureConflict(baseReq);

        when(userRepository.findByEmail("dup@test.com")).thenReturn(Optional.empty());
        when(userRepository.findByUserName("dupuser")).thenReturn(Optional.of(savedUser));
        Throwable userNameEx = captureConflict(baseReq);

        when(userRepository.findByEmail("dup@test.com")).thenReturn(Optional.of(savedUser));
        Throwable bothEx = captureConflict(baseReq);

        when(userRepository.findByEmail("dup@test.com")).thenReturn(Optional.empty());
        when(userRepository.findByUserName("dupuser")).thenReturn(Optional.empty());
        when(userRepository.findByCpf(cpf)).thenReturn(Optional.of(savedUser));
        Throwable cpfEx = captureConflict(baseReq);

        when(userRepository.findByCpf(cpf)).thenReturn(Optional.empty());
        when(tenantRepository.existsByDocumentNumber(cnpj)).thenReturn(true);
        Throwable cnpjEx = captureConflict(baseReq);

        assertThat(emailEx).isInstanceOf(DuplicateKeyException.class);
        assertThat(userNameEx).isInstanceOf(DuplicateKeyException.class);
        assertThat(bothEx).isInstanceOf(DuplicateKeyException.class);
        assertThat(cpfEx).isInstanceOf(DuplicateKeyException.class);
        assertThat(cnpjEx).isInstanceOf(DuplicateKeyException.class);

        String expectedMsg = emailEx.getMessage();
        assertThat(userNameEx.getMessage()).isEqualTo(expectedMsg);
        assertThat(bothEx.getMessage()).isEqualTo(expectedMsg);
        assertThat(cpfEx.getMessage()).isEqualTo(expectedMsg);
        assertThat(cnpjEx.getMessage()).isEqualTo(expectedMsg);
        assertThat(expectedMsg.toLowerCase(Locale.ROOT))
                .doesNotContain("email", "e-mail", "usuário", "username", "cpf", "cnpj");
        verify(userRepository, never()).save(any());
    }

    private Throwable captureConflict(RegisterRequest req) {
        try {
            registrationService.register(req);
            throw new AssertionError("Expected DuplicateKeyException");
        } catch (Throwable t) {
            return t;
        }
    }
}
