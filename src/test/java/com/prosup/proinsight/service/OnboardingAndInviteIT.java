package com.prosup.proinsight.service;

import com.prosup.proinsight.AbstractIntegrationTest;
import com.prosup.proinsight.bootstrap.PlanInitializer;
import com.prosup.proinsight.bootstrap.RoleInitializer;
import com.prosup.proinsight.domain.enums.Permissao;
import com.prosup.proinsight.infrastructure.persistence.document.EntitlementSource;
import com.prosup.proinsight.infrastructure.persistence.document.RoleDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantEntitlement;
import com.prosup.proinsight.infrastructure.persistence.document.TenantInviteDocument;
import com.prosup.proinsight.infrastructure.persistence.document.UserDocument;
import com.prosup.proinsight.infrastructure.persistence.repository.AvaliacaoFisicaRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.ClienteRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.RefreshTokenRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.RoleRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.TenantInviteRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.TenantRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.UserRepository;
import com.prosup.proinsight.testutil.TestDocumentGenerator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OnboardingAndInviteIT extends AbstractIntegrationTest {

    @Autowired private TestRestTemplate restTemplate;
    @Autowired private UserRepository userRepository;
    @Autowired private TenantRepository tenantRepository;
    @Autowired private TenantInviteRepository tenantInviteRepository;
    @Autowired private ClienteRepository clienteRepository;
    @Autowired private AvaliacaoFisicaRepository avaliacaoFisicaRepository;
    @Autowired private RefreshTokenRepository refreshTokenRepository;
    @Autowired private RoleRepository roleRepository;
    @Autowired private RateLimitService rateLimitService;
    @Autowired private RoleInitializer roleInitializer;
    @Autowired private PlanInitializer planInitializer;

    @BeforeEach
    void setUp() {
        restTemplate.getRestTemplate().setRequestFactory(new JdkClientHttpRequestFactory());
        cleanUp();
        roleInitializer.run();
        planInitializer.run();
        if (!roleRepository.existsById("super_admin_role")) {
            roleRepository.save(new RoleDocument("super_admin_role", "super_admin", "Super Admin", java.util.Set.of(Permissao.SUPER_ADMIN)));
        }
    }

    @AfterEach
    void cleanUp() {
        avaliacaoFisicaRepository.deleteAll();
        clienteRepository.deleteAll();
        tenantInviteRepository.deleteAll();
        tenantRepository.deleteAll();
        refreshTokenRepository.deleteAll();
        userRepository.deleteAll();
        rateLimitService.reset();
    }

    private ResponseEntity<Map> registerSimple(String suffix) {
        return postJson("/api/v1/auth/register", Map.of(
                "userName", "user_" + suffix,
                "email", "user_" + suffix + "@test.com",
                "password", "Senha@123",
                "cpf", TestDocumentGenerator.nextValidCpf()
        ), null, null);
    }

    private ResponseEntity<Map> postJson(String path, Object body, String token, String academiaId) {
        return exchangeJson(path, HttpMethod.POST, body, token, academiaId);
    }

    private ResponseEntity<Map> exchangeJson(String path, HttpMethod method, Object body, String token, String academiaId) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            headers.setBearerAuth(token);
        }
        if (academiaId != null) {
            headers.set("X-Academia-Id", academiaId);
        }
        return restTemplate.exchange(path, method, new HttpEntity<>(body, headers), Map.class);
    }

    private HttpEntity<Void> authEntity(String token, String academiaId) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        if (academiaId != null) {
            headers.set("X-Academia-Id", academiaId);
        }
        return new HttpEntity<>(headers);
    }

    @Test
    @DisplayName("F2.1+F4: registro simplificado normaliza CPF, aceita CREF vazio, mantém 0 tenants e rejeita CPF ausente/inválido")
    void simplifiedRegistration_allowsMultipleNullCrefCpfAndZeroTenants() {
        String s1 = UUID.randomUUID().toString().substring(0, 6);
        String s2 = UUID.randomUUID().toString().substring(0, 6);
        String rawCpf2 = TestDocumentGenerator.nextValidCpf();

        var r1 = registerSimple(s1);
        var r2 = postJson("/api/v1/auth/register", Map.of(
                "userName", "user_" + s2,
                "email", "user_" + s2 + "@test.com",
                "password", "Senha@123",
                "cref", "",
                "cpf", TestDocumentGenerator.formatCpf(rawCpf2)
        ), null, null);

        assertThat(r1.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(r2.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat((Map<?, ?>) r1.getBody().get("academiaPermissoes")).isEmpty();
        assertThat((Map<?, ?>) r2.getBody().get("academiaPermissoes")).isEmpty();
        assertThat(tenantRepository.count()).isZero();

        UserDocument u1 = userRepository.findById((String) r1.getBody().get("userId")).orElseThrow();
        UserDocument u2 = userRepository.findById((String) r2.getBody().get("userId")).orElseThrow();
        assertThat(u1.getCref()).isNull();
        assertThat(u1.getCpf()).hasSize(11);
        assertThat(u2.getCpf()).isEqualTo(rawCpf2);
        assertThat(u1.getTenantIds()).isEmpty();
        assertThat(u1.getAcademiaRoles()).isEmpty();

        var missingCpf = postJson("/api/v1/auth/register", Map.of(
                "userName", "nocpf_" + s1,
                "email", "nocpf_" + s1 + "@test.com",
                "password", "Senha@123"
        ), null, null);
        assertThat(missingCpf.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        var blankCpf = postJson("/api/v1/auth/register", Map.of(
                "userName", "blank_" + s1,
                "email", "blank_" + s1 + "@test.com",
                "password", "Senha@123",
                "cpf", "   "
        ), null, null);
        assertThat(blankCpf.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        var invalidCpf = postJson("/api/v1/auth/register", Map.of(
                "userName", "bad_" + s1,
                "email", "bad_" + s1 + "@test.com",
                "password", "Senha@123",
                "cpf", "123"
        ), null, null);
        assertThat(invalidCpf.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        var repeatedCpf = postJson("/api/v1/auth/register", Map.of(
                "userName", "rep_" + s1,
                "email", "rep_" + s1 + "@test.com",
                "password", "Senha@123",
                "cpf", "11111111111"
        ), null, null);
        assertThat(repeatedCpf.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("F2.4 Explore First: 0-tenant acessa hub/protocolos/tabelas/me/tenants, mas /clientes falha fechado com 403")
    void exploreFirst_zeroTenantCatalogOpenAndClientesFailClosed() {
        var reg = registerSimple(UUID.randomUUID().toString().substring(0, 6));
        String token = (String) reg.getBody().get("token");
        String userId = (String) reg.getBody().get("userId");

        var meResp = restTemplate.exchange("/api/v1/auth/me", HttpMethod.GET, authEntity(token, null), Map.class);
        assertThat(meResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat((List<?>) meResp.getBody().get("academiaIds")).isEmpty();
        assertThat((Map<?, ?>) meResp.getBody().get("academiaPermissoes")).isEmpty();

        var myTenants = restTemplate.exchange("/api/v1/tenants/my", HttpMethod.GET, authEntity(token, null), Map.class);
        assertThat(myTenants.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat((List<?>) myTenants.getBody().get("content")).isEmpty();

        var protocolos = restTemplate.exchange("/api/v1/avaliacoes/protocolos", HttpMethod.GET, authEntity(token, null), Map.class);
        assertThat(protocolos.getStatusCode()).isEqualTo(HttpStatus.OK);

        var hub = restTemplate.exchange("/api/v1/avaliacoes/hub?userId=" + userId, HttpMethod.GET, authEntity(token, null), Map.class);
        assertThat(hub.getStatusCode()).isEqualTo(HttpStatus.OK);

        var tabelas = restTemplate.exchange("/api/v1/tabelas_classificacao", HttpMethod.GET, authEntity(token, null), Map.class);
        assertThat(tabelas.getStatusCode()).isEqualTo(HttpStatus.OK);

        // Fail-closed: 0-tenant user NÃO pode acessar dados de clientes sem tenant
        var clientes = restTemplate.exchange("/api/v1/clientes", HttpMethod.GET, authEntity(token, null), Map.class);
        assertThat(clientes.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        var forgedHeader = restTemplate.exchange("/api/v1/clientes", HttpMethod.GET, authEntity(token, "tenant-forjado"), Map.class);
        assertThat(forgedHeader.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    @DisplayName("F2.2 + F2.4: Onboarding Academia & Personal atualiza /auth/me, /tenants/my e libera criação de cliente e IMC sem CREF")
    void onboardingAcademiaAndPersonal_endToEnd() {
        var reg = registerSimple(UUID.randomUUID().toString().substring(0, 6));
        String oldToken = (String) reg.getBody().get("token");
        String userId = (String) reg.getBody().get("userId");

        // 1. Onboarding Academia (com endereco string e documentNumber válido)
        var acadResp = postJson("/api/v1/onboarding/academia", Map.of(
                "name", "Academia ProFit",
                "documentNumber", TestDocumentGenerator.nextValidCnpj(),
                "telefone", "11999990000",
                "endereco", "Av. Paulista, 1000"
        ), oldToken, null);
        assertThat(acadResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        Map<?, ?> tenantMap = (Map<?, ?>) acadResp.getBody().get("tenant");
        Map<?, ?> authMap = (Map<?, ?>) acadResp.getBody().get("auth");
        String acadId = (String) tenantMap.get("id");
        String newToken = (String) authMap.get("token");

        assertThat(tenantMap.get("type")).isEqualTo("ACADEMIA");
        assertThat(tenantMap.get("activePlanKey")).isEqualTo("beta");
        assertThat((Map<String, Object>) authMap.get("academiaPermissoes")).containsKey(acadId);

        // 2. Token ANTIGO também vê o novo tenant em /auth/me (cache evicted + fresh academiaIds)
        var meWithOldToken = restTemplate.exchange("/api/v1/auth/me", HttpMethod.GET, authEntity(oldToken, null), Map.class);
        assertThat(meWithOldToken.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat((List<String>) meWithOldToken.getBody().get("academiaIds")).containsExactly(acadId);

        // 3. Usuário sem CREF cria cliente e avaliação IMC na nova academia
        var clienteResp = postJson("/api/v1/clientes", Map.of(
                "fullName", "Aluno Teste",
                "email", "aluno_" + UUID.randomUUID().toString().substring(0, 6) + "@test.com",
                "phone", "11988887777",
                "cpf", "52998224725",
                "dataNascimento", "1995-05-15",
                "sexo", "MASCULINO",
                "academiaId", acadId,
                "avaliadorId", userId
        ), newToken, acadId);
        assertThat(clienteResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String clienteId = (String) clienteResp.getBody().get("id");

        var imcResp = postJson("/api/v1/avaliacoes/imc", Map.of(
                "cliente_id", clienteId,
                "protocolo_id", "protocolo_imc_oms",
                "avaliador_id", userId,
                "peso_gramas", 75000,
                "altura_cm", 175
        ), newToken, acadId);
        assertThat(imcResp.getStatusCode()).isEqualTo(HttpStatus.OK);

        // 4. Mesmo usuário também cria tenant Personal Autônomo sem informar nome
        var personalResp = postJson("/api/v1/onboarding/personal", Map.of(), newToken, null);
        assertThat(personalResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        Map<?, ?> personalTenant = (Map<?, ?>) personalResp.getBody().get("tenant");
        assertThat(personalTenant.get("type")).isEqualTo("PERSONAL_AUTONOMO");
        assertThat((String) personalTenant.get("name")).startsWith("Personal - ");

        // 5. /tenants/my retorna ambas as organizações
        var myTenants = restTemplate.exchange("/api/v1/tenants/my", HttpMethod.GET, authEntity(newToken, null), Map.class);
        assertThat(myTenants.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat((List<?>) myTenants.getBody().get("content")).hasSize(2);

        // 6. PATCH /api/v1/auth/me atualiza perfil e limpa CREF quando enviado vazio
        String uniqueCpf = TestDocumentGenerator.nextValidCpf();
        var patchResp = exchangeJson("/api/v1/auth/me", HttpMethod.PATCH, Map.of(
                "userName", "updated_" + UUID.randomUUID().toString().substring(0, 5),
                "cref", "CREF-123456-G/SP",
                "cpf", uniqueCpf
        ), newToken, null);
        assertThat(patchResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(patchResp.getBody().get("cref")).isEqualTo("CREF-123456-G/SP");

        var clearCref = exchangeJson("/api/v1/auth/me", HttpMethod.PATCH, Map.of(
                "cref", ""
        ), newToken, null);
        assertThat(clearCref.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(clearCref.getBody().get("cref")).isNull();
    }

    @Test
    @DisplayName("F2.3: Convites (criar, listar, rejeitar SUPER_ADMIN, resgatar via /onboarding/join, revogar, limite de usos e seats)")
    void inviteLifecycle_endToEnd() {
        var ownerReg = registerSimple("own_" + UUID.randomUUID().toString().substring(0, 5));
        String ownerToken = (String) ownerReg.getBody().get("token");

        var acadResp = postJson("/api/v1/onboarding/academia", Map.of(
                "name", "Academia Convite",
                "documentNumber", TestDocumentGenerator.nextValidCnpj()
        ), ownerToken, null);
        String acadId = (String) ((Map<?, ?>) acadResp.getBody().get("tenant")).get("id");
        String ownerFreshToken = (String) ((Map<?, ?>) acadResp.getBody().get("auth")).get("token");

        // Rejeitar SUPER_ADMIN role
        var superInvite = postJson("/api/v1/tenants/" + acadId + "/invites", Map.of(
                "roleId", "super_admin_role"
        ), ownerFreshToken, acadId);
        assertThat(superInvite.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        // Criar convite de 1 uso
        var createInvite = postJson("/api/v1/tenants/" + acadId + "/invites", Map.of(
                "roleId", RoleInitializer.ROLE_EMPLOYEE_ID,
                "maxUses", 1,
                "expiresInHours", 24
        ), ownerFreshToken, acadId);
        assertThat(createInvite.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String inviteId = (String) createInvite.getBody().get("id");
        String code = (String) createInvite.getBody().get("code");
        assertThat(code).hasSize(8);

        // Listar convites
        var listResp = restTemplate.exchange(
                "/api/v1/tenants/" + acadId + "/invites",
                HttpMethod.GET,
                authEntity(ownerFreshToken, acadId),
                Map.class);
        assertThat(listResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat((List<?>) listResp.getBody().get("content")).hasSize(1);

        // Novo usuário entra usando código
        var memberReg = registerSimple("mem_" + UUID.randomUUID().toString().substring(0, 5));
        String memberOldToken = (String) memberReg.getBody().get("token");

        var joinResp = postJson("/api/v1/onboarding/join", Map.of("code", code.toLowerCase()), memberOldToken, null);
        assertThat(joinResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        String memberFreshToken = (String) ((Map<?, ?>) joinResp.getBody().get("auth")).get("token");

        // Membro recém-entrado acessa /clientes com X-Academia-Id usando tanto token novo quanto antigo (cache evicted)
        var clientesWithNew = restTemplate.exchange("/api/v1/clientes", HttpMethod.GET, authEntity(memberFreshToken, acadId), Map.class);
        assertThat(clientesWithNew.getStatusCode()).isEqualTo(HttpStatus.OK);
        var clientesWithOld = restTemplate.exchange("/api/v1/clientes", HttpMethod.GET, authEntity(memberOldToken, acadId), Map.class);
        assertThat(clientesWithOld.getStatusCode()).isEqualTo(HttpStatus.OK);

        // Reuso de convite esgotado falha com 422
        var anotherReg = registerSimple("m2_" + UUID.randomUUID().toString().substring(0, 5));
        String anotherToken = (String) anotherReg.getBody().get("token");
        var exhaustedJoin = postJson("/api/v1/onboarding/join", Map.of("code", code), anotherToken, null);
        assertThat(exhaustedJoin.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);

        // Criar convite multi-uso e revogar
        var secondInvite = postJson("/api/v1/tenants/" + acadId + "/invites", Map.of("maxUses", 5), ownerFreshToken, acadId);
        String secondId = (String) secondInvite.getBody().get("id");
        String secondCode = (String) secondInvite.getBody().get("code");

        var revokeResp = restTemplate.exchange(
                "/api/v1/tenants/" + acadId + "/invites/" + secondId,
                HttpMethod.DELETE,
                authEntity(ownerFreshToken, acadId),
                Void.class);
        assertThat(revokeResp.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        var revokedJoin = postJson("/api/v1/onboarding/join", Map.of("code", secondCode), anotherToken, null);
        assertThat(revokedJoin.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);

        // Convite expirado falha com 422
        TenantInviteDocument expiredDoc = new TenantInviteDocument();
        expiredDoc.setCode("EXP12345");
        expiredDoc.setTenantId(acadId);
        expiredDoc.setTenantName("Academia Convite");
        expiredDoc.setRoleId(RoleInitializer.ROLE_EVALUATOR_ID);
        expiredDoc.setMaxUses(5);
        expiredDoc.setUsedCount(0);
        expiredDoc.setActive(true);
        expiredDoc.setExpiresAt(Instant.now().minusSeconds(60));
        tenantInviteRepository.save(expiredDoc);

        var expiredJoin = postJson("/api/v1/onboarding/join", Map.of("code", "EXP12345"), anotherToken, null);
        assertThat(expiredJoin.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);

        // Limite de seats (1) impede entrada de segundo membro mesmo com convite válido pré-existente
        var thirdInvite = postJson("/api/v1/tenants/" + acadId + "/invites", Map.of("maxUses", 5), ownerFreshToken, acadId);
        assertThat(thirdInvite.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String thirdCode = (String) thirdInvite.getBody().get("code");

        TenantDocument acadDoc = tenantRepository.findById(acadId).orElseThrow();
        acadDoc.getTenantEntitlements().removeIf(e -> "seats".equals(e.getFeatureKey()));
        acadDoc.getTenantEntitlements().add(new TenantEntitlement("seats", 1L, EntitlementSource.TRIAL, Instant.now().plusSeconds(3600)));
        tenantRepository.save(acadDoc);

        var seatFullJoin = postJson("/api/v1/onboarding/join", Map.of("code", thirdCode), anotherToken, null);
        assertThat(seatFullJoin.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);

        var blockedInvite = postJson("/api/v1/tenants/" + acadId + "/invites", Map.of("maxUses", 1), ownerFreshToken, acadId);
        assertThat(blockedInvite.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    @DisplayName("F2.2: Onboarding Academia com documentNumber duplicado retorna 409 CONFLICT")
    void onboardingAcademia_duplicateDocumentNumberReturnsConflict() {
        String cnpj = TestDocumentGenerator.nextValidCnpj();

        var firstReg = registerSimple("dup1_" + UUID.randomUUID().toString().substring(0, 5));
        String firstToken = (String) firstReg.getBody().get("token");
        var firstResp = postJson("/api/v1/onboarding/academia", Map.of(
                "name", "Academia CNPJ 1",
                "documentNumber", cnpj
        ), firstToken, null);
        assertThat(firstResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        var secondReg = registerSimple("dup2_" + UUID.randomUUID().toString().substring(0, 5));
        String secondToken = (String) secondReg.getBody().get("token");
        var duplicateResp = postJson("/api/v1/onboarding/academia", Map.of(
                "name", "Academia CNPJ 2",
                "documentNumber", TestDocumentGenerator.formatCnpj(cnpj)
        ), secondToken, null);
        assertThat(duplicateResp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }
}
