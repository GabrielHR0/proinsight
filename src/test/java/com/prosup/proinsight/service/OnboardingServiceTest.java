package com.prosup.proinsight.service;

import com.prosup.proinsight.api.dto.request.OnboardingAcademiaRequest;
import com.prosup.proinsight.api.dto.request.OnboardingPersonalRequest;
import com.prosup.proinsight.api.dto.request.TenantRequest;
import com.prosup.proinsight.api.dto.response.LoginResponse;
import com.prosup.proinsight.api.dto.response.OnboardingResponse;
import com.prosup.proinsight.api.dto.response.TenantResponse;
import com.prosup.proinsight.domain.model.Endereco;
import com.prosup.proinsight.infrastructure.persistence.document.TenantSettings;
import com.prosup.proinsight.infrastructure.persistence.document.TenantType;
import com.prosup.proinsight.infrastructure.persistence.document.UserDocument;
import com.prosup.proinsight.infrastructure.persistence.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OnboardingServiceTest {

    @Mock private TenantService tenantService;
    @Mock private TenantInviteService tenantInviteService;
    @Mock private UserRepository userRepository;
    @Mock private AuthTokenService authTokenService;

    private OnboardingService onboardingService;

    @BeforeEach
    void setUp() {
        onboardingService = new OnboardingService(
                tenantService, tenantInviteService, userRepository, authTokenService);
    }

    @Test
    @DisplayName("createAcademia delega criação ACADEMIA ao TenantService e emite tokens atualizados")
    void createAcademia_sucesso() {
        UserDocument user = new UserDocument("u-1", "Carlos", "carlos@test.com", "pw", Map.of(), true);
        TenantResponse tenantResp = new TenantResponse(
                "t-acad", TenantType.ACADEMIA, "Academia Forte", "academia-forte",
                null, null, "u-1", true, "beta", null, null,
                new TenantSettings(true, false), Set.of(), Set.of(), Map.of(), null,
                Instant.now(), Instant.now());
        LoginResponse loginResp = new LoginResponse(
                "jwt-new", "ref-new", "Bearer", 3600L,
                "u-1", "Carlos", "carlos@test.com", Map.of("t-acad", List.of("CLIENTES_LER")));

        when(tenantService.create(eq("u-1"), any(TenantRequest.class))).thenReturn(tenantResp);
        when(userRepository.findById("u-1")).thenReturn(Optional.of(user));
        when(authTokenService.issueTokens(user)).thenReturn(loginResp);

        OnboardingAcademiaRequest req = new OnboardingAcademiaRequest();
        req.setName("  Academia Forte  ");
        req.setTelefone("11999998888");
        req.setEndereco(new Endereco("Rua A, 100", null, null, null, null));

        OnboardingResponse result = onboardingService.createAcademia("u-1", req);

        ArgumentCaptor<TenantRequest> captor = ArgumentCaptor.forClass(TenantRequest.class);
        verify(tenantService).create(eq("u-1"), captor.capture());
        assertThat(captor.getValue().type()).isEqualTo(TenantType.ACADEMIA);
        assertThat(captor.getValue().name()).isEqualTo("Academia Forte");
        assertThat(captor.getValue().address().getRua()).isEqualTo("Rua A, 100");
        assertThat(result.tenant().id()).isEqualTo("t-acad");
        assertThat(result.auth().token()).isEqualTo("jwt-new");
    }

    @Test
    @DisplayName("createPersonal sem nome usa padrão 'Personal - {userName}'")
    void createPersonal_semNomeUsaPadrao() {
        UserDocument user = new UserDocument("u-2", "Marina", "marina@test.com", "pw", Map.of(), true);
        TenantResponse tenantResp = new TenantResponse(
                "t-pers", TenantType.PERSONAL_AUTONOMO, "Personal - Marina", "personal-marina",
                null, null, "u-2", true, "beta", null, null,
                new TenantSettings(false, false), Set.of(), Set.of(), Map.of(), null,
                Instant.now(), Instant.now());
        LoginResponse loginResp = new LoginResponse(
                "jwt-p", "ref-p", "Bearer", 3600L,
                "u-2", "Marina", "marina@test.com", Map.of("t-pers", List.of("CLIENTES_LER")));

        when(userRepository.findById("u-2")).thenReturn(Optional.of(user));
        when(tenantService.create(eq("u-2"), any(TenantRequest.class))).thenReturn(tenantResp);
        when(authTokenService.issueTokens(user)).thenReturn(loginResp);

        OnboardingResponse result = onboardingService.createPersonal("u-2", null);

        ArgumentCaptor<TenantRequest> captor = ArgumentCaptor.forClass(TenantRequest.class);
        verify(tenantService).create(eq("u-2"), captor.capture());
        assertThat(captor.getValue().type()).isEqualTo(TenantType.PERSONAL_AUTONOMO);
        assertThat(captor.getValue().name()).isEqualTo("Personal - Marina");
        assertThat(result.tenant().name()).isEqualTo("Personal - Marina");
        assertThat(result.auth().academiaPermissoes()).containsKey("t-pers");
    }

    @Test
    @DisplayName("createPersonal com nome customizado preserva nome informado")
    void createPersonal_comNomeCustomizado() {
        UserDocument user = new UserDocument("u-2", "Marina", "marina@test.com", "pw", Map.of(), true);
        TenantResponse tenantResp = new TenantResponse(
                "t-pers", TenantType.PERSONAL_AUTONOMO, "Marina Studio", "marina-studio",
                null, null, "u-2", true, "beta", null, null,
                new TenantSettings(false, false), Set.of(), Set.of(), Map.of(), null,
                Instant.now(), Instant.now());
        LoginResponse loginResp = new LoginResponse(
                "jwt-p", "ref-p", "Bearer", 3600L,
                "u-2", "Marina", "marina@test.com", Map.of("t-pers", List.of("CLIENTES_LER")));

        when(userRepository.findById("u-2")).thenReturn(Optional.of(user));
        when(tenantService.create(eq("u-2"), any(TenantRequest.class))).thenReturn(tenantResp);
        when(authTokenService.issueTokens(user)).thenReturn(loginResp);

        OnboardingResponse result = onboardingService.createPersonal("u-2", new OnboardingPersonalRequest("  Marina Studio  "));

        ArgumentCaptor<TenantRequest> captor = ArgumentCaptor.forClass(TenantRequest.class);
        verify(tenantService).create(eq("u-2"), captor.capture());
        assertThat(captor.getValue().name()).isEqualTo("Marina Studio");
        assertThat(result.tenant().name()).isEqualTo("Marina Studio");
    }

    @Test
    @DisplayName("joinByInvite delega para TenantInviteService e emite tokens atualizados")
    void joinByInvite_sucesso() {
        UserDocument user = new UserDocument("u-3", "Lucas", "lucas@test.com", "pw", Map.of(), true);
        TenantResponse tenantResp = new TenantResponse(
                "t-acad", TenantType.ACADEMIA, "Academia Forte", "academia-forte",
                null, null, "owner-1", true, "beta", null, null,
                new TenantSettings(true, false), Set.of("u-3"), Set.of(), Map.of(), null,
                Instant.now(), Instant.now());
        LoginResponse loginResp = new LoginResponse(
                "jwt-j", "ref-j", "Bearer", 3600L,
                "u-3", "Lucas", "lucas@test.com", Map.of("t-acad", List.of("AVALIACOES_CRIAR")));

        when(tenantInviteService.acceptInvite("u-3", "ABCD1234")).thenReturn(tenantResp);
        when(userRepository.findById("u-3")).thenReturn(Optional.of(user));
        when(authTokenService.issueTokens(user)).thenReturn(loginResp);

        OnboardingResponse result = onboardingService.joinByInvite("u-3", "ABCD1234");

        verify(tenantInviteService).acceptInvite("u-3", "ABCD1234");
        assertThat(result.tenant().id()).isEqualTo("t-acad");
        assertThat(result.auth().token()).isEqualTo("jwt-j");
    }
}
