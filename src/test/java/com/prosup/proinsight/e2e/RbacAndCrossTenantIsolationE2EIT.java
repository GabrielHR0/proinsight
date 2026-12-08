package com.prosup.proinsight.e2e;

import com.prosup.proinsight.bootstrap.RoleInitializer;
import com.prosup.proinsight.domain.enums.Permissao;
import com.prosup.proinsight.infrastructure.persistence.document.RoleDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantDocument;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("e2e")
class RbacAndCrossTenantIsolationE2EIT extends E2ETestBase {

    @Test
    @DisplayName("[T1-F5-01] SUPER_ADMIN escalation (both built-in and custom Permissao.SUPER_ADMIN roles) blocked on POST /users and POST /tenants/{id}/invites")
    void superAdminRoleEscalation_blockedOnUserCreationAndInvite() {
        ensureSuperAdminRole();
        String customSuperRoleId = "custom_sa_role_" + uniqueSuffix();
        roleRepository.save(new RoleDocument(
                customSuperRoleId,
                "Custom Super Role",
                "Role holding SUPER_ADMIN permission",
                Set.of(Permissao.SUPER_ADMIN, Permissao.CLIENTES_LER)
        ));

        AuthSession owner = registerUser("f5esc");
        TenantOnboardingResult acad = onboardAcademia(owner.token(), "F5 Escalation Gym", formatCnpj(nextValidCnpj()));

        try {
            assertProblemDetail(postMap("/api/v1/users", Map.of(
                    "userName", "esc_" + uniqueSuffix(),
                    "email", "esc_" + uniqueSuffix() + "@proinsight-e2e.test",
                    "password", DEFAULT_PASSWORD,
                    "cpf", nextValidCpf(),
                    "academiaRoles", Map.of(acad.tenantId(), List.of(SUPER_ADMIN_ROLE_ID))
            ), acad.freshToken(), acad.tenantId()), HttpStatus.BAD_REQUEST);

            assertProblemDetail(postMap("/api/v1/users", Map.of(
                    "userName", "esccust_" + uniqueSuffix(),
                    "email", "esccust_" + uniqueSuffix() + "@proinsight-e2e.test",
                    "password", DEFAULT_PASSWORD,
                    "cpf", nextValidCpf(),
                    "academiaRoles", Map.of(acad.tenantId(), List.of(customSuperRoleId))
            ), acad.freshToken(), acad.tenantId()), HttpStatus.BAD_REQUEST);

            assertProblemDetail(postMap("/api/v1/tenants/" + acad.tenantId() + "/invites", Map.of(
                    "roleId", SUPER_ADMIN_ROLE_ID,
                    "maxUses", 1
            ), acad.freshToken(), acad.tenantId()), HttpStatus.BAD_REQUEST);

            assertProblemDetail(postMap("/api/v1/tenants/" + acad.tenantId() + "/invites", Map.of(
                    "roleId", customSuperRoleId,
                    "maxUses", 1
            ), acad.freshToken(), acad.tenantId()), HttpStatus.BAD_REQUEST);
        } finally {
            roleRepository.deleteById(customSuperRoleId);
        }
    }

    @Test
    @DisplayName("[T1-F5-02] Cross-tenant X-Academia-Id mismatch blocks reusing Tenant A admin authorities against Tenant B")
    void crossTenantHeaderMismatch_blocksReusingAdminAuthoritiesFromTenantAOnTenantB() {
        AuthSession ownerA = registerUser("f5ownA");
        TenantOnboardingResult acadA = onboardAcademia(ownerA.token(), "F5 Gym A", formatCnpj(nextValidCnpj()));

        AuthSession ownerB = registerUser("f5ownB");
        TenantOnboardingResult acadB = onboardAcademia(ownerB.token(), "F5 Gym B", formatCnpj(nextValidCnpj()));

        // Join ownerA as evaluator in B (so ownerA has membership in both A and B, admin only in A)
        ResponseEntity<Map> invB = postMap("/api/v1/tenants/" + acadB.tenantId() + "/invites", Map.of(
                "roleId", RoleInitializer.ROLE_EVALUATOR_ID,
                "maxUses", 1
        ), acadB.freshToken(), acadB.tenantId());
        String codeB = (String) invB.getBody().get("code");
        ResponseEntity<Map> joinB = postMap("/api/v1/onboarding/join", Map.of("code", codeB), acadA.freshToken(), null);
        assertThat(joinB.getStatusCode()).isEqualTo(HttpStatus.OK);
        String dualUserToken = (String) ((Map<?, ?>) joinB.getBody().get("auth")).get("token");

        // Attempt to use X-Academia-Id: A (admin authorities) to mutate/query Tenant B
        assertProblemDetail(postMap("/api/v1/clientes", Map.of(
                "fullName", "Cross Tenant Client",
                "email", "ct_" + uniqueSuffix() + "@proinsight-e2e.test",
                "phone", "11999990000",
                "cpf", nextValidCpf(),
                "dataNascimento", "1990-01-01",
                "sexo", "MASCULINO",
                "academiaId", acadB.tenantId(),
                "avaliadorId", ownerB.userId()
        ), dualUserToken, acadA.tenantId()), HttpStatus.FORBIDDEN);

        assertProblemDetail(getMap("/api/v1/clientes/por-academia/" + acadB.tenantId(),
                dualUserToken, acadA.tenantId()), HttpStatus.FORBIDDEN);

        assertProblemDetail(putMap("/api/v1/tenants/" + acadB.tenantId(), Map.of(
                "name", "Hijacked B"
        ), dualUserToken, acadA.tenantId()), HttpStatus.FORBIDDEN);

        assertProblemDetail(postMap("/api/v1/users", Map.of(
                "userName", "ctuser_" + uniqueSuffix(),
                "email", "ctuser_" + uniqueSuffix() + "@proinsight-e2e.test",
                "password", DEFAULT_PASSWORD,
                "cpf", nextValidCpf(),
                "academiaRoles", Map.of(acadB.tenantId(), List.of(RoleInitializer.ROLE_EVALUATOR_ID))
        ), dualUserToken, acadA.tenantId()), HttpStatus.FORBIDDEN);
    }

    @Test
    @DisplayName("[T1-F5-03] Foreign avaliadorId belonging only to Tenant B is rejected on client & evaluation creation in Tenant A")
    void foreignAvaliadorId_rejectedOnClientAndEvaluationCreation() {
        AuthSession ownerA = registerUser("f5avalA");
        TenantOnboardingResult acadA = onboardAcademia(ownerA.token(), "F5 Aval Gym A", formatCnpj(nextValidCnpj()));

        AuthSession ownerB = registerUser("f5avalB");
        onboardAcademia(ownerB.token(), "F5 Aval Gym B", formatCnpj(nextValidCnpj()));

        // Client creation in A referencing ownerB as avaliadorId must be rejected
        ResponseEntity<Map> badClient = postMap("/api/v1/clientes", Map.of(
                "fullName", "Foreign Eval Client",
                "email", "fe_" + uniqueSuffix() + "@proinsight-e2e.test",
                "phone", "11999990000",
                "cpf", nextValidCpf(),
                "dataNascimento", "1991-01-01",
                "sexo", "MASCULINO",
                "academiaId", acadA.tenantId(),
                "avaliadorId", ownerB.userId()
        ), acadA.freshToken(), acadA.tenantId());
        assertProblemDetailStatusIn(badClient,
                HttpStatus.BAD_REQUEST, HttpStatus.FORBIDDEN, HttpStatus.UNPROCESSABLE_ENTITY);

        // Valid client in A, then evaluation referencing foreign ownerB as avaliador_id must be rejected
        String validClientId = createClient(acadA.freshToken(), acadA.tenantId(), ownerA.userId(),
                "Legit Client A", nextValidCpf(), "1991-01-01", "MASCULINO");
        ResponseEntity<Map> badEval = postMap("/api/v1/avaliacoes/imc", Map.of(
                "cliente_id", validClientId,
                "protocolo_id", "protocolo_imc_oms",
                "avaliador_id", ownerB.userId(),
                "peso_gramas", 75000,
                "altura_cm", 175
        ), acadA.freshToken(), acadA.tenantId());
        assertProblemDetailStatusIn(badEval,
                HttpStatus.BAD_REQUEST, HttpStatus.FORBIDDEN, HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    @DisplayName("[T1-F5-04] Missing X-Academia-Id fails closed (403 ProblemDetail) on all scoped client & evaluation endpoints")
    void missingXAcademiaIdHeader_failsClosedAcrossAllScopedBusinessEndpoints() {
        AuthSession owner = registerUser("f5nohdr");
        TenantOnboardingResult acad = onboardAcademia(owner.token(), "F5 Scoped Gym", formatCnpj(nextValidCnpj()));
        String clientId = createClient(acad.freshToken(), acad.tenantId(), owner.userId(),
                "Scoped Client", nextValidCpf(), "1990-05-05", "FEMININO");

        assertProblemDetail(getMap("/api/v1/clientes", acad.freshToken(), null), HttpStatus.FORBIDDEN);
        assertProblemDetail(getMap("/api/v1/clientes/" + clientId, acad.freshToken(), null), HttpStatus.FORBIDDEN);
        assertProblemDetail(getMap("/api/v1/clientes/por-avaliador/" + owner.userId(), acad.freshToken(), null), HttpStatus.FORBIDDEN);
        assertProblemDetail(getMap("/api/v1/clientes/" + clientId + "/avaliacoes", acad.freshToken(), null), HttpStatus.FORBIDDEN);
        assertProblemDetail(getMap("/api/v1/avaliacoes/protocolo_vo2max_cooper/dados-pre-avaliacao/" + clientId,
                acad.freshToken(), null), HttpStatus.FORBIDDEN);
    }

    @Test
    @DisplayName("[T1-F5-05] Role permission boundaries: evaluator vs employee vs admin inside same academia")
    void roleBoundaries_evaluatorVsEmployeeVsAdminInAcademia() {
        AuthSession owner = registerUser("f5roles");
        TenantOnboardingResult acad = onboardAcademia(owner.token(), "F5 Roles Gym", formatCnpj(nextValidCnpj()));

        String evalId = createUserWithRoleInTenant("f5ev", acad.tenantId(), RoleInitializer.ROLE_EVALUATOR_ID);
        String evalEmail = userRepository.findById(evalId).orElseThrow().getEmail();
        AuthSession evalSession = loginAs(evalEmail, DEFAULT_PASSWORD);

        String empId = createUserWithRoleInTenant("f5em", acad.tenantId(), RoleInitializer.ROLE_EMPLOYEE_ID);
        String empEmail = userRepository.findById(empId).orElseThrow().getEmail();
        AuthSession empSession = loginAs(empEmail, DEFAULT_PASSWORD);

        // Evaluator cannot create or update client
        String clientCpf = nextValidCpf();
        assertProblemDetail(postMap("/api/v1/clientes", Map.of(
                "fullName", "Eval Blocked",
                "email", "evb_" + uniqueSuffix() + "@proinsight-e2e.test",
                "phone", "11999990000",
                "cpf", clientCpf,
                "dataNascimento", "1990-01-01",
                "sexo", "MASCULINO",
                "academiaId", acad.tenantId(),
                "avaliadorId", evalId
        ), evalSession.token(), acad.tenantId()), HttpStatus.FORBIDDEN);

        // Employee CAN create client, CANNOT create users or invites
        String clientId = createClient(empSession.token(), acad.tenantId(), evalId,
                "Employee Created Client", clientCpf, "1990-01-01", "MASCULINO");
        assertProblemDetail(postMap("/api/v1/users", Map.of(
                "userName", "empblk_" + uniqueSuffix(),
                "email", "empblk_" + uniqueSuffix() + "@proinsight-e2e.test",
                "password", DEFAULT_PASSWORD,
                "cpf", nextValidCpf(),
                "academiaRoles", Map.of(acad.tenantId(), List.of(RoleInitializer.ROLE_EVALUATOR_ID))
        ), empSession.token(), acad.tenantId()), HttpStatus.FORBIDDEN);
        assertProblemDetail(postMap("/api/v1/tenants/" + acad.tenantId() + "/invites", Map.of(
                "maxUses", 1
        ), empSession.token(), acad.tenantId()), HttpStatus.FORBIDDEN);

        // Evaluator cannot update client, CAN list clients and create IMC evaluation
        assertProblemDetail(putMap("/api/v1/clientes/" + clientId, Map.of(
                "fullName", "Updated Name",
                "email", "upd_" + uniqueSuffix() + "@proinsight-e2e.test",
                "phone", "11999990000",
                "cpf", clientCpf,
                "dataNascimento", "1990-01-01",
                "sexo", "MASCULINO",
                "academiaId", acad.tenantId(),
                "avaliadorId", evalId
        ), evalSession.token(), acad.tenantId()), HttpStatus.FORBIDDEN);

        assertThat(getList("/api/v1/clientes", evalSession.token(), acad.tenantId()).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        ResponseEntity<Map> imcResp = postMap("/api/v1/avaliacoes/imc", Map.of(
                "cliente_id", clientId,
                "protocolo_id", "protocolo_imc_oms",
                "avaliador_id", evalId,
                "peso_gramas", 72000,
                "altura_cm", 178
        ), evalSession.token(), acad.tenantId());
        assertThat(imcResp.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    @DisplayName("[T1-F5-06] /sys-mgmt/v1 endpoints enforce 401 unauthenticated, 404 authenticated non-super-admin, 200 SUPER_ADMIN")
    void sysMgmtEndpoints_unauthenticated401VsRegularAdmin404VsSuperAdmin200() {
        assertProblemDetail(getMap("/api/v1/sys-mgmt/v1/tenants", null, null), HttpStatus.UNAUTHORIZED);
        assertProblemDetail(getMap("/api/v1/sys-mgmt/v1/plans", null, null), HttpStatus.UNAUTHORIZED);

        AuthSession regular = registerUser("f5sysreg");
        TenantOnboardingResult acad = onboardAcademia(regular.token(), "F5 Sys Reg", formatCnpj(nextValidCnpj()));
        assertProblemDetail(getMap("/api/v1/sys-mgmt/v1/tenants", acad.freshToken(), acad.tenantId()), HttpStatus.NOT_FOUND);
        assertProblemDetail(getMap("/api/v1/sys-mgmt/v1/plans", acad.freshToken(), acad.tenantId()), HttpStatus.NOT_FOUND);

        AuthSession superAdmin = createSuperAdminSession();
        assertThat(getString("/api/v1/sys-mgmt/v1/tenants", superAdmin.token(), null).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(getMap("/api/v1/sys-mgmt/v1/plans", superAdmin.token(), null).getStatusCode())
                .isEqualTo(HttpStatus.OK);
    }

    @Test
    @DisplayName("[T2-F5-01] allowStaffSharing=true vs false governs evaluator cross-access across client, pre-evaluation, and history")
    void allowStaffSharingFalseVsTrue_governsEvaluatorCrossReadAcrossClientPreEvalAndHistory() {
        AuthSession owner = registerUser("f5share");
        TenantOnboardingResult acad = onboardAcademia(owner.token(), "F5 Sharing Gym", formatCnpj(nextValidCnpj()));

        String eval1Id = createUserWithRoleInTenant("f5e1", acad.tenantId(), RoleInitializer.ROLE_EVALUATOR_ID);
        String eval2Id = createUserWithRoleInTenant("f5e2", acad.tenantId(), RoleInitializer.ROLE_EVALUATOR_ID);
        AuthSession eval1 = loginAs(userRepository.findById(eval1Id).orElseThrow().getEmail(), DEFAULT_PASSWORD);
        AuthSession eval2 = loginAs(userRepository.findById(eval2Id).orElseThrow().getEmail(), DEFAULT_PASSWORD);

        String c1Id = createClient(acad.freshToken(), acad.tenantId(), eval1Id,
                "Eval1 Client", nextValidCpf(), "1990-01-01", "MASCULINO");
        assertThat(postMap("/api/v1/avaliacoes/imc", Map.of(
                "cliente_id", c1Id,
                "protocolo_id", "protocolo_imc_oms",
                "avaliador_id", eval1Id,
                "peso_gramas", 75000,
                "altura_cm", 175
        ), eval1.token(), acad.tenantId()).getStatusCode()).isEqualTo(HttpStatus.OK);

        // With allowStaffSharing=true (ACADEMIA default), Evaluator 2 CAN read Eval 1's client, pre-eval, and history
        assertThat(getMap("/api/v1/clientes/" + c1Id, eval2.token(), acad.tenantId()).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(getList("/api/v1/clientes/por-academia/" + acad.tenantId(), eval2.token(), acad.tenantId()).getBody())
                .hasSize(1);
        assertThat(getList("/api/v1/clientes/" + c1Id + "/avaliacoes", eval2.token(), acad.tenantId()).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(getMap("/api/v1/avaliacoes/protocolo_vo2max_cooper/dados-pre-avaliacao/" + c1Id,
                eval2.token(), acad.tenantId()).getStatusCode()).isEqualTo(HttpStatus.OK);

        // Disable allowStaffSharing on tenant
        TenantDocument tenantDoc = tenantRepository.findById(acad.tenantId()).orElseThrow();
        tenantDoc.getSettings().setAllowStaffSharing(false);
        tenantRepository.save(tenantDoc);

        // Evaluator 2 is now isolated from Eval 1's client across all read and evaluation endpoints
        assertProblemDetailStatusIn(getMap("/api/v1/clientes/" + c1Id, eval2.token(), acad.tenantId()),
                HttpStatus.FORBIDDEN, HttpStatus.NOT_FOUND);
        assertProblemDetailStatusIn(getMap("/api/v1/clientes/por-avaliador/" + eval1Id, eval2.token(), acad.tenantId()),
                HttpStatus.FORBIDDEN, HttpStatus.NOT_FOUND);
        assertProblemDetailStatusIn(getMap("/api/v1/clientes/" + c1Id + "/avaliacoes", eval2.token(), acad.tenantId()),
                HttpStatus.FORBIDDEN, HttpStatus.NOT_FOUND);
        assertProblemDetailStatusIn(getMap("/api/v1/avaliacoes/protocolo_vo2max_cooper/dados-pre-avaliacao/" + c1Id,
                eval2.token(), acad.tenantId()), HttpStatus.FORBIDDEN, HttpStatus.NOT_FOUND);
        assertProblemDetail(postMap("/api/v1/avaliacoes/imc", Map.of(
                "cliente_id", c1Id,
                "protocolo_id", "protocolo_imc_oms",
                "avaliador_id", eval2Id,
                "peso_gramas", 75000,
                "altura_cm", 175
        ), eval2.token(), acad.tenantId()), HttpStatus.FORBIDDEN);
        assertThat(getList("/api/v1/clientes", eval2.token(), acad.tenantId()).getBody()).isEmpty();
        ResponseEntity<List> byAcademiaEval2 = getList(
                "/api/v1/clientes/por-academia/" + acad.tenantId(), eval2.token(), acad.tenantId());
        assertThat(byAcademiaEval2.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(byAcademiaEval2.getBody()).isEmpty();

        // Admin still retains visibility over all clients in the tenant
        assertThat(getMap("/api/v1/clientes/" + c1Id, acad.freshToken(), acad.tenantId()).getStatusCode())
                .isEqualTo(HttpStatus.OK);
    }

    @Test
    @DisplayName("[T2-F5-02] Cross-tenant IDOR blocked across client read/update, IMC, VO2Max, pre-evaluation, and history")
    void crossTenantIdor_blockedAcrossClientPreEvaluationEvaluationAndHistory() {
        AuthSession ownerA = registerUser("f5idorA");
        TenantOnboardingResult acadA = onboardAcademia(ownerA.token(), "F5 IDOR A", formatCnpj(nextValidCnpj()));
        String clientA = createClient(acadA.freshToken(), acadA.tenantId(), ownerA.userId(),
                "Victim Client A", nextValidCpf(), "1989-06-15", "MASCULINO");
        assertThat(postMap("/api/v1/avaliacoes/imc", Map.of(
                "cliente_id", clientA,
                "protocolo_id", "protocolo_imc_oms",
                "avaliador_id", ownerA.userId(),
                "peso_gramas", 80000,
                "altura_cm", 180
        ), acadA.freshToken(), acadA.tenantId()).getStatusCode()).isEqualTo(HttpStatus.OK);

        AuthSession ownerB = registerUser("f5idorB");
        TenantOnboardingResult acadB = onboardAcademia(ownerB.token(), "F5 IDOR B", formatCnpj(nextValidCnpj()));

        assertProblemDetailStatusIn(getMap("/api/v1/clientes/" + clientA, acadB.freshToken(), acadB.tenantId()),
                HttpStatus.FORBIDDEN, HttpStatus.NOT_FOUND);
        assertProblemDetailStatusIn(putMap("/api/v1/clientes/" + clientA, Map.of(
                "fullName", "Tampered",
                "email", "tamp_" + uniqueSuffix() + "@proinsight-e2e.test",
                "phone", "11999990000",
                "cpf", nextValidCpf(),
                "dataNascimento", "1989-06-15",
                "sexo", "MASCULINO",
                "academiaId", acadB.tenantId(),
                "avaliadorId", ownerB.userId()
        ), acadB.freshToken(), acadB.tenantId()), HttpStatus.FORBIDDEN, HttpStatus.NOT_FOUND);
        assertProblemDetailStatusIn(postMap("/api/v1/avaliacoes/imc", Map.of(
                "cliente_id", clientA,
                "protocolo_id", "protocolo_imc_oms",
                "avaliador_id", ownerB.userId(),
                "peso_gramas", 70000,
                "altura_cm", 170
        ), acadB.freshToken(), acadB.tenantId()), HttpStatus.FORBIDDEN, HttpStatus.NOT_FOUND);
        assertProblemDetailStatusIn(postMap("/api/v1/avaliacoes/vo2max", Map.of(
                "cliente_id", clientA,
                "protocolo_id", "protocolo_vo2max_cooper",
                "avaliador_id", ownerB.userId(),
                "resultado", 2400.0
        ), acadB.freshToken(), acadB.tenantId()), HttpStatus.FORBIDDEN, HttpStatus.NOT_FOUND);
        assertProblemDetailStatusIn(postMap("/api/v1/avaliacoes/funcional", Map.of(
                "cliente_id", clientA,
                "protocolo_id", "protocolo_avaliacao_funcional_idoso",
                "avaliador_id", ownerB.userId(),
                "testes", List.of(Map.of("teste", "SENTAR_LEVANTAR_30S", "valor", 12.0))
        ), acadB.freshToken(), acadB.tenantId()), HttpStatus.FORBIDDEN, HttpStatus.NOT_FOUND);
        assertProblemDetailStatusIn(getMap("/api/v1/avaliacoes/protocolo_vo2max_cooper/dados-pre-avaliacao/" + clientA,
                acadB.freshToken(), acadB.tenantId()), HttpStatus.FORBIDDEN, HttpStatus.NOT_FOUND);
        assertProblemDetailStatusIn(getMap("/api/v1/clientes/" + clientA + "/avaliacoes",
                acadB.freshToken(), acadB.tenantId()), HttpStatus.FORBIDDEN, HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("[T2-F5-03] Moving client between tenants via PUT /clientes/{id} is blocked (403) even for dual-tenant admin")
    void clientMoveBetweenTenants_blockedEvenForDualAdmin() {
        AuthSession dual = registerUser("f5dual");
        TenantOnboardingResult acadA = onboardAcademia(dual.token(), "Dual Gym A", formatCnpj(nextValidCnpj()));
        TenantOnboardingResult acadB = onboardAcademia(acadA.freshToken(), "Dual Gym B", formatCnpj(nextValidCnpj()));

        String clientCpf = nextValidCpf();
        String clientA = createClient(acadB.freshToken(), acadA.tenantId(), dual.userId(),
                "Bound Client A", clientCpf, "1992-01-01", "FEMININO");

        assertProblemDetail(putMap("/api/v1/clientes/" + clientA, Map.of(
                "fullName", "Bound Client A",
                "email", "moved_" + uniqueSuffix() + "@proinsight-e2e.test",
                "phone", "11999990000",
                "cpf", clientCpf,
                "dataNascimento", "1992-01-01",
                "sexo", "FEMININO",
                "academiaId", acadB.tenantId(),
                "avaliadorId", dual.userId()
        ), acadB.freshToken(), acadA.tenantId()), HttpStatus.FORBIDDEN);

        ResponseEntity<Map> verifyA = getMap("/api/v1/clientes/" + clientA, acadB.freshToken(), acadA.tenantId());
        assertThat(verifyA.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(verifyA.getBody().get("academiaId")).isEqualTo(acadA.tenantId());
    }

    @Test
    @DisplayName("[T2-F5-04] /auth/me/tenant and /auth/me/academia enforce X-Academia-Id scoping and ACADEMIAS_* permissions")
    void meTenantAndMeAcademia_enforceTenantScopingAndPermissions() {
        AuthSession owner = registerUser("f5meown");
        TenantOnboardingResult acad = onboardAcademia(owner.token(), "F5 Me Gym", formatCnpj(nextValidCnpj()));

        String evalId = createUserWithRoleInTenant("f5meev", acad.tenantId(), RoleInitializer.ROLE_EVALUATOR_ID);
        AuthSession evalSession = loginAs(userRepository.findById(evalId).orElseThrow().getEmail(), DEFAULT_PASSWORD);

        // Evaluator lacks ACADEMIAS_ATUALIZAR / ACADEMIAS_LER on tenant mutation
        ResponseEntity<Map> evalPutTenant = putMap("/api/v1/auth/me/tenant", Map.of(
                "name", "Unauthorized Rename"
        ), evalSession.token(), acad.tenantId());
        assertProblemDetailStatusIn(evalPutTenant, HttpStatus.FORBIDDEN, HttpStatus.NOT_FOUND);

        ResponseEntity<Map> evalPutAcad = putMap("/api/v1/auth/me/academia", Map.of(
                "nomeFantasia", "Unauthorized Rename"
        ), evalSession.token(), acad.tenantId());
        assertProblemDetailStatusIn(evalPutAcad, HttpStatus.FORBIDDEN, HttpStatus.NOT_FOUND);

        // Owner with X-Academia-Id succeeds on both /auth/me/tenant and /auth/me/academia
        ResponseEntity<Map> ownerGetTenant = getMap("/api/v1/auth/me/tenant", acad.freshToken(), acad.tenantId());
        assertThat(ownerGetTenant.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(ownerGetTenant.getBody().get("id")).isEqualTo(acad.tenantId());

        ResponseEntity<Map> ownerGetAcad = getMap("/api/v1/auth/me/academia", acad.freshToken(), acad.tenantId());
        assertThat(ownerGetAcad.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(ownerGetAcad.getBody().get("id")).isEqualTo(acad.tenantId());

        // Dual-academia owner: /auth/me/tenant and /auth/me/academia must respect X-Academia-Id (not findFirstByOwnerId)
        TenantOnboardingResult acadB = onboardAcademia(acad.freshToken(), "F5 Me Gym B", formatCnpj(nextValidCnpj()));
        ResponseEntity<Map> getTenantB = getMap("/api/v1/auth/me/tenant", acadB.freshToken(), acadB.tenantId());
        assertThat(getTenantB.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(getTenantB.getBody().get("id")).isEqualTo(acadB.tenantId());

        ResponseEntity<Map> getAcadB = getMap("/api/v1/auth/me/academia", acadB.freshToken(), acadB.tenantId());
        assertThat(getAcadB.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(getAcadB.getBody().get("id")).isEqualTo(acadB.tenantId());

        ResponseEntity<Map> getTenantA = getMap("/api/v1/auth/me/tenant", acadB.freshToken(), acad.tenantId());
        assertThat(getTenantA.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(getTenantA.getBody().get("id")).isEqualTo(acad.tenantId());

        ResponseEntity<Map> getAcadA = getMap("/api/v1/auth/me/academia", acadB.freshToken(), acad.tenantId());
        assertThat(getAcadA.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(getAcadA.getBody().get("id")).isEqualTo(acad.tenantId());
    }

    @Test
    @DisplayName("[T2-F5-05] Unauthenticated /prices/{priceId}/calculate?tenantId=... does not leak tenant purchase history oracle")
    void planPriceCalculate_unauthenticatedTenantId_doesNotLeakFirstPurchaseOracle() {
        AuthSession owner = registerUser("f5oracle");
        TenantOnboardingResult personal = onboardPersonal(owner.token(), "Oracle Personal");

        // Purchase personal_pro so personal now has a priceSnapshot (isFirstPurchase = false)
        ResponseEntity<Map> buy = postMap("/api/v1/tenants/" + personal.tenantId() + "/purchase-plan", Map.of(
                "planKey", "personal_pro",
                "priceId", "price_personal_pro_mensal"
        ), personal.freshToken(), personal.tenantId());
        assertThat(buy.getStatusCode()).isEqualTo(HttpStatus.OK);

        // Unauthenticated query with tenantId must either reject (401) OR never leak differing discounts vs nonexistent tenant
        ResponseEntity<Map> anonReal = postMap(
                "/api/v1/prices/price_personal_pro_mensal/calculate?tenantId=" + personal.tenantId(),
                Map.of(), null, null);
        ResponseEntity<Map> anonFake = postMap(
                "/api/v1/prices/price_personal_pro_mensal/calculate?tenantId=nonexistent-tenant-id",
                Map.of(), null, null);

        if (anonReal.getStatusCode().is2xxSuccessful()) {
            assertThat(anonFake.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(anonReal.getBody().get("finalPriceCents"))
                    .as("Unauthenticated price calculation must not leak tenant purchase history")
                    .isEqualTo(anonFake.getBody().get("finalPriceCents"));
        } else {
            assertProblemDetail(anonReal, HttpStatus.UNAUTHORIZED);
        }

        // Anonymous without tenantId still calculates catalog price cleanly
        ResponseEntity<Map> anonCatalog = postMap("/api/v1/prices/price_personal_pro_mensal/calculate",
                Map.of(), null, null);
        assertThat(anonCatalog.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    @DisplayName("[T2-F5-06] Valid API key is tenant-isolated, enforces granted permissions, and receives 404 (not 500) on /sys-mgmt/v1/overview")
    void validApiKey_scopedToAcademia_andDoesNotCrashSysMgmt() {
        AuthSession ownerA = registerUser("f5akA");
        TenantOnboardingResult acadA = onboardAcademia(ownerA.token(), "F5 API Key A", formatCnpj(nextValidCnpj()));
        AuthSession ownerB = registerUser("f5akB");
        TenantOnboardingResult acadB = onboardAcademia(ownerB.token(), "F5 API Key B", formatCnpj(nextValidCnpj()));

        String validKey = createApiKey(
                acadA.tenantId(),
                Set.of("CLIENTES_LER"),
                Instant.now().plus(Duration.ofDays(30)),
                true
        );

        assertThat(getList("/api/v1/clientes", validKey, acadA.tenantId()).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(getList("/api/v1/clientes", validKey, null).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertProblemDetail(getMap("/api/v1/clientes", validKey, acadB.tenantId()), HttpStatus.FORBIDDEN);
        assertProblemDetail(postMap("/api/v1/clientes", Map.of(
                "fullName", "AK Denied Create",
                "email", "akdeny_" + uniqueSuffix() + "@proinsight-e2e.test",
                "phone", "11999990000",
                "cpf", nextValidCpf(),
                "dataNascimento", "1990-01-01",
                "sexo", "MASCULINO",
                "academiaId", acadA.tenantId(),
                "avaliadorId", ownerA.userId()
        ), validKey, acadA.tenantId()), HttpStatus.FORBIDDEN);
        assertProblemDetail(getMap("/api/v1/sys-mgmt/v1/overview", validKey, acadA.tenantId()), HttpStatus.NOT_FOUND);
    }
}
