package com.prosup.proinsight.api.controller.api.v1;

import com.prosup.proinsight.api.annotation.Audited;
import com.prosup.proinsight.api.dto.request.ChangePasswordRequest;
import com.prosup.proinsight.api.dto.request.ForgotPasswordRequest;
import com.prosup.proinsight.api.dto.request.LoginRequest;
import com.prosup.proinsight.api.dto.request.MinhaAcademiaRequest;
import com.prosup.proinsight.api.dto.request.RefreshTokenRequest;
import com.prosup.proinsight.api.dto.request.RegisterRequest;
import com.prosup.proinsight.api.dto.request.ResetPasswordRequest;
import com.prosup.proinsight.api.dto.request.UpdateProfileRequest;
import com.prosup.proinsight.api.dto.response.LoginResponse;
import com.prosup.proinsight.api.dto.response.MeResponse;
import com.prosup.proinsight.api.handler.CaptchaRequiredException;
import com.prosup.proinsight.api.handler.InvalidRefreshTokenException;
import com.prosup.proinsight.api.handler.RateLimitExceededException;
import com.prosup.proinsight.config.JwtTokenProvider;
import com.prosup.proinsight.config.TenantContext;
import com.prosup.proinsight.domain.model.CustomUserDetails;
import com.prosup.proinsight.domain.util.DocumentNumberUtils;
import com.prosup.proinsight.infrastructure.persistence.document.UserDocument;
import com.prosup.proinsight.infrastructure.persistence.mapper.UserMapper;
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
import com.prosup.proinsight.service.TokenBlacklistService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;

@RestController
@RequestMapping("/auth")
public class AuthController {

    private final AuthenticationManager authenticationManager;
    private final JwtTokenProvider tokenProvider;
    private static final Logger log = LoggerFactory.getLogger(AuthController.class);

    private final RefreshTokenService refreshTokenService;
    private final CustomUserDetailsService userDetailsService;
    private final UserRepository userRepository;
    private final RegistrationService registrationService;
    private final LoginLockoutService loginLockoutService;
    private final AcademiaService academiaService;
    private final TokenBlacklistService tokenBlacklistService;
    private final RateLimitService rateLimitService;
    private final PasswordResetService passwordResetService;
    private final PasswordResetNotifier passwordResetNotifier;
    private final PasswordChangeService passwordChangeService;
    private final com.prosup.proinsight.service.UserPermissionService userPermissionService;
    private final AuthTokenService authTokenService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.prosup.proinsight.service.TenantService tenantService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private CaptchaService captchaService;

    public void setTenantService(com.prosup.proinsight.service.TenantService tenantService) {
        this.tenantService = tenantService;
    }

    public AuthController(AuthenticationManager authenticationManager,
                          JwtTokenProvider tokenProvider,
                          RefreshTokenService refreshTokenService,
                          CustomUserDetailsService userDetailsService,
                          UserRepository userRepository,
                          RegistrationService registrationService,
                          LoginLockoutService loginLockoutService,
                          AcademiaService academiaService,
                          TokenBlacklistService tokenBlacklistService,
                          RateLimitService rateLimitService,
                          PasswordResetService passwordResetService,
                          PasswordResetNotifier passwordResetNotifier,
                          PasswordChangeService passwordChangeService,
                          com.prosup.proinsight.service.UserPermissionService userPermissionService,
                          AuthTokenService authTokenService) {
        this.authenticationManager = authenticationManager;
        this.tokenProvider = tokenProvider;
        this.refreshTokenService = refreshTokenService;
        this.userDetailsService = userDetailsService;
        this.userRepository = userRepository;
        this.registrationService = registrationService;
        this.loginLockoutService = loginLockoutService;
        this.academiaService = academiaService;
        this.tokenBlacklistService = tokenBlacklistService;
        this.rateLimitService = rateLimitService;
        this.passwordResetService = passwordResetService;
        this.passwordResetNotifier = passwordResetNotifier;
        this.passwordChangeService = passwordChangeService;
        this.userPermissionService = userPermissionService;
        this.authTokenService = authTokenService;
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@Valid @RequestBody LoginRequest request) {
        String identityKey = "login:" + request.getLogin().toLowerCase(Locale.ROOT);
        requireCaptchaOrReject(identityKey, "login:" + request.getLogin());

        try {
            loginLockoutService.checkLockout(request.getLogin());
        } catch (CaptchaRequiredException ex) {
            if (CaptchaService.isVerifiedInCurrentRequest()) {
                loginLockoutService.resetAttempts(request.getLogin());
                rateLimitService.reset(identityKey);
            } else {
                throw ex;
            }
        }

        try {
            var authToken = new UsernamePasswordAuthenticationToken(
                    request.getLogin(), request.getPassword());
            var authentication = authenticationManager.authenticate(authToken);

            CustomUserDetails userDetails = (CustomUserDetails) authentication.getPrincipal();
            loginLockoutService.resetAttempts(request.getLogin());
            rateLimitService.recordSuccess(identityKey);
            log.info("Login bem-sucedido: {}", request.getLogin());
            return ResponseEntity.ok(buildLoginResponse(userDetails));
        } catch (BadCredentialsException | UsernameNotFoundException | DisabledException e) {
            loginLockoutService.recordFailedAttempt(request.getLogin());
            rateLimitService.recordFailure(identityKey);
            log.warn("Tentativa de login inválida: {}", request.getLogin());
            throw new BadCredentialsException("Credenciais inválidas", e);
        }
    }

    @PostMapping("/register")
    public ResponseEntity<LoginResponse> register(@Valid @RequestBody RegisterRequest request) {
        if (captchaService != null && captchaService.isRegisterRequired()
                && !CaptchaService.isVerifiedInCurrentRequest()) {
            log.warn("Captcha exigido para cadastro");
            throw new CaptchaRequiredException("Resolva o captcha para criar sua conta.");
        }
        var response = registrationService.register(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PostMapping("/refresh")
    public ResponseEntity<LoginResponse> refresh(
            @Valid @RequestBody RefreshTokenRequest request) {

        String identityKey = "refresh:" + sha256(request.getRefreshToken());
        requireCaptchaOrReject(identityKey, "refresh");

        try {
            var tokenDoc = refreshTokenService.validateAndRevoke(request.getRefreshToken());

            var userDoc = userRepository.findById(tokenDoc.getUserId())
                    .orElseThrow(() -> new InvalidRefreshTokenException("Refresh token inválido, revogado ou expirado"));

            if (!userDoc.isActive()) {
                refreshTokenService.revokeAllByUserId(userDoc.getId());
                throw new DisabledException("Conta desativada");
            }
            if (userDoc.getLockedUntil() != null && userDoc.getLockedUntil().isAfter(Instant.now())) {
                throw new InvalidRefreshTokenException("Conta temporariamente bloqueada");
            }

            var user = UserMapper.toDomain(userDoc);
            CustomUserDetails userDetails = userDetailsService.toUserDetails(user);
            rateLimitService.recordSuccess(identityKey);
            return ResponseEntity.ok(buildLoginResponse(userDetails));
        } catch (RuntimeException e) {
            rateLimitService.recordFailure(identityKey);
            throw e;
        }
    }

    @PostMapping("/logout")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        var userDetails = requireUserDetails();
        refreshTokenService.revokeAllByUserId(userDetails.getUser().getId());

        String bearer = request.getHeader("Authorization");
        if (bearer != null && bearer.startsWith("Bearer ")) {
            try {
                String jti = tokenProvider.getJti(bearer.substring(7));
                tokenBlacklistService.revoke(jti, userDetails.getUser().getId(),
                        Instant.now().plusMillis(tokenProvider.getExpirationMs()));
            } catch (RuntimeException e) {
                log.warn("Não foi possível revogar o access token no logout: {}", e.getMessage());
            }
        }
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/me/password")
    @Audited
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> changePassword(@Valid @RequestBody ChangePasswordRequest request,
                                               HttpServletRequest httpRequest) {
        var userDetails = requireUserDetails();
        var user = userDetails.getUser();

        String identityKey = "change-pw:" + user.getId();
        requireCaptchaOrReject(identityKey, "change-pw:" + user.getId());

        try {
            passwordChangeService.changePassword(
                    user.getId(), request.getCurrentPassword(), request.getNewPassword());
            rateLimitService.recordSuccess(identityKey);
        } catch (RuntimeException e) {
            rateLimitService.recordFailure(identityKey);
            throw e;
        }

        String bearer = httpRequest.getHeader("Authorization");
        if (bearer != null && bearer.startsWith("Bearer ")) {
            try {
                String jti = tokenProvider.getJti(bearer.substring(7));
                tokenBlacklistService.revoke(jti, user.getId(),
                        Instant.now().plusMillis(tokenProvider.getExpirationMs()));
            } catch (RuntimeException e) {
                log.warn("Não foi possível revogar o access token na troca de senha: {}", e.getMessage());
            }
        }
        log.info("Senha alterada para o usuário: {}", user.getEmail());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<?> forgotPassword(@Valid @RequestBody ForgotPasswordRequest request) {
        String identityKey = "forgot:" + request.getEmail().toLowerCase(Locale.ROOT);
        requireCaptchaOrReject(identityKey, "forgot:" + request.getEmail());

        // Cada solicitação conta como tentativa (independente de o e-mail existir),
        // para impedir abuso do envio de e-mails e enumeração por repetição.
        rateLimitService.recordFailure(identityKey);
        String rawToken = passwordResetService.createResetToken(request.getEmail());

        if (rawToken == null) {
            log.warn("Forgot-password para e-mail desconhecido: {}", request.getEmail());
            return ResponseEntity.ok().build();
        }

        // O token nunca deve ser devolvido na resposta HTTP; ele é entregue
        // fora de banda (e-mail em produção, log em local/test).
        try {
            passwordResetNotifier.send(request.getEmail(), rawToken);
        } catch (RuntimeException e) {
            log.error("Falha ao entregar token de reset para {}", request.getEmail(), e);
        }
        log.info("Solicitação de reset de senha registrada para {}", request.getEmail());
        return ResponseEntity.ok().build();
    }

    @PostMapping("/reset-password")
    @Audited
    public ResponseEntity<Void> resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
        String identityKey = "reset:" + sha256(request.getToken());
        requireCaptchaOrReject(identityKey, "reset");

        try {
            passwordResetService.resetPassword(request.getToken(), request.getNewPassword());
            rateLimitService.recordSuccess(identityKey);
            return ResponseEntity.noContent().build();
        } catch (RuntimeException e) {
            rateLimitService.recordFailure(identityKey);
            throw e;
        }
    }

    @GetMapping("/me")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<MeResponse> me() {
        var userDetails = requireUserDetails();
        var user = userDetails.getUser();
        Map<String, List<String>> academiaPermissoes = AuthTokenService.buildPermissoesMap(userDetails);
        Set<String> academiaIds = Set.copyOf(academiaPermissoes.keySet());

        UserDocument userDoc = userRepository.findById(user.getId()).orElse(null);
        String userName = userDoc != null ? userDoc.getUserName() : user.getUserName();
        String cref = userDoc != null ? userDoc.getCref() : user.getCref();
        String cpf = userDoc != null ? userDoc.getCpf() : user.getCpf();

        return ResponseEntity.ok(new MeResponse(
                user.getId(),
                userName,
                user.getEmail(),
                academiaPermissoes,
                academiaIds,
                cref,
                cpf));
    }

    @PatchMapping("/me")
    @Audited
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<MeResponse> updateProfile(@Valid @RequestBody UpdateProfileRequest request) {
        var userDetails = requireUserDetails();
        var currentUser = userDetails.getUser();

        UserDocument doc = userRepository.findById(currentUser.getId())
                .orElseThrow(() -> new NoSuchElementException("Usuário não encontrado: " + currentUser.getId()));

        if (request.userName() != null) {
            String trimmedName = request.userName().trim();
            userRepository.findByUserName(trimmedName)
                    .filter(existing -> !existing.getId().equals(doc.getId()))
                    .ifPresent(existing -> {
                        throw new IllegalArgumentException("Nome de usuário já está em uso");
                    });
            doc.setUserName(trimmedName);
        }
        if (request.cref() != null) {
            doc.setCref(request.cref());
        }
        if (request.cpf() != null) {
            String normalizedCpf = DocumentNumberUtils.normalizeDigits(request.cpf());
            if (normalizedCpf == null || normalizedCpf.length() != 11
                    || !DocumentNumberUtils.isValidCpf(normalizedCpf)) {
                throw new IllegalArgumentException("CPF inválido");
            }
            userRepository.findByCpf(normalizedCpf)
                    .filter(existing -> !existing.getId().equals(doc.getId()))
                    .ifPresent(existing -> {
                        throw new DuplicateKeyException(
                                "Conflito ao salvar dados. Verifique se já existe um registro com os mesmos dados.");
                    });
            doc.setCpf(normalizedCpf);
        }

        UserDocument saved = userRepository.save(doc);
        Map<String, List<String>> academiaPermissoes = AuthTokenService.buildPermissoesMap(userDetails);
        Set<String> academiaIds = Set.copyOf(academiaPermissoes.keySet());

        return ResponseEntity.ok(new MeResponse(
                saved.getId(),
                saved.getUserName(),
                saved.getEmail(),
                academiaPermissoes,
                academiaIds,
                saved.getCref(),
                saved.getCpf()));
    }

    @GetMapping("/me/tenant")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<?> meuTenant() {
        var userDetails = requireUserDetails();
        requireAuthority("ACADEMIAS_LER");
        String activeTenantId = requireActiveTenantId(userDetails);
        if (tenantService != null) {
            return ResponseEntity.ok(tenantService.findById(activeTenantId));
        }
        return ResponseEntity.notFound().build();
    }

    @PutMapping("/me/tenant")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<?> atualizarMeuTenant(@Valid @RequestBody com.prosup.proinsight.api.dto.request.TenantRequest request) {
        var userDetails = requireUserDetails();
        requireAuthority("ACADEMIAS_ATUALIZAR");
        String activeTenantId = requireActiveTenantId(userDetails);
        if (tenantService != null) {
            return ResponseEntity.ok(tenantService.update(activeTenantId, request));
        }
        return ResponseEntity.notFound().build();
    }

    @GetMapping("/me/academia")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<?> minhaAcademia() {
        var userDetails = requireUserDetails();
        requireAuthority("ACADEMIAS_LER");
        String activeTenantId = requireActiveTenantId(userDetails);
        return ResponseEntity.ok(academiaService.findById(activeTenantId));
    }

    @PutMapping("/me/academia")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<?> atualizarMinhaAcademia(@Valid @RequestBody MinhaAcademiaRequest request) {
        var userDetails = requireUserDetails();
        requireAuthority("ACADEMIAS_ATUALIZAR");
        String activeTenantId = requireActiveTenantId(userDetails);
        var updated = academiaService.updateFromSelf(activeTenantId, request);
        return ResponseEntity.ok(updated);
    }

    private void requireAuthority(String permission) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) {
            throw new AccessDeniedException("Acesso negado");
        }
        boolean allowed = auth.getAuthorities().stream()
                .anyMatch(a -> permission.equals(a.getAuthority()) || "SUPER_ADMIN".equals(a.getAuthority()));
        if (!allowed) {
            throw new AccessDeniedException("Permissão necessária: " + permission);
        }
    }

    private String requireActiveTenantId(CustomUserDetails userDetails) {
        String activeTenantId = TenantContext.getAcademiaId();
        if (activeTenantId == null || activeTenantId.isBlank()) {
            throw new AccessDeniedException("Header X-Academia-Id é obrigatório");
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        boolean isSuperAdmin = auth != null && auth.getAuthorities().stream()
                .anyMatch(a -> "SUPER_ADMIN".equals(a.getAuthority()));
        if (!isSuperAdmin && (userDetails.getAcademiaPermissoes() == null
                || !userDetails.getAcademiaPermissoes().containsKey(activeTenantId)
                || userDetails.getAcademiaPermissoes().get(activeTenantId).isEmpty())) {
            throw new AccessDeniedException("Acesso à organização não permitido");
        }
        return activeTenantId;
    }

    private com.prosup.proinsight.domain.model.User getCurrentUser() {
        return requireUserDetails().getUser();
    }

    /**
     * Em endpoints de autenticação, exceder o limite não gera espera: exige
     * captcha. Um captcha válido já verificado pelo filtro zera o contador da
     * identidade e libera a requisição.
     */
    private void requireCaptchaOrReject(String identityKey, String context) {
        if (!rateLimitService.isBlocked(identityKey)) {
            return;
        }
        if (CaptchaService.isVerifiedInCurrentRequest()) {
            rateLimitService.reset(identityKey);
            log.info("Rate limit por identidade liberado via captcha: {}", context);
            return;
        }
        if (captchaService == null || !captchaService.isEnabled()) {
            log.warn("Rate limit por identidade excedido: {}", context);
            throw new RateLimitExceededException("Muitas tentativas. Tente novamente em 1 minuto.");
        }
        log.warn("Captcha exigido por rate limit de identidade: {}", context);
        throw new CaptchaRequiredException("Muitas tentativas. Resolva o captcha para continuar.");
    }

    private CustomUserDetails requireUserDetails() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof CustomUserDetails userDetails)) {
            throw new InsufficientAuthenticationException("Autenticação de usuário necessária");
        }
        return userDetails;
    }

    private LoginResponse buildLoginResponse(CustomUserDetails userDetails) {
        return authTokenService.buildLoginResponse(userDetails);
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(
                    digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 indisponível", e);
        }
    }
}
