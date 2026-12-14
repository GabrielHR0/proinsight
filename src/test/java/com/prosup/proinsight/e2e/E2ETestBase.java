package com.prosup.proinsight.e2e;

import com.prosup.proinsight.bootstrap.PlanInitializer;
import com.prosup.proinsight.bootstrap.PlanPriceInitializer;
import com.prosup.proinsight.bootstrap.ProtocoloAvaliacaoInitializer;
import com.prosup.proinsight.bootstrap.RoleInitializer;
import com.prosup.proinsight.bootstrap.TabelaClassificacaoInitializer;
import com.prosup.proinsight.config.LoginRateLimiterFilter;
import com.prosup.proinsight.config.TenantRateLimiterFilter;
import com.prosup.proinsight.domain.enums.Permissao;
import com.prosup.proinsight.infrastructure.persistence.document.ApiKeyDocument;
import com.prosup.proinsight.infrastructure.persistence.document.RoleDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TabelaClassificacaoDocument;
import com.prosup.proinsight.infrastructure.persistence.document.UserDocument;
import com.prosup.proinsight.infrastructure.persistence.repository.AcademiaRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.ApiKeyRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.AuditLogRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.AvaliacaoFisicaRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.ClienteRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.PasswordResetTokenRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.ProtocoloAvaliacaoRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.RefreshTokenRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.RevokedTokenRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.RoleRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.TabelaClassificacaoRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.TenantInviteRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.TenantRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.UserRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.UsuarioProtocoloFavoritoRepository;
import com.prosup.proinsight.service.RateLimitService;
import com.prosup.proinsight.service.UserPermissionService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Shared opaque-box E2E base class (Tiers 1-4).
 *
 * Uses a single Spring Boot ApplicationContext across all *E2EIT suites,
 * cleans all 12 mutable collections, evicts UserPermissionService caches,
 * resets rate limiters, and preserves/re-runs catalog initializers.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@AutoConfigureObservability
@Tag("e2e")
public abstract class E2ETestBase {

    public static final String DEFAULT_PASSWORD = "Password@123";
    public static final String SUPER_ADMIN_ROLE_ID = "super_admin_role";
    protected static final MediaType PROBLEM_JSON = MediaType.APPLICATION_PROBLEM_JSON;

    private static final AtomicInteger SEQUENCE = new AtomicInteger(1000);

    @Autowired
    protected TestRestTemplate restTemplate;

    @Autowired
    protected AvaliacaoFisicaRepository avaliacaoFisicaRepository;
    @Autowired
    protected ClienteRepository clienteRepository;
    @Autowired
    protected TenantInviteRepository tenantInviteRepository;
    @Autowired
    protected AcademiaRepository academiaRepository;
    @Autowired
    protected TenantRepository tenantRepository;
    @Autowired
    protected RefreshTokenRepository refreshTokenRepository;
    @Autowired
    protected RevokedTokenRepository revokedTokenRepository;
    @Autowired
    protected PasswordResetTokenRepository passwordResetTokenRepository;
    @Autowired
    protected ApiKeyRepository apiKeyRepository;
    @Autowired
    protected AuditLogRepository auditLogRepository;
    @Autowired
    protected UsuarioProtocoloFavoritoRepository usuarioProtocoloFavoritoRepository;
    @Autowired
    protected UserRepository userRepository;

    private static final List<String> REQUIRED_TABELA_IDS = List.of(
            "classificacao_cooper_12min",
            "classificacao_esteira_incremental",
            "classificacao_imc_oms",
            "classificacao_gordura_corporal",
            "classificacao_fullerton_sentar_levantar",
            "classificacao_fullerton_flexao_cotovelo",
            "classificacao_fullerton_marcha_2min",
            "classificacao_fullerton_sentar_alcancar_pes",
            "classificacao_fullerton_alcancar_costas",
            "classificacao_fullerton_levantar_caminhar"
    );

    private static final List<String> REQUIRED_PROTOCOLO_IDS = List.of(
            "protocolo_imc_oms",
            "protocolo_vo2max_cooper",
            "protocolo_vo2max_esteira_incremental",
            "protocolo_avaliacao_funcional_idoso"
    );

    @Autowired
    protected RoleRepository roleRepository;
    @Autowired
    protected TabelaClassificacaoRepository tabelaClassificacaoRepository;
    @Autowired
    protected ProtocoloAvaliacaoRepository protocoloAvaliacaoRepository;
    @Autowired
    protected RoleInitializer roleInitializer;
    @Autowired
    protected PlanInitializer planInitializer;
    @Autowired
    protected PlanPriceInitializer planPriceInitializer;
    @Autowired
    protected TabelaClassificacaoInitializer tabelaClassificacaoInitializer;
    @Autowired
    protected ProtocoloAvaliacaoInitializer protocoloAvaliacaoInitializer;

    @Autowired
    protected UserPermissionService userPermissionService;
    @Autowired
    protected PasswordEncoder passwordEncoder;

    @Autowired
    protected LoginRateLimiterFilter loginRateLimiter;
    @Autowired
    protected RateLimitService rateLimitService;
    @Autowired
    protected TenantRateLimiterFilter tenantRateLimiter;

    @Value("${jwt.secret}")
    protected String jwtSecret;
    @Value("${jwt.issuer}")
    protected String jwtIssuer;
    @Value("${jwt.audience}")
    protected String jwtAudience;

    public record AuthSession(
            String token,
            String refreshToken,
            String userId,
            String userName,
            String email,
            String cpf
    ) {}

    @BeforeEach
    void setUpE2EBase() {
        restTemplate.getRestTemplate().setRequestFactory(new JdkClientHttpRequestFactory());
        resetRateLimiters();
        cleanAllMutableState();
        ensureCatalogSeeded();
    }

    @AfterEach
    void tearDownE2EBase() {
        resetRateLimiters();
        cleanAllMutableState();
    }

    protected void resetRateLimiters() {
        loginRateLimiter.reset();
        rateLimitService.reset();
        tenantRateLimiter.reset();
    }

    private void cleanAllMutableState() {
        userRepository.findAll().forEach(u -> {
            if (u.getId() != null) {
                userPermissionService.evict(u.getId());
            }
        });
        avaliacaoFisicaRepository.deleteAll();
        clienteRepository.deleteAll();
        tenantInviteRepository.deleteAll();
        academiaRepository.deleteAll();
        tenantRepository.deleteAll();
        refreshTokenRepository.deleteAll();
        revokedTokenRepository.deleteAll();
        passwordResetTokenRepository.deleteAll();
        apiKeyRepository.deleteAll();
        auditLogRepository.deleteAll();
        usuarioProtocoloFavoritoRepository.deleteAll();
        userRepository.deleteAll();
    }

    protected void ensureCatalogSeeded() {
        roleInitializer.run();
        planInitializer.run();
        planPriceInitializer.run();

        List<TabelaClassificacaoDocument> strayTabelas = tabelaClassificacaoRepository.findAll().stream()
                .filter(doc -> "test-polymorphic".equals(doc.getNome())
                        || (doc.getId() != null && !REQUIRED_TABELA_IDS.contains(doc.getId())))
                .toList();
        if (!strayTabelas.isEmpty()) {
            tabelaClassificacaoRepository.deleteAll(strayTabelas);
        }

        boolean missingTabela = REQUIRED_TABELA_IDS.stream()
                .anyMatch(id -> !tabelaClassificacaoRepository.existsById(id));
        if (missingTabela || !strayTabelas.isEmpty()) {
            tabelaClassificacaoInitializer.run();
        }

        boolean missingProtocolo = REQUIRED_PROTOCOLO_IDS.stream()
                .anyMatch(id -> !protocoloAvaliacaoRepository.existsById(id));
        if (missingProtocolo) {
            protocoloAvaliacaoInitializer.run();
        }
    }

    protected String ensureSuperAdminRole() {
        if (!roleRepository.existsById(SUPER_ADMIN_ROLE_ID)) {
            roleRepository.save(new RoleDocument(
                    SUPER_ADMIN_ROLE_ID,
                    "Super Administrador",
                    "Global platform administrator",
                    Set.of(Permissao.values())
            ));
        }
        return SUPER_ADMIN_ROLE_ID;
    }

    // ── Brazilian Mod-11 CPF & CNPJ Generators ─────────────────────────────

    protected static String nextValidCpf() {
        int seed = SEQUENCE.incrementAndGet();
        int[] digits = new int[11];
        long base = 100_000_000L + (seed * 7919L % 899_999_999L);
        String baseStr = String.format("%09d", base);
        boolean allSame = true;
        for (int i = 0; i < 9; i++) {
            digits[i] = baseStr.charAt(i) - '0';
            if (i > 0 && digits[i] != digits[0]) {
                allSame = false;
            }
        }
        if (allSame) {
            digits[8] = (digits[8] + 1) % 10;
        }
        int sum1 = 0;
        for (int i = 0; i < 9; i++) {
            sum1 += digits[i] * (10 - i);
        }
        int rem1 = sum1 % 11;
        digits[9] = rem1 < 2 ? 0 : 11 - rem1;

        int sum2 = 0;
        for (int i = 0; i < 10; i++) {
            sum2 += digits[i] * (11 - i);
        }
        int rem2 = sum2 % 11;
        digits[10] = rem2 < 2 ? 0 : 11 - rem2;

        StringBuilder sb = new StringBuilder(11);
        for (int d : digits) {
            sb.append(d);
        }
        return sb.toString();
    }

    protected static String formatCpf(String digits11) {
        return digits11.substring(0, 3) + "."
                + digits11.substring(3, 6) + "."
                + digits11.substring(6, 9) + "-"
                + digits11.substring(9, 11);
    }

    protected static String nextValidCnpj() {
        int seed = SEQUENCE.incrementAndGet();
        int[] digits = new int[14];
        long base = 10_000_000L + (seed * 4999L % 89_999_999L);
        String baseStr = String.format("%08d", base) + "0001";
        for (int i = 0; i < 12; i++) {
            digits[i] = baseStr.charAt(i) - '0';
        }
        int[] w1 = {5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
        int sum1 = 0;
        for (int i = 0; i < 12; i++) {
            sum1 += digits[i] * w1[i];
        }
        int rem1 = sum1 % 11;
        digits[12] = rem1 < 2 ? 0 : 11 - rem1;

        int[] w2 = {6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
        int sum2 = 0;
        for (int i = 0; i < 13; i++) {
            sum2 += digits[i] * w2[i];
        }
        int rem2 = sum2 % 11;
        digits[13] = rem2 < 2 ? 0 : 11 - rem2;

        StringBuilder sb = new StringBuilder(14);
        for (int d : digits) {
            sb.append(d);
        }
        return sb.toString();
    }

    protected static String formatCnpj(String digits14) {
        return digits14.substring(0, 2) + "."
                + digits14.substring(2, 5) + "."
                + digits14.substring(5, 8) + "/"
                + digits14.substring(8, 12) + "-"
                + digits14.substring(12, 14);
    }

    protected static String uniqueSuffix() {
        return SEQUENCE.incrementAndGet() + "_" + UUID.randomUUID().toString().substring(0, 6);
    }

    // ── User & Auth Helpers ────────────────────────────────────────────────

    protected AuthSession registerUser(String prefix) {
        String suffix = prefix + "_" + uniqueSuffix();
        String userName = "usr_" + suffix;
        String email = userName + "@proinsight-e2e.test";
        String cpf = nextValidCpf();

        Map<String, Object> payload = Map.of(
                "userName", userName,
                "email", email,
                "password", DEFAULT_PASSWORD,
                "cpf", formatCpf(cpf)
        );
        ResponseEntity<Map> resp = postMap("/api/v1/auth/register", payload, null, null);
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        Map<?, ?> body = resp.getBody();
        assertThat(body).isNotNull();
        return new AuthSession(
                (String) body.get("token"),
                (String) body.get("refreshToken"),
                (String) body.get("userId"),
                (String) body.get("userName"),
                (String) body.get("email"),
                cpf
        );
    }

    protected ResponseEntity<Map> loginRequest(String login, String password, String academiaId) {
        return postMap("/api/v1/auth/login", Map.of(
                "login", login,
                "password", password
        ), null, academiaId);
    }

    protected AuthSession loginAs(String login, String password) {
        ResponseEntity<Map> resp = loginRequest(login, password, null);
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        Map<?, ?> body = resp.getBody();
        assertThat(body).isNotNull();
        return new AuthSession(
                (String) body.get("token"),
                (String) body.get("refreshToken"),
                (String) body.get("userId"),
                (String) body.get("userName"),
                (String) body.get("email"),
                null
        );
    }

    protected ResponseEntity<Map> refreshRequest(String refreshToken, String academiaId) {
        return postMap("/api/v1/auth/refresh", Map.of("refreshToken", refreshToken), null, academiaId);
    }

    protected AuthSession createSuperAdminSession() {
        String superRoleId = ensureSuperAdminRole();
        String suffix = uniqueSuffix();
        String userName = "superadmin_" + suffix;
        String email = userName + "@proinsight-e2e.test";
        String cpf = nextValidCpf();

        UserDocument doc = new UserDocument();
        doc.setUserName(userName);
        doc.setEmail(email);
        doc.setPassword(passwordEncoder.encode(DEFAULT_PASSWORD));
        doc.setCpf(cpf);
        doc.setActive(true);
        doc.setAcademiaRoles(Map.of("system_platform", Set.of(superRoleId)));
        doc.setTenantIds(Set.of("system_platform"));
        UserDocument saved = userRepository.save(doc);

        AuthSession session = loginAs(email, DEFAULT_PASSWORD);
        return new AuthSession(session.token(), session.refreshToken(), saved.getId(), userName, email, cpf);
    }

    protected String createUserWithRoleInTenant(String prefix, String tenantId, String roleId) {
        String suffix = prefix + "_" + uniqueSuffix();
        UserDocument doc = new UserDocument();
        doc.setUserName("seed_" + suffix);
        doc.setEmail("seed_" + suffix + "@proinsight-e2e.test");
        doc.setPassword(passwordEncoder.encode(DEFAULT_PASSWORD));
        doc.setCpf(nextValidCpf());
        doc.setActive(true);
        doc.setAcademiaRoles(Map.of(tenantId, Set.of(roleId)));
        doc.setTenantIds(Set.of(tenantId));
        UserDocument saved = userRepository.save(doc);
        tenantRepository.findById(tenantId).ifPresent(tenant -> {
            if (tenant.getMembers() == null) {
                tenant.setMembers(new HashSet<>());
            }
            if (tenant.getMembers().add(saved.getId())) {
                tenantRepository.save(tenant);
            }
        });
        return saved.getId();
    }

    // ── Onboarding & Domain Helpers ────────────────────────────────────────

    protected record TenantOnboardingResult(String tenantId, String freshToken, String refreshToken, Map<?, ?> tenant) {}

    protected TenantOnboardingResult onboardAcademia(String token, String name, String cnpj) {
        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        body.put("documentNumber", cnpj);
        body.put("telefone", "11999990000");
        body.put("endereco", Map.of(
                "rua", "Av. Paulista",
                "numero", "1000",
                "cidade", "Sao Paulo",
                "estado", "SP",
                "cep", "01310100"
        ));
        ResponseEntity<Map> resp = postMap("/api/v1/onboarding/academia", body, token, null);
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        Map<?, ?> tenant = (Map<?, ?>) resp.getBody().get("tenant");
        Map<?, ?> auth = (Map<?, ?>) resp.getBody().get("auth");
        return new TenantOnboardingResult(
                (String) tenant.get("id"),
                (String) auth.get("token"),
                (String) auth.get("refreshToken"),
                tenant
        );
    }

    protected TenantOnboardingResult onboardPersonal(String token, String name) {
        Map<String, Object> body = name != null ? Map.of("name", name) : Map.of();
        ResponseEntity<Map> resp = postMap("/api/v1/onboarding/personal", body, token, null);
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        Map<?, ?> tenant = (Map<?, ?>) resp.getBody().get("tenant");
        Map<?, ?> auth = (Map<?, ?>) resp.getBody().get("auth");
        return new TenantOnboardingResult(
                (String) tenant.get("id"),
                (String) auth.get("token"),
                (String) auth.get("refreshToken"),
                tenant
        );
    }

    protected String createClient(String token, String academiaId, String avaliadorId,
                                  String fullName, String cpf, String birthDate, String sexo) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("fullName", fullName);
        payload.put("email", "client_" + uniqueSuffix() + "@proinsight-e2e.test");
        payload.put("phone", "11988887777");
        payload.put("cpf", cpf);
        payload.put("dataNascimento", birthDate);
        payload.put("sexo", sexo);
        payload.put("academiaId", academiaId);
        payload.put("avaliadorId", avaliadorId);

        ResponseEntity<Map> resp = postMap("/api/v1/clientes", payload, token, academiaId);
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return (String) resp.getBody().get("id");
    }

    // ── JWT & API Key Forging Helpers ──────────────────────────────────────

    private SecretKey signingKey() {
        return Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtSecret));
    }

    protected String forgeExpiredJwt(String userId, String email) {
        return Jwts.builder()
                .id("jti-exp-" + UUID.randomUUID())
                .issuer(jwtIssuer)
                .audience().add(jwtAudience).and()
                .subject(email)
                .claim("userId", userId)
                .issuedAt(new Date(System.currentTimeMillis() - 60_000))
                .expiration(new Date(System.currentTimeMillis() - 5_000))
                .signWith(signingKey())
                .compact();
    }

    protected String forgeWrongKeyJwt(String userId, String email) {
        String attackerSecret = "YXR0YWNrZXJTZWNyZXRLZXkzMkJ5dGVzK2ZvcldlYWtzITIzNDU2Nzg5MDEyMzQ1Njc4OTAxMjM0NTY3";
        SecretKey key = Keys.hmacShaKeyFor(Decoders.BASE64.decode(attackerSecret));
        return Jwts.builder()
                .id("jti-wrong-" + UUID.randomUUID())
                .issuer(jwtIssuer)
                .audience().add(jwtAudience).and()
                .subject(email)
                .claim("userId", userId)
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(key)
                .compact();
    }

    protected String forgeAlgNoneJwt(String userId, String email) {
        String header = base64Url("{\"alg\":\"none\",\"typ\":\"JWT\"}");
        String payload = base64Url("{\"sub\":\"" + email + "\",\"userId\":\"" + userId + "\",\"jti\":\"alg-none\"}");
        return header + "." + payload + ".";
    }

    protected String forgeMissingJtiJwt(String userId, String email) {
        return Jwts.builder()
                .issuer(jwtIssuer)
                .audience().add(jwtAudience).and()
                .subject(email)
                .claim("userId", userId)
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(signingKey())
                .compact();
    }

    protected String forgeUnknownUserJwt(String fakeUserId, String academiaId) {
        return Jwts.builder()
                .id("jti-unknown-" + UUID.randomUUID())
                .issuer(jwtIssuer)
                .audience().add(jwtAudience).and()
                .subject("ghost@proinsight-e2e.test")
                .claim("userId", fakeUserId)
                .claim("academiaIds", List.of(academiaId))
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(signingKey())
                .compact();
    }

    protected String createApiKey(String academiaId, Set<String> permissions, Instant expiresAt, boolean active) {
        String rawKey = "pk_" + UUID.randomUUID().toString().replace("-", "");
        ApiKeyDocument doc = new ApiKeyDocument(
                sha256Hex(rawKey),
                academiaId,
                permissions,
                expiresAt,
                "e2e-key"
        );
        doc.setActive(active);
        apiKeyRepository.save(doc);
        return rawKey;
    }

    protected static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String base64Url(String raw) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    // ── HTTP Exchange Helpers ──────────────────────────────────────────────

    protected HttpEntity<Void> authEntity(String token, String academiaId) {
        HttpHeaders headers = new HttpHeaders();
        if (token != null) {
            headers.setBearerAuth(token);
        }
        if (academiaId != null) {
            headers.set("X-Academia-Id", academiaId);
        }
        return new HttpEntity<>(headers);
    }

    protected HttpEntity<Object> jsonEntity(Object body, String token, String academiaId) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            headers.setBearerAuth(token);
        }
        if (academiaId != null) {
            headers.set("X-Academia-Id", academiaId);
        }
        return new HttpEntity<>(body, headers);
    }

    protected ResponseEntity<Map> getMap(String url, String token, String academiaId) {
        return restTemplate.exchange(url, HttpMethod.GET, authEntity(token, academiaId), Map.class);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    protected ResponseEntity<List> getList(String url, String token, String academiaId) {
        ResponseEntity<Object> raw = restTemplate.exchange(
                url, HttpMethod.GET, authEntity(token, academiaId), Object.class);
        Object body = raw.getBody();
        List<?> content = body instanceof Map<?, ?> map ? (List<?>) map.get("content") : (List<?>) body;
        return new ResponseEntity<>(content, raw.getHeaders(), raw.getStatusCode());
    }

    protected ResponseEntity<String> getString(String url, String token, String academiaId) {
        return restTemplate.exchange(url, HttpMethod.GET, authEntity(token, academiaId), String.class);
    }

    protected ResponseEntity<Map> postMap(String url, Object body, String token, String academiaId) {
        return restTemplate.exchange(url, HttpMethod.POST, jsonEntity(body, token, academiaId), Map.class);
    }

    protected ResponseEntity<String> postString(String url, Object body, String token, String academiaId) {
        return restTemplate.exchange(url, HttpMethod.POST, jsonEntity(body, token, academiaId), String.class);
    }

    protected ResponseEntity<Map> putMap(String url, Object body, String token, String academiaId) {
        return restTemplate.exchange(url, HttpMethod.PUT, jsonEntity(body, token, academiaId), Map.class);
    }

    protected ResponseEntity<Map> patchMap(String url, Object body, String token, String academiaId) {
        return restTemplate.exchange(url, HttpMethod.PATCH, jsonEntity(body, token, academiaId), Map.class);
    }

    protected ResponseEntity<Void> deleteVoid(String url, String token, String academiaId) {
        return restTemplate.exchange(url, HttpMethod.DELETE, authEntity(token, academiaId), Void.class);
    }

    protected ResponseEntity<Map> deleteMap(String url, String token, String academiaId) {
        return restTemplate.exchange(url, HttpMethod.DELETE, authEntity(token, academiaId), Map.class);
    }

    // ── RFC 7807 ProblemDetail Assertions ──────────────────────────────────

    protected void assertProblemDetail(ResponseEntity<Map> response, HttpStatus expectedStatus) {
        assertThat(response.getStatusCode()).isEqualTo(expectedStatus);
        assertProblemDetailBody(response, expectedStatus.value());
    }

    protected void assertProblemDetailStatusIn(ResponseEntity<Map> response, HttpStatus... expectedStatuses) {
        List<Integer> allowedCodes = Arrays.stream(expectedStatuses)
                .map(HttpStatus::value)
                .toList();
        int actualCode = response.getStatusCode().value();
        assertThat(actualCode).isIn(allowedCodes);
        assertProblemDetailBody(response, actualCode);
    }

    protected void assertSecurityNoStoreHeaders(ResponseEntity<?> response) {
        String cacheControl = response.getHeaders().getCacheControl();
        assertThat(cacheControl)
                .as("Expected Cache-Control containing no-store on security error response")
                .isNotNull()
                .contains("no-store");
        if (response.getStatusCode().equals(HttpStatus.UNAUTHORIZED)) {
            assertThat(response.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE))
                    .as("Expected WWW-Authenticate: Bearer on 401 response")
                    .isNotNull()
                    .contains("Bearer");
        }
    }

    private void assertProblemDetailBody(ResponseEntity<Map> response, int expectedStatusCode) {
        MediaType contentType = response.getHeaders().getContentType();
        assertThat(contentType).isNotNull();
        assertThat(PROBLEM_JSON.isCompatibleWith(contentType))
                .as("Expected application/problem+json but got %s", contentType)
                .isTrue();

        Map<?, ?> body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.get("status")).isEqualTo(expectedStatusCode);
        assertThat(body.get("title")).as("ProblemDetail title").isInstanceOf(String.class);
        assertThat((String) body.get("title")).isNotBlank();
        assertThat(body.get("detail")).as("ProblemDetail detail").isInstanceOf(String.class);
        assertThat((String) body.get("detail")).isNotBlank();
        String detail = (String) body.get("detail");
        assertThat(detail).doesNotContain("java.lang.", "org.springframework.", "Exception:");
    }
}
