package com.prosup.proinsight.e2e;

import com.prosup.proinsight.bootstrap.RoleInitializer;
import com.prosup.proinsight.infrastructure.persistence.document.TenantInviteDocument;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("e2e")
class TenantAcademiaUnificationE2EIT extends E2ETestBase {

    @SuppressWarnings("unchecked")
    private long extractLimit(Map<?, ?> tenant, String featureKey) {
        List<Map<String, Object>> entitlements = (List<Map<String, Object>>) tenant.get("tenantEntitlements");
        assertThat(entitlements).isNotNull();
        return entitlements.stream()
                .filter(e -> featureKey.equals(e.get("featureKey")))
                .mapToLong(e -> ((Number) e.get("limitValue")).longValue())
                .sum();
    }

    @Test
    @DisplayName("[T1-F4-01] Onboarding ACADEMIA initializes beta trial (seats=5, allowStaffSharing=true) and syncs memberships")
    @SuppressWarnings("unchecked")
    void onboardingAcademia_createsTenantWithBetaTrialAndAllowStaffSharingTrue() {
        AuthSession owner = registerUser("f4acad");
        TenantOnboardingResult res = onboardAcademia(owner.token(), "Academia ProFit", formatCnpj(nextValidCnpj()));

        Map<?, ?> tenant = res.tenant();
        assertThat(tenant.get("type")).isEqualTo("ACADEMIA");
        assertThat(tenant.get("activePlanKey")).isEqualTo("beta");
        assertThat((Boolean) tenant.get("active")).isTrue();
        Map<?, ?> settings = (Map<?, ?>) tenant.get("settings");
        assertThat(settings.get("allowStaffSharing")).isEqualTo(true);
        assertThat((List<String>) tenant.get("members")).contains(owner.userId());
        assertThat(extractLimit(tenant, "seats")).isEqualTo(5L);
        assertThat(extractLimit(tenant, "clientes")).isEqualTo(100L);

        ResponseEntity<Map> meResp = getMap("/api/v1/auth/me", res.freshToken(), null);
        assertThat(meResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat((List<String>) meResp.getBody().get("academiaIds")).contains(res.tenantId());
    }

    @Test
    @DisplayName("[T1-F4-02] Onboarding PERSONAL_AUTONOMO sets default name, null documentNumber, allowStaffSharing=false, seats=1")
    void onboardingPersonal_createsTenantWithAllowStaffSharingFalseAndSeats1() {
        AuthSession owner = registerUser("f4pers");
        TenantOnboardingResult res = onboardPersonal(owner.token(), null);

        Map<?, ?> tenant = res.tenant();
        assertThat(tenant.get("type")).isEqualTo("PERSONAL_AUTONOMO");
        assertThat((String) tenant.get("name")).startsWith("Personal - ");
        assertThat(tenant.get("documentNumber")).isNull();
        assertThat(tenant.get("activePlanKey")).isEqualTo("beta");
        Map<?, ?> settings = (Map<?, ?>) tenant.get("settings");
        assertThat(settings.get("allowStaffSharing")).isEqualTo(false);
        assertThat(extractLimit(tenant, "seats")).isEqualTo(1L);
    }

    @Test
    @DisplayName("[T1-F4-03] Bidirectional Academia <-> Tenant unification across /onboarding/academia, /academias/{id}, /auth/me/academia, and /tenants/{id}")
    @SuppressWarnings("unchecked")
    void academiaControllerCreate_unifiesWithTenantAndSupportsClientQuota() {
        AuthSession owner = registerUser("f4uni");
        TenantOnboardingResult seedAcad = onboardAcademia(owner.token(), "Seed Gym", formatCnpj(nextValidCnpj()));

        // Bidirectional check 1: POST /onboarding/academia -> GET /academias/{id} & GET/PUT /auth/me/academia
        ResponseEntity<Map> getSeedAcad = getMap("/api/v1/academias/" + seedAcad.tenantId(),
                seedAcad.freshToken(), seedAcad.tenantId());
        assertThat(getSeedAcad.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(getSeedAcad.getBody().get("id")).isEqualTo(seedAcad.tenantId());

        ResponseEntity<Map> getMyAcad = getMap("/api/v1/auth/me/academia",
                seedAcad.freshToken(), seedAcad.tenantId());
        assertThat(getMyAcad.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(getMyAcad.getBody().get("id")).isEqualTo(seedAcad.tenantId());

        ResponseEntity<Map> putMyAcad = putMap("/api/v1/auth/me/academia", Map.of(
                "nomeFantasia", "Seed Gym Updated",
                "telefone", "11988887777"
        ), seedAcad.freshToken(), seedAcad.tenantId());
        assertThat(putMyAcad.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(putMyAcad.getBody().get("nomeFantasia")).isEqualTo("Seed Gym Updated");

        // Bidirectional check 2: POST /api/v1/academias -> GET /tenants/{id}, /tenants/my, & client quota
        String secondCnpj = formatCnpj(nextValidCnpj());
        ResponseEntity<Map> createAcad = postMap("/api/v1/academias", Map.of(
                "ownerId", owner.userId(),
                "nomeFantasia", "Unified Gym Two",
                "razaoSocial", "Unified Gym Two LTDA",
                "cnpj", secondCnpj,
                "telefone", "11999991111",
                "endereco", Map.of(
                        "rua", "Rua Augusta",
                        "numero", "500",
                        "cidade", "Sao Paulo",
                        "estado", "SP",
                        "cep", "01305000"
                )
        ), seedAcad.freshToken(), seedAcad.tenantId());
        assertThat(createAcad.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String acad2Id = (String) createAcad.getBody().get("id");
        assertThat(acad2Id).isNotBlank();

        ResponseEntity<Map> tenantGet = getMap("/api/v1/tenants/" + acad2Id, seedAcad.freshToken(), acad2Id);
        assertThat(tenantGet.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(tenantGet.getBody().get("type")).isEqualTo("ACADEMIA");

        ResponseEntity<List> myTenants = getList("/api/v1/tenants/my", seedAcad.freshToken(), null);
        assertThat(myTenants.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(myTenants.getBody()).hasSize(2);

        String clientId = createClient(seedAcad.freshToken(), acad2Id, owner.userId(),
                "Unified Client", nextValidCpf(), "1993-08-19", "FEMININO");
        assertThat(clientId).isNotBlank();
    }

    @Test
    @DisplayName("[T1-F4-04] Plan catalog, price calculation, and purchase-plan update entitlements and PriceSnapshot")
    void planCatalogCalculationAndPurchase_updatesEntitlementsAndPriceSnapshot() {
        AuthSession owner = registerUser("f4plan");
        TenantOnboardingResult acad = onboardAcademia(owner.token(), "F4 Plan Gym", formatCnpj(nextValidCnpj()));

        ResponseEntity<List> catalog = getList("/api/v1/plans?type=ACADEMIA", owner.token(), null);
        assertThat(catalog.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(catalog.getBody()).isNotEmpty();

        ResponseEntity<Map> purchase = postMap("/api/v1/tenants/" + acad.tenantId() + "/purchase-plan", Map.of(
                "planKey", "academia_pro",
                "priceId", "price_academia_pro_mensal"
        ), acad.freshToken(), acad.tenantId());
        assertThat(purchase.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(purchase.getBody().get("activePlanKey")).isEqualTo("academia_pro");
        assertThat(extractLimit(purchase.getBody(), "seats")).isEqualTo(10L);
        assertThat(extractLimit(purchase.getBody(), "clientes")).isEqualTo(300L);

        Map<?, ?> snapshot = (Map<?, ?>) purchase.getBody().get("priceSnapshot");
        assertThat(snapshot).isNotNull();
        assertThat(((Number) snapshot.get("finalPriceCents")).longValue()).isEqualTo(14990L);
    }

    @Test
    @DisplayName("[T1-F4-05] Invite creation and case-insensitive join syncs member permissions and /tenants/my")
    @SuppressWarnings("unchecked")
    void inviteCreationAndJoin_syncsMembersAndPermissions() {
        AuthSession owner = registerUser("f4invown");
        TenantOnboardingResult acad = onboardAcademia(owner.token(), "F4 Invite Gym", formatCnpj(nextValidCnpj()));

        ResponseEntity<Map> inviteResp = postMap("/api/v1/tenants/" + acad.tenantId() + "/invites", Map.of(
                "roleId", RoleInitializer.ROLE_EMPLOYEE_ID,
                "maxUses", 2,
                "expiresInHours", 24
        ), acad.freshToken(), acad.tenantId());
        assertThat(inviteResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String code = (String) inviteResp.getBody().get("code");

        AuthSession employee = registerUser("f4emp");
        ResponseEntity<Map> joinResp = postMap("/api/v1/onboarding/join", Map.of(
                "code", code.toLowerCase()
        ), employee.token(), null);
        assertThat(joinResp.getStatusCode()).isEqualTo(HttpStatus.OK);

        Map<?, ?> auth = (Map<?, ?>) joinResp.getBody().get("auth");
        String freshEmpToken = (String) auth.get("token");
        Map<String, Object> perms = (Map<String, Object>) auth.get("academiaPermissoes");
        assertThat(perms).containsKey(acad.tenantId());

        ResponseEntity<List> myTenants = getList("/api/v1/tenants/my", freshEmpToken, null);
        assertThat(myTenants.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(myTenants.getBody()).hasSize(1);

        ResponseEntity<Map> membersResp = getMap(
                "/api/v1/tenants/" + acad.tenantId() + "/members", acad.freshToken(), acad.tenantId());
        assertThat(membersResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        List<Map<String, Object>> members =
                (List<Map<String, Object>>) membersResp.getBody().get("content");
        assertThat(members).extracting(m -> m.get("id"))
                .contains(owner.userId(), employee.userId());
        assertThat(members).anyMatch(m -> Boolean.TRUE.equals(m.get("owner"))
                && owner.userId().equals(m.get("id")));
        assertThat(members).anyMatch(m -> employee.userId().equals(m.get("id"))
                && ((List<?>) m.get("roleIds")).contains(RoleInitializer.ROLE_EMPLOYEE_ID));

        ResponseEntity<Map> forbiddenMembersResp = getMap(
                "/api/v1/tenants/" + acad.tenantId() + "/members", freshEmpToken, acad.tenantId());
        assertThat(forbiddenMembersResp.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        ResponseEntity<List> clientsResp = getList("/api/v1/clientes", freshEmpToken, acad.tenantId());
        assertThat(clientsResp.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    @DisplayName("[T2-F4-01] Invalid @CNPJ rejected with 400 across /onboarding/academia, /tenants, /academias, and /auth/me/academia")
    void invalidCnpj_rejectedAcrossOnboardingTenantsAcademiasAndMinhaAcademia() {
        AuthSession owner = registerUser("f4cnpj");
        TenantOnboardingResult validAcad = onboardAcademia(owner.token(), "Valid CNPJ Gym", formatCnpj(nextValidCnpj()));

        String badCnpj = "12345678000100";

        assertProblemDetail(postMap("/api/v1/onboarding/academia", Map.of(
                "name", "Bad CNPJ Onboard",
                "documentNumber", badCnpj
        ), owner.token(), null), HttpStatus.BAD_REQUEST);

        assertProblemDetail(postMap("/api/v1/tenants", Map.of(
                "name", "Bad CNPJ Tenant",
                "type", "ACADEMIA",
                "documentNumber", badCnpj
        ), validAcad.freshToken(), validAcad.tenantId()), HttpStatus.BAD_REQUEST);

        assertProblemDetail(postMap("/api/v1/academias", Map.of(
                "ownerId", owner.userId(),
                "nomeFantasia", "Bad CNPJ Academia",
                "cnpj", badCnpj,
                "endereco", Map.of(
                        "rua", "Rua A",
                        "cidade", "Sao Paulo",
                        "estado", "SP",
                        "cep", "01000000"
                )
        ), validAcad.freshToken(), validAcad.tenantId()), HttpStatus.BAD_REQUEST);

        assertProblemDetail(putMap("/api/v1/auth/me/academia", Map.of(
                "nomeFantasia", "Bad CNPJ Self Update",
                "cnpj", "123"
        ), validAcad.freshToken(), validAcad.tenantId()), HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("[T2-F4-02] PERSONAL_AUTONOMO cannot add staff, create invites, or create sub-users via POST /users (422)")
    void personalAutonomo_cannotAddStaffOrAcceptInvites() {
        AuthSession owner = registerUser("f4persown");
        TenantOnboardingResult personal = onboardPersonal(owner.token(), "Personal Solo");
        AuthSession candidate = registerUser("f4cand");

        ResponseEntity<Map> addMemberTrial = postMap(
                "/api/v1/tenants/" + personal.tenantId() + "/members/" + candidate.userId(),
                Map.of(), personal.freshToken(), personal.tenantId());
        assertProblemDetail(addMemberTrial, HttpStatus.UNPROCESSABLE_ENTITY);

        ResponseEntity<Map> inviteResp = postMap(
                "/api/v1/tenants/" + personal.tenantId() + "/invites",
                Map.of("maxUses", 1), personal.freshToken(), personal.tenantId());
        assertProblemDetail(inviteResp, HttpStatus.UNPROCESSABLE_ENTITY);

        ResponseEntity<Map> subUserResp = postMap("/api/v1/users", Map.of(
                "userName", "perssub_" + uniqueSuffix(),
                "email", "perssub_" + uniqueSuffix() + "@proinsight-e2e.test",
                "password", DEFAULT_PASSWORD,
                "cpf", nextValidCpf(),
                "academiaRoles", Map.of(personal.tenantId(), List.of(RoleInitializer.ROLE_EVALUATOR_ID))
        ), personal.freshToken(), personal.tenantId());
        assertProblemDetail(subUserResp, HttpStatus.UNPROCESSABLE_ENTITY);

        // Purchase personal_starter and verify staff addition & invite creation remain blocked
        ResponseEntity<Map> buyStarter = postMap(
                "/api/v1/tenants/" + personal.tenantId() + "/purchase-plan",
                Map.of("planKey", "personal_starter"), personal.freshToken(), personal.tenantId());
        assertThat(buyStarter.getStatusCode()).isEqualTo(HttpStatus.OK);

        assertProblemDetail(postMap(
                "/api/v1/tenants/" + personal.tenantId() + "/invites",
                Map.of("maxUses", 1), personal.freshToken(), personal.tenantId()),
                HttpStatus.UNPROCESSABLE_ENTITY);
        assertProblemDetail(postMap(
                "/api/v1/tenants/" + personal.tenantId() + "/members/" + candidate.userId(),
                Map.of(), personal.freshToken(), personal.tenantId()),
                HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    @DisplayName("[T2-F4-03] Seat limit (5 on beta ACADEMIA) and nonexistent tenant validation enforced on /users, /members, and /onboarding/join")
    void seatLimitAndTenantExistence_enforcedAcrossUsersMembersAndInvites() {
        AuthSession owner = registerUser("f4seatown");
        TenantOnboardingResult acad = onboardAcademia(owner.token(), "F4 Seat Gym", formatCnpj(nextValidCnpj()));

        // Owner occupies seat 1; add 4 more members via POST /users (seats 2..5)
        for (int i = 2; i <= 5; i++) {
            ResponseEntity<Map> createStaff = postMap("/api/v1/users", Map.of(
                    "userName", "seat" + i + "_" + uniqueSuffix(),
                    "email", "seat" + i + "_" + uniqueSuffix() + "@proinsight-e2e.test",
                    "password", DEFAULT_PASSWORD,
                    "cpf", nextValidCpf(),
                    "academiaRoles", Map.of(acad.tenantId(), List.of(RoleInitializer.ROLE_EVALUATOR_ID))
            ), acad.freshToken(), acad.tenantId());
            assertThat(createStaff.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        }

        // 6th member via POST /users fails with 422
        assertProblemDetail(postMap("/api/v1/users", Map.of(
                "userName", "seat6_" + uniqueSuffix(),
                "email", "seat6_" + uniqueSuffix() + "@proinsight-e2e.test",
                "password", DEFAULT_PASSWORD,
                "cpf", nextValidCpf(),
                "academiaRoles", Map.of(acad.tenantId(), List.of(RoleInitializer.ROLE_EVALUATOR_ID))
        ), acad.freshToken(), acad.tenantId()), HttpStatus.UNPROCESSABLE_ENTITY);

        // 6th member via POST /tenants/{id}/members/{userId} fails with 422
        AuthSession extraUser = registerUser("f4extra");
        assertProblemDetail(postMap(
                "/api/v1/tenants/" + acad.tenantId() + "/members/" + extraUser.userId(),
                Map.of(), acad.freshToken(), acad.tenantId()), HttpStatus.UNPROCESSABLE_ENTITY);

        // 6th member via invite join fails with 422
        ResponseEntity<Map> inviteResp = postMap(
                "/api/v1/tenants/" + acad.tenantId() + "/invites",
                Map.of("maxUses", 2), acad.freshToken(), acad.tenantId());
        assertThat(inviteResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String code = (String) inviteResp.getBody().get("code");
        assertProblemDetail(postMap("/api/v1/onboarding/join", Map.of("code", code), extraUser.token(), null),
                HttpStatus.UNPROCESSABLE_ENTITY);

        // Nonexistent target tenant in POST /users: regular admin is blocked at @auth.hasAnyAcademiaAccess (403)
        ResponseEntity<Map> orphanUser = postMap("/api/v1/users", Map.of(
                "userName", "orphan_" + uniqueSuffix(),
                "email", "orphan_" + uniqueSuffix() + "@proinsight-e2e.test",
                "password", DEFAULT_PASSWORD,
                "cpf", nextValidCpf(),
                "academiaRoles", Map.of("nonexistent-tenant-id", List.of(RoleInitializer.ROLE_EVALUATOR_ID))
        ), acad.freshToken(), acad.tenantId());
        assertProblemDetail(orphanUser, HttpStatus.FORBIDDEN);

        // SUPER_ADMIN targeting nonexistent tenant must also be rejected (400/403/404 ProblemDetail, never 201)
        AuthSession superAdmin = createSuperAdminSession();
        ResponseEntity<Map> superOrphanUser = postMap("/api/v1/users", Map.of(
                "userName", "superorphan_" + uniqueSuffix(),
                "email", "superorphan_" + uniqueSuffix() + "@proinsight-e2e.test",
                "password", DEFAULT_PASSWORD,
                "cpf", nextValidCpf(),
                "academiaRoles", Map.of("nonexistent-tenant-id", List.of(RoleInitializer.ROLE_EVALUATOR_ID))
        ), superAdmin.token(), null);
        assertProblemDetailStatusIn(superOrphanUser,
                HttpStatus.BAD_REQUEST, HttpStatus.FORBIDDEN, HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("[T2-F4-04] Plan/TenantType incompatibility and TenantType transition guard enforce allowStaffSharing invariants")
    void planTenantTypeCompatibilityAndTypeTransitionGuard() {
        AuthSession personalOwner = registerUser("f4persplan");
        TenantOnboardingResult personal = onboardPersonal(personalOwner.token(), "Personal Plan Guard");

        // Personal cannot purchase ACADEMIA plan
        assertProblemDetail(postMap(
                "/api/v1/tenants/" + personal.tenantId() + "/purchase-plan",
                Map.of("planKey", "academia_pro"), personal.freshToken(), personal.tenantId()), HttpStatus.BAD_REQUEST);

        AuthSession acadOwner = registerUser("f4acadplan");
        TenantOnboardingResult acad = onboardAcademia(acadOwner.token(), "Acad Transition Gym", formatCnpj(nextValidCnpj()));

        // Purchase academia_pro then try switching TenantType to PERSONAL_AUTONOMO
        ResponseEntity<Map> buyAcad = postMap(
                "/api/v1/tenants/" + acad.tenantId() + "/purchase-plan",
                Map.of("planKey", "academia_pro"), acad.freshToken(), acad.tenantId());
        assertThat(buyAcad.getStatusCode()).isEqualTo(HttpStatus.OK);

        ResponseEntity<Map> badSwitch = putMap("/api/v1/tenants/" + acad.tenantId(), Map.of(
                "name", "Acad Transition Gym",
                "type", "PERSONAL_AUTONOMO"
        ), acad.freshToken(), acad.tenantId());
        assertProblemDetailStatusIn(badSwitch, HttpStatus.BAD_REQUEST, HttpStatus.UNPROCESSABLE_ENTITY);

        // An ACADEMIA on beta cannot switch TenantType to PERSONAL_AUTONOMO via /tenants/{id} or /auth/me/tenant
        AuthSession betaOwner = registerUser("f4betasw");
        TenantOnboardingResult betaAcad = onboardAcademia(betaOwner.token(), "Beta Switch Gym", formatCnpj(nextValidCnpj()));
        ResponseEntity<Map> betaSwitch = putMap("/api/v1/tenants/" + betaAcad.tenantId(), Map.of(
                "name", "Beta Switched Personal",
                "type", "PERSONAL_AUTONOMO"
        ), betaAcad.freshToken(), betaAcad.tenantId());
        assertProblemDetail(betaSwitch, HttpStatus.UNPROCESSABLE_ENTITY);

        ResponseEntity<Map> meSwitch = putMap("/api/v1/auth/me/tenant", Map.of(
                "name", "Beta Switched Personal",
                "type", "PERSONAL_AUTONOMO"
        ), betaAcad.freshToken(), betaAcad.tenantId());
        assertProblemDetail(meSwitch, HttpStatus.UNPROCESSABLE_ENTITY);

        ResponseEntity<Map> preserved = getMap("/api/v1/tenants/" + betaAcad.tenantId(),
                betaAcad.freshToken(), betaAcad.tenantId());
        assertThat(preserved.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(preserved.getBody().get("type")).isEqualTo("ACADEMIA");
        Map<?, ?> preservedSettings = (Map<?, ?>) preserved.getBody().get("settings");
        assertThat(preservedSettings.get("allowStaffSharing")).isEqualTo(true);
    }

    @Test
    @DisplayName("[T2-F4-05] Invite abuse & revocation: SUPER_ADMIN role blocked, expired/revoked/exhausted/re-join -> 422, unknown -> 404")
    void inviteAbuseAndRevocationLifecycle() {
        ensureSuperAdminRole();
        AuthSession owner = registerUser("f4abuse");
        TenantOnboardingResult acad = onboardAcademia(owner.token(), "F4 Abuse Gym", formatCnpj(nextValidCnpj()));

        assertProblemDetail(postMap("/api/v1/tenants/" + acad.tenantId() + "/invites", Map.of(
                "roleId", SUPER_ADMIN_ROLE_ID
        ), acad.freshToken(), acad.tenantId()), HttpStatus.BAD_REQUEST);

        // Single-use invite exhausted after first join
        ResponseEntity<Map> inv1 = postMap("/api/v1/tenants/" + acad.tenantId() + "/invites", Map.of(
                "roleId", RoleInitializer.ROLE_EVALUATOR_ID,
                "maxUses", 1
        ), acad.freshToken(), acad.tenantId());
        assertThat(inv1.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String code1 = (String) inv1.getBody().get("code");

        AuthSession u1 = registerUser("f4u1");
        assertThat(postMap("/api/v1/onboarding/join", Map.of("code", code1), u1.token(), null).getStatusCode())
                .isEqualTo(HttpStatus.OK);

        // Owner already a member cannot re-join
        AuthSession u2 = registerUser("f4u2");
        assertProblemDetail(postMap("/api/v1/onboarding/join", Map.of("code", code1), u2.token(), null),
                HttpStatus.UNPROCESSABLE_ENTITY);

        // Revoked invite rejected
        ResponseEntity<Map> inv2 = postMap("/api/v1/tenants/" + acad.tenantId() + "/invites", Map.of(
                "maxUses", 5
        ), acad.freshToken(), acad.tenantId());
        String inv2Id = (String) inv2.getBody().get("id");
        String code2 = (String) inv2.getBody().get("code");
        assertThat(deleteVoid("/api/v1/tenants/" + acad.tenantId() + "/invites/" + inv2Id,
                acad.freshToken(), acad.tenantId()).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertProblemDetail(postMap("/api/v1/onboarding/join", Map.of("code", code2), u2.token(), null),
                HttpStatus.UNPROCESSABLE_ENTITY);

        // Expired invite rejected
        TenantInviteDocument expired = new TenantInviteDocument();
        expired.setCode("EXP99887");
        expired.setTenantId(acad.tenantId());
        expired.setTenantName("F4 Abuse Gym");
        expired.setRoleId(RoleInitializer.ROLE_EVALUATOR_ID);
        expired.setMaxUses(3);
        expired.setUsedCount(0);
        expired.setActive(true);
        expired.setExpiresAt(Instant.now().minusSeconds(300));
        tenantInviteRepository.save(expired);
        assertProblemDetail(postMap("/api/v1/onboarding/join", Map.of("code", "EXP99887"), u2.token(), null),
                HttpStatus.UNPROCESSABLE_ENTITY);

        // Owner trying to join their own active invite fails with 422
        ResponseEntity<Map> inv3 = postMap("/api/v1/tenants/" + acad.tenantId() + "/invites", Map.of(
                "maxUses", 2
        ), acad.freshToken(), acad.tenantId());
        String code3 = (String) inv3.getBody().get("code");
        assertProblemDetail(postMap("/api/v1/onboarding/join", Map.of("code", code3), acad.freshToken(), null),
                HttpStatus.UNPROCESSABLE_ENTITY);

        // Unknown invite code -> 404
        assertProblemDetail(postMap("/api/v1/onboarding/join", Map.of("code", "NOPE0000"), u2.token(), null),
                HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("[T2-F4-06] Member removal and tenant deletion clean up access, user tenantIds/academiaRoles, cache, and invites")
    @SuppressWarnings("unchecked")
    void memberRemovalAndTenantDeletion_cleansUpAccessUserReferencesAndInvites() {
        AuthSession owner = registerUser("f4delown");
        TenantOnboardingResult acad = onboardAcademia(owner.token(), "F4 Cleanup Gym", formatCnpj(nextValidCnpj()));

        ResponseEntity<Map> inv = postMap("/api/v1/tenants/" + acad.tenantId() + "/invites", Map.of(
                "roleId", RoleInitializer.ROLE_EVALUATOR_ID,
                "maxUses", 3
        ), acad.freshToken(), acad.tenantId());
        String code = (String) inv.getBody().get("code");

        AuthSession member = registerUser("f4delmem");
        ResponseEntity<Map> join = postMap("/api/v1/onboarding/join", Map.of("code", code), member.token(), null);
        assertThat(join.getStatusCode()).isEqualTo(HttpStatus.OK);
        String memberToken = (String) ((Map<?, ?>) join.getBody().get("auth")).get("token");

        // Warm permission cache and verify access
        assertThat(getList("/api/v1/clientes", memberToken, acad.tenantId()).getStatusCode()).isEqualTo(HttpStatus.OK);

        // Remove member -> immediate 403 even with existing JWT
        ResponseEntity<Map> removeResp = deleteMap(
                "/api/v1/tenants/" + acad.tenantId() + "/members/" + member.userId(),
                acad.freshToken(), acad.tenantId());
        assertThat(removeResp.getStatusCode()).isEqualTo(HttpStatus.OK);

        assertProblemDetail(getMap("/api/v1/clientes", memberToken, acad.tenantId()), HttpStatus.FORBIDDEN);
        assertThat(getList("/api/v1/tenants/my", memberToken, null).getBody()).isEmpty();

        // Super Admin deletes tenant -> owner's /auth/me & /tenants/my cleaned and remaining invite unusable
        AuthSession superAdmin = createSuperAdminSession();
        ResponseEntity<Void> delTenant = deleteVoid("/api/v1/tenants/" + acad.tenantId(), superAdmin.token(), null);
        assertThat(delTenant.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        ResponseEntity<Map> ownerMe = getMap("/api/v1/auth/me", acad.freshToken(), null);
        assertThat(ownerMe.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat((List<String>) ownerMe.getBody().get("academiaIds")).doesNotContain(acad.tenantId());
        assertThat(getList("/api/v1/tenants/my", acad.freshToken(), null).getBody()).isEmpty();

        AuthSession lateJoiner = registerUser("f4late");
        ResponseEntity<Map> lateJoinResp = postMap("/api/v1/onboarding/join", Map.of("code", code), lateJoiner.token(), null);
        assertProblemDetailStatusIn(lateJoinResp, HttpStatus.NOT_FOUND, HttpStatus.UNPROCESSABLE_ENTITY);
    }
}
