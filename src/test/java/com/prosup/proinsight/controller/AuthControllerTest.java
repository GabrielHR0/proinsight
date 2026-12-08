package com.prosup.proinsight.controller;

import com.prosup.proinsight.api.controller.api.v1.AuthController;
import com.prosup.proinsight.api.dto.response.LoginResponse;
import com.prosup.proinsight.api.dto.response.TenantResponse;
import com.prosup.proinsight.api.handler.GlobalExceptionHandler;
import com.prosup.proinsight.config.JwtTokenProvider;
import com.prosup.proinsight.config.TenantContext;
import com.prosup.proinsight.domain.enums.Permissao;
import com.prosup.proinsight.domain.model.CustomUserDetails;
import com.prosup.proinsight.domain.model.User;
import com.prosup.proinsight.infrastructure.persistence.document.TenantSettings;
import com.prosup.proinsight.infrastructure.persistence.document.TenantType;
import com.prosup.proinsight.infrastructure.persistence.document.UserDocument;
import com.prosup.proinsight.infrastructure.persistence.repository.UserRepository;
import com.prosup.proinsight.service.AcademiaService;
import com.prosup.proinsight.service.AuthTokenService;
import com.prosup.proinsight.service.CaptchaService;
import com.prosup.proinsight.service.CustomUserDetailsService;
import com.prosup.proinsight.service.LoginLockoutService;
import com.prosup.proinsight.service.PasswordChangeService;
import com.prosup.proinsight.service.PasswordResetNotifier;
import com.prosup.proinsight.service.PasswordResetService;
import com.prosup.proinsight.service.RateLimitService;
import com.prosup.proinsight.service.RefreshTokenService;
import com.prosup.proinsight.service.RegistrationService;
import com.prosup.proinsight.service.TenantService;
import com.prosup.proinsight.service.TokenBlacklistService;
import com.prosup.proinsight.service.UserPermissionService;
import com.prosup.proinsight.testutil.TestDocumentGenerator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class AuthControllerTest {

    @Mock private AuthenticationManager authenticationManager;
    @Mock private JwtTokenProvider tokenProvider;
    @Mock private RefreshTokenService refreshTokenService;
    @Mock private CustomUserDetailsService userDetailsService;
    @Mock private UserRepository userRepository;
    @Mock private RegistrationService registrationService;
    @Mock private LoginLockoutService loginLockoutService;
    @Mock private AcademiaService academiaService;
    @Mock private TokenBlacklistService tokenBlacklistService;
    @Mock private RateLimitService rateLimitService;
    @Mock private PasswordResetService passwordResetService;
    @Mock private PasswordResetNotifier passwordResetNotifier;
    @Mock private PasswordChangeService passwordChangeService;
    @Mock private UserPermissionService userPermissionService;
    @Mock private AuthTokenService authTokenService;
    @Mock private TenantService tenantService;
    @Mock private CaptchaService captchaService;

    private AuthController controller;
    private MockMvc mockMvc;
    private String initialCpf;

    @BeforeEach
    void setUp() {
        controller = new AuthController(
                authenticationManager, tokenProvider, refreshTokenService, userDetailsService,
                userRepository, registrationService, loginLockoutService, academiaService,
                tokenBlacklistService, rateLimitService, passwordResetService, passwordResetNotifier,
                passwordChangeService, userPermissionService, authTokenService);
        controller.setTenantService(tenantService);

        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        initialCpf = TestDocumentGenerator.nextValidCpf();
        User user = new User();
        user.setId("user-1");
        user.setUserName("user1");
        user.setEmail("user1@test.com");
        user.setCpf(initialCpf);
        CustomUserDetails principal = new CustomUserDetails(user, List.of(), Map.of());
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, "", List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        TenantContext.clear();
    }

    @Test
    @DisplayName("PATCH /auth/me com cpf omitido preserva CPF existente e permite limpar CREF")
    void updateProfile_nullCpfPreservesExistingCpf() throws Exception {
        UserDocument doc = new UserDocument("user-1", "user1", "user1@test.com", "pw", Map.of(), true);
        doc.setCpf(initialCpf);
        doc.setCref("CREF-1");

        when(userRepository.findById("user-1")).thenReturn(Optional.of(doc));
        when(userRepository.findByUserName("user1_renamed")).thenReturn(Optional.empty());
        when(userRepository.save(any(UserDocument.class))).thenAnswer(inv -> inv.getArgument(0));

        mockMvc.perform(patch("/auth/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userName\":\"user1_renamed\",\"cref\":\"\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userName").value("user1_renamed"))
                .andExpect(jsonPath("$.cref").doesNotExist())
                .andExpect(jsonPath("$.cpf").value(initialCpf));

        assertThat(doc.getCpf()).isEqualTo(initialCpf);
        assertThat(doc.getCref()).isNull();
    }

    @Test
    @DisplayName("PATCH /auth/me com CPF formatado normaliza para 11 dígitos")
    void updateProfile_formattedCpfNormalizesTo11Digits() throws Exception {
        UserDocument doc = new UserDocument("user-1", "user1", "user1@test.com", "pw", Map.of(), true);
        doc.setCpf(initialCpf);
        String newCpf = TestDocumentGenerator.nextValidCpf();

        when(userRepository.findById("user-1")).thenReturn(Optional.of(doc));
        when(userRepository.findByCpf(newCpf)).thenReturn(Optional.empty());
        when(userRepository.save(any(UserDocument.class))).thenAnswer(inv -> inv.getArgument(0));

        mockMvc.perform(patch("/auth/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cpf\":\" " + TestDocumentGenerator.formatCpf(newCpf) + " \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cpf").value(newCpf));

        assertThat(doc.getCpf()).isEqualTo(newCpf);
    }

    @Test
    @DisplayName("PATCH /auth/me com CPF pertencente a outro usuário retorna 409 problem+json")
    void updateProfile_duplicateCpfReturns409() throws Exception {
        UserDocument doc = new UserDocument("user-1", "user1", "user1@test.com", "pw", Map.of(), true);
        doc.setCpf(initialCpf);
        String otherCpf = TestDocumentGenerator.nextValidCpf();
        UserDocument otherDoc = new UserDocument("user-2", "user2", "user2@test.com", "pw", Map.of(), true);
        otherDoc.setCpf(otherCpf);

        when(userRepository.findById("user-1")).thenReturn(Optional.of(doc));
        when(userRepository.findByCpf(otherCpf)).thenReturn(Optional.of(otherDoc));

        mockMvc.perform(patch("/auth/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cpf\":\"" + TestDocumentGenerator.formatCpf(otherCpf) + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));

        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("PATCH /auth/me com CPF vazio, espaços ou inválido retorna 400 problem+json")
    void updateProfile_blankOrInvalidCpfReturns400() throws Exception {
        for (String payload : List.of("{\"cpf\":\"\"}", "{\"cpf\":\"   \"}", "{\"cpf\":\"11111111111\"}")) {
            mockMvc.perform(patch("/auth/me")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(payload))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
        }

        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("GET /auth/me/tenant com API key retorna 401 (requireUserDetails antes de permissão)")
    void meuTenant_withApiKeyReturns401() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("api-key:test", null,
                        List.of(new SimpleGrantedAuthority("ACADEMIAS_ATUALIZAR"))));

        mockMvc.perform(get("/auth/me/tenant"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
    }

    @Test
    @DisplayName("PUT /auth/me/tenant exige ACADEMIAS_ATUALIZAR e X-Academia-Id ativo")
    void atualizarMeuTenant_enforcesAuthorityAndActiveTenant() throws Exception {
        User user = new User();
        user.setId("user-1");
        CustomUserDetails evalDetails = new CustomUserDetails(
                user,
                List.of(new SimpleGrantedAuthority("CLIENTES_LER")),
                Map.of("t-a", Set.of(Permissao.CLIENTES_LER)));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(evalDetails, "", evalDetails.getAuthorities()));
        TenantContext.setAcademiaId("t-a");

        mockMvc.perform(put("/auth/me/tenant")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Renamed\"}"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));

        CustomUserDetails adminDetails = new CustomUserDetails(
                user,
                List.of(new SimpleGrantedAuthority("ACADEMIAS_ATUALIZAR"), new SimpleGrantedAuthority("ACADEMIAS_LER")),
                Map.of("t-b", Set.of(Permissao.ACADEMIAS_LER, Permissao.ACADEMIAS_ATUALIZAR)));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(adminDetails, "", adminDetails.getAuthorities()));
        TenantContext.setAcademiaId("t-b");

        TenantResponse expected = new TenantResponse(
                "t-b", TenantType.ACADEMIA, "Gym B", "gym-b", null, null, "user-1",
                true, "beta", null, null, new TenantSettings(true, false),
                Set.of("user-1"), Set.of(), null, null, null, null);
        when(tenantService.findById("t-b")).thenReturn(expected);

        mockMvc.perform(get("/auth/me/tenant"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("t-b"));
    }

    @Test
    @DisplayName("POST /auth/register exige captcha quando habilitado")
    void register_withoutCaptchaReturns428() throws Exception {
        when(captchaService.isRegisterRequired()).thenReturn(true);
        ReflectionTestUtils.setField(controller, "captchaService", captchaService);

        String body = """
                {"userName":"newuser","email":"new@test.com","password":"Senha@123","cpf":"%s"}
                """.formatted(TestDocumentGenerator.nextValidCpf());

        mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isPreconditionRequired())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.captchaRequired").value(true));

        verify(registrationService, never()).register(any());
    }

    @Test
    @DisplayName("POST /auth/register prossegue com captcha verificado")
    void register_withVerifiedCaptchaCreatesAccount() throws Exception {
        when(captchaService.isRegisterRequired()).thenReturn(true);
        ReflectionTestUtils.setField(controller, "captchaService", captchaService);
        when(registrationService.register(any())).thenReturn(
                new LoginResponse("token", "refresh", "Bearer", 3600,
                        "user-2", "newuser", "new@test.com", Map.of()));

        String body = """
                {"userName":"newuser","email":"new@test.com","password":"Senha@123","cpf":"%s"}
                """.formatted(TestDocumentGenerator.nextValidCpf());

        mockMvc.perform(post("/auth/register")
                        .requestAttr(CaptchaService.VERIFIED_ATTRIBUTE, true)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value("user-2"));

        verify(registrationService).register(any());
    }
}
