package com.prosup.proinsight.service;

import com.prosup.proinsight.api.dto.request.MinhaAcademiaRequest;
import com.prosup.proinsight.api.dto.request.TenantRequest;
import com.prosup.proinsight.api.dto.response.TenantMemberResponse;
import com.prosup.proinsight.api.dto.response.TenantResponse;
import com.prosup.proinsight.bootstrap.PlanInitializer;
import com.prosup.proinsight.bootstrap.RoleInitializer;
import com.prosup.proinsight.domain.enums.BillingCycle;
import com.prosup.proinsight.domain.enums.DiscountTrigger;
import com.prosup.proinsight.domain.enums.DiscountType;
import com.prosup.proinsight.domain.enums.FeatureKey;
import com.prosup.proinsight.domain.enums.Permissao;
import com.prosup.proinsight.infrastructure.persistence.document.DiscountRule;
import com.prosup.proinsight.infrastructure.persistence.document.EntitlementSource;
import com.prosup.proinsight.infrastructure.persistence.document.PlanDocument;
import com.prosup.proinsight.infrastructure.persistence.document.PlanPriceDocument;
import com.prosup.proinsight.infrastructure.persistence.document.RoleDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantEntitlement;
import com.prosup.proinsight.infrastructure.persistence.document.TenantType;
import com.prosup.proinsight.infrastructure.persistence.document.UsageCounter;
import com.prosup.proinsight.infrastructure.persistence.document.UserDocument;
import com.prosup.proinsight.infrastructure.persistence.mapper.TenantMapper;
import com.prosup.proinsight.infrastructure.persistence.repository.PlanPriceRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.PlanRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.RoleRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.TenantInviteRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.TenantRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.UserRepository;
import com.prosup.proinsight.infrastructure.transaction.MongoTransactionExecutor;
import com.prosup.proinsight.testutil.TestDocumentGenerator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TenantServiceTest {

    @Mock private TenantRepository tenantRepository;
    @Mock private UserRepository userRepository;
    @Mock private PlanRepository planRepository;
    @Mock private PlanPriceRepository planPriceRepository;
    @Mock private RoleRepository roleRepository;
    @Mock private UserPermissionService userPermissionService;
    @Mock private MongoTransactionExecutor transactionExecutor;
    private final TenantMapper tenantMapper = new TenantMapper();

    private TenantService tenantService;

    @BeforeEach
    void setUp() {
        lenient().when(transactionExecutor.execute(any(Supplier.class)))
                .thenAnswer(invocation -> ((Supplier<?>) invocation.getArgument(0)).get());
        tenantService = new TenantService(
                tenantRepository, userRepository, planRepository, planPriceRepository,
                roleRepository, userPermissionService, transactionExecutor, tenantMapper);
    }

    @Test
    @DisplayName("Novo tenant nasce com trial PLAN_BETA de 90 dias, slug automático e owner sincronizado")
    void createTenant_nasceComBetaTrialESlugAutomatico() {
        UserDocument owner = new UserDocument("user-1", "owner", "owner@test.com", "pw", new HashMap<>(), true);
        when(userRepository.existsById("user-1")).thenReturn(true);
        when(userRepository.findById("user-1")).thenReturn(Optional.of(owner));
        when(userRepository.save(any(UserDocument.class))).thenAnswer(inv -> inv.getArgument(0));
        when(tenantRepository.existsBySlug("academia-iron-fitness")).thenReturn(false);
        when(tenantRepository.save(any(TenantDocument.class))).thenAnswer(inv -> {
            TenantDocument doc = inv.getArgument(0);
            doc.setId("tenant-1");
            return doc;
        });

        TenantRequest req = new TenantRequest("Academia Iron Fitness", "12.345.678/0001-95", "Iron LTDA", TenantType.ACADEMIA);
        TenantResponse res = tenantService.create("user-1", req);

        assertThat(res.id()).isEqualTo("tenant-1");
        assertThat(res.documentNumber()).isEqualTo("12345678000195");
        assertThat(res.slug()).isEqualTo("academia-iron-fitness");
        assertThat(res.type()).isEqualTo(TenantType.ACADEMIA);
        assertThat(res.activePlanKey()).isEqualTo(PlanInitializer.PLAN_BETA);
        assertThat(res.tenantEntitlements()).hasSize(3);
        assertThat(res.tenantEntitlements()).anyMatch(e -> FeatureKey.CLIENTES.getKey().equals(e.getFeatureKey()) && Long.valueOf(100L).equals(e.getLimitValue()));
        assertThat(res.tenantEntitlements()).anyMatch(e -> FeatureKey.SEATS.getKey().equals(e.getFeatureKey()) && Long.valueOf(5L).equals(e.getLimitValue()));
        assertThat(res.settings().isAllowStaffSharing()).isTrue();
        assertThat(res.members()).contains("user-1");
        assertThat(owner.getTenantIds()).contains("tenant-1");
        assertThat(owner.getAcademiaRoles().get("tenant-1")).contains(RoleInitializer.ROLE_ADMIN_ID);
        verify(userPermissionService).evict("user-1");
    }

    @Test
    @DisplayName("Compra de plano ativa entitlements de source=PLAN e preserva ADDON e OVERRIDE existentes")
    void purchasePlan_ativaPlanoPreservandoAddonsEOverrides() {
        TenantDocument tenant = new TenantDocument("tenant-1", TenantType.ACADEMIA, "Iron", "iron", "12345678000190", "Iron LTDA", "user-1");
        Set<TenantEntitlement> initial = new HashSet<>();
        // Plano antigo (será substituído)
        initial.add(new TenantEntitlement("clientes", 50L, EntitlementSource.PLAN, null));
        // Addon comprado à parte (deve ser preservado!)
        initial.add(new TenantEntitlement("clientes", 25L, EntitlementSource.ADDON, null));
        // Override manual (deve ser preservado!)
        initial.add(new TenantEntitlement("seats", 5L, EntitlementSource.OVERRIDE, null));
        tenant.setTenantEntitlements(initial);

        PlanDocument planPro = new PlanDocument(
                "academia_pro",
                "Academia Pro",
                "Plano Pro",
                TenantType.ACADEMIA,
                19990L,
                30,
                Map.of("clientes", 300L, "seats", 10L, "pdf_a4", 1L)
        );

        when(tenantRepository.findById("tenant-1")).thenReturn(Optional.of(tenant));
        when(planRepository.findByIdAndActiveTrue("academia_pro")).thenReturn(Optional.of(planPro));
        when(tenantRepository.save(any(TenantDocument.class))).thenAnswer(inv -> inv.getArgument(0));

        TenantResponse res = tenantService.purchasePlan("tenant-1", "academia_pro");

        assertThat(res.activePlanKey()).isEqualTo("academia_pro");
        // Total de clientes = 300 (novo PLAN) + 25 (ADDON preservado) = 325
        assertThat(tenant.getEffectiveLimit("clientes", Instant.now())).isEqualTo(325L);
        // Total de seats = 10 (novo PLAN) + 5 (OVERRIDE preservado) = 15
        assertThat(tenant.getEffectiveLimit("seats", Instant.now())).isEqualTo(15L);
        assertThat(tenant.hasFeature("pdf_a4", Instant.now())).isTrue();
    }

    @Test
    @DisplayName("Impede que tenant PERSONAL_AUTONOMO compre plano exclusivo de ACADEMIA")
    void purchasePlan_rejeitaPlanoIncompativelComTipoDeTenant() {
        TenantDocument personalTenant = new TenantDocument("tenant-p", TenantType.PERSONAL_AUTONOMO, "Gabriel Personal", "gabriel", "12345678901", null, "user-1");
        PlanDocument planAcademia = new PlanDocument("academia_pro", "Academia Pro", "Desc", TenantType.ACADEMIA, 19990L, 30, Map.of("clientes", 300L));

        when(tenantRepository.findById("tenant-p")).thenReturn(Optional.of(personalTenant));
        when(planRepository.findByIdAndActiveTrue("academia_pro")).thenReturn(Optional.of(planAcademia));

        assertThatThrownBy(() -> tenantService.purchasePlan("tenant-p", "academia_pro"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("exclusivo para ACADEMIA");
    }

    @Test
    @DisplayName("Bloqueia adição de membro na equipe quando tenant não comprou plano ou atingiu limite de seats")
    void addMember_respeitaPlanoELimiteDeSeats() {
        TenantDocument tenantSemPlano = new TenantDocument("tenant-1", TenantType.ACADEMIA, "Iron", "iron", "12345678000190", "Iron LTDA", "user-1");
        UserDocument staff1 = new UserDocument("staff-1", "staff1", "staff1@test.com", "pw", new HashMap<>(), true);
        UserDocument staff2 = new UserDocument("staff-2", "staff2", "staff2@test.com", "pw", new HashMap<>(), true);
        RoleDocument evalRole = new RoleDocument(RoleInitializer.ROLE_EVALUATOR_ID, "evaluator", null, Set.of(Permissao.PROTOCOLOS_LER));

        when(roleRepository.findById(RoleInitializer.ROLE_EVALUATOR_ID)).thenReturn(Optional.of(evalRole));
        when(userRepository.findById("staff-1")).thenReturn(Optional.of(staff1));
        when(tenantRepository.findById("tenant-1")).thenReturn(Optional.of(tenantSemPlano));

        // Sem plano comprado -> bloqueia
        assertThatThrownBy(() -> tenantService.addMember("tenant-1", "staff-1"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("plano ativo com suporte a equipe");

        // Com plano de 1 seat -> bloqueia adição de equipe
        tenantSemPlano.getTenantEntitlements().add(
                new TenantEntitlement("seats", 1L, EntitlementSource.PLAN, Instant.now().plusSeconds(3600)));
        assertThatThrownBy(() -> tenantService.addMember("tenant-1", "staff-1"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Limite de membros da equipe (1) atingido");

        // Com plano de 2 seats e owner já ocupando 1 assento
        tenantSemPlano.setMembers(new HashSet<>(Set.of("owner-1")));
        tenantSemPlano.getTenantEntitlements().clear();
        tenantSemPlano.getTenantEntitlements().add(
                new TenantEntitlement("seats", 2L, EntitlementSource.PLAN, Instant.now().plusSeconds(3600)));
        when(tenantRepository.save(any(TenantDocument.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userRepository.save(any(UserDocument.class))).thenAnswer(inv -> inv.getArgument(0));

        // 1º membro entra com sucesso e sincroniza UserDocument + cache
        TenantResponse afterFirst = tenantService.addMember("tenant-1", "staff-1");
        assertThat(afterFirst.members()).containsExactlyInAnyOrder("owner-1", "staff-1");
        assertThat(staff1.getTenantIds()).contains("tenant-1");
        assertThat(staff1.getAcademiaRoles().get("tenant-1")).contains(RoleInitializer.ROLE_EVALUATOR_ID);
        verify(userPermissionService).evict("staff-1");

        // 2º membro excede o limite de 2 seats -> bloqueia
        when(userRepository.findById("staff-2")).thenReturn(Optional.of(staff2));
        assertThatThrownBy(() -> tenantService.addMember("tenant-1", "staff-2"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Limite de membros da equipe (2) atingido");
    }

    @Test
    @DisplayName("listMembers inclui owner, prioriza proprietário e resolve apenas roles do tenant")
    void listMembers_incluiOwnerEResolveRolesDoTenant() {
        TenantDocument tenant = new TenantDocument(
                "tenant-1", TenantType.ACADEMIA, "Iron", "iron", "12345678000190", "Iron LTDA", "owner-1");
        tenant.setMembers(new HashSet<>(Set.of("staff-1", "ghost-user")));

        UserDocument owner = new UserDocument("owner-1", "Owner", "owner@test.com", "pw",
                Map.of("tenant-1", Set.of(RoleInitializer.ROLE_ADMIN_ID)), true);
        UserDocument staff = new UserDocument("staff-1", "Ana Staff", "ana@test.com", "pw",
                Map.of(
                        "tenant-1", Set.of(RoleInitializer.ROLE_EMPLOYEE_ID),
                        "tenant-2", Set.of(RoleInitializer.ROLE_ADMIN_ID)), false);
        RoleDocument admin = new RoleDocument(RoleInitializer.ROLE_ADMIN_ID, "admin", null, Set.of());
        RoleDocument employee = new RoleDocument(RoleInitializer.ROLE_EMPLOYEE_ID, "employee", null, Set.of());

        when(tenantRepository.findById("tenant-1")).thenReturn(Optional.of(tenant));
        when(userRepository.findAllById(any())).thenReturn(List.of(staff, owner));
        when(roleRepository.findAllById(any())).thenReturn(List.of(admin, employee));

        List<TenantMemberResponse> members = tenantService.listMembers("tenant-1");

        assertThat(members).extracting(TenantMemberResponse::id)
                .containsExactly("owner-1", "staff-1");
        assertThat(members.get(0).owner()).isTrue();
        assertThat(members.get(0).roleIds()).containsExactly(RoleInitializer.ROLE_ADMIN_ID);
        assertThat(members.get(0).roleNames()).containsEntry(RoleInitializer.ROLE_ADMIN_ID, "admin");
        assertThat(members.get(1).owner()).isFalse();
        assertThat(members.get(1).active()).isFalse();
        assertThat(members.get(1).roleIds()).containsExactly(RoleInitializer.ROLE_EMPLOYEE_ID);
        assertThat(members.get(1).roleNames()).containsEntry(RoleInitializer.ROLE_EMPLOYEE_ID, "employee");
    }

    @Test
    @DisplayName("findAvailableForUser faz união de ownerId, members e UserDocument.tenantIds/academiaRoles")
    void findAvailableForUser_uniaoDeVinculos() {
        TenantDocument owned = new TenantDocument("t-owned", TenantType.ACADEMIA, "Owned", "owned", null, null, "user-1");
        TenantDocument member = new TenantDocument("t-member", TenantType.ACADEMIA, "Member", "member", null, null, "other");
        TenantDocument extra = new TenantDocument("t-extra", TenantType.ACADEMIA, "Extra", "extra", null, null, "other-2");

        UserDocument user = new UserDocument("user-1", "u1", "u1@test.com", "pw",
                Map.of("t-extra", Set.of(RoleInitializer.ROLE_EMPLOYEE_ID)), true);
        user.setTenantIds(Set.of("t-owned", "t-extra"));

        when(tenantRepository.findByOwnerId("user-1")).thenReturn(List.of(owned));
        when(tenantRepository.findByMembersContaining("user-1")).thenReturn(List.of(member));
        when(userRepository.findById("user-1")).thenReturn(Optional.of(user));
        when(tenantRepository.findAllById(Set.of("t-extra"))).thenReturn(List.of(extra));

        List<TenantResponse> result = tenantService.findAvailableForUser("user-1");

        assertThat(result).extracting(TenantResponse::id)
                .containsExactlyInAnyOrder("t-owned", "t-member", "t-extra");
    }

    @Test
    @DisplayName("removeMember sincroniza UserDocument e invalida cache de permissões")
    void removeMember_sincronizaUserECache() {
        TenantDocument tenant = new TenantDocument("tenant-1", TenantType.ACADEMIA, "Iron", "iron", null, null, "owner-1");
        tenant.setMembers(new HashSet<>(Set.of("staff-1")));

        UserDocument staff = new UserDocument("staff-1", "staff", "staff@test.com", "pw",
                new HashMap<>(Map.of("tenant-1", Set.of(RoleInitializer.ROLE_EVALUATOR_ID))), true);
        staff.setTenantIds(new HashSet<>(Set.of("tenant-1")));

        when(tenantRepository.findById("tenant-1")).thenReturn(Optional.of(tenant));
        when(tenantRepository.save(any(TenantDocument.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userRepository.findById("staff-1")).thenReturn(Optional.of(staff));
        when(userRepository.save(any(UserDocument.class))).thenAnswer(inv -> inv.getArgument(0));

        TenantResponse res = tenantService.removeMember("tenant-1", "staff-1");

        assertThat(res.members()).isEmpty();
        assertThat(staff.getTenantIds()).doesNotContain("tenant-1");
        assertThat(staff.getAcademiaRoles()).doesNotContainKey("tenant-1");
        verify(userPermissionService).evict("staff-1");
    }

    @Test
    @DisplayName("Motor de quotas verifica expiração, consumo atual e planos ilimitados (null)")
    void entitlements_calculaExpiracaoConsumoEIlimitado() {
        Instant now = Instant.now();
        TenantDocument tenant = new TenantDocument();

        // Sem plano comprado -> 0 e false
        assertThat(tenant.hasFeature("clientes", now)).isFalse();
        assertThat(tenant.getEffectiveLimit("clientes", now)).isEqualTo(0L);
        assertThat(tenant.canConsumeQuota("clientes", now)).isFalse();

        // Com plano ativo de 2 clientes + trial expirado de 50 clientes
        tenant.getTenantEntitlements().add(new TenantEntitlement("clientes", 2L, EntitlementSource.PLAN, now.plusSeconds(3600)));
        tenant.getTenantEntitlements().add(new TenantEntitlement("clientes", 50L, EntitlementSource.TRIAL, now.minusSeconds(10)));

        assertThat(tenant.getEffectiveLimit("clientes", now)).isEqualTo(2L);

        Map<String, UsageCounter> counters = new HashMap<>();
        counters.put("clientes", new UsageCounter(LocalDate.now(), 1L));
        tenant.setUsageCounters(counters);
        assertThat(tenant.canConsumeQuota("clientes", now)).isTrue();

        counters.get("clientes").increment(); // used = 2
        assertThat(tenant.canConsumeQuota("clientes", now)).isFalse();

        // Upgrade para plano Enterprise ilimitado (limitValue = null)
        tenant.getTenantEntitlements().add(new TenantEntitlement("clientes", null, EntitlementSource.OVERRIDE, null));
        assertThat(tenant.getEffectiveLimit("clientes", now)).isNull();
        assertThat(tenant.canConsumeQuota("clientes", now)).isTrue();
    }

    @Test
    @DisplayName("checkAndConsumeQuota bloqueia tenant sem plano, incrementa contador quando ativo e barra ao atingir limite")
    void checkAndConsumeQuota_fluxoCompletoDeConsumoEBloqueio() {
        TenantDocument tenant = new TenantDocument("tenant-1", TenantType.PERSONAL_AUTONOMO, "Gabriel", "gabriel", "12345678901", null, "user-1");
        when(tenantRepository.findById("tenant-1")).thenReturn(Optional.of(tenant));

        // 1. Sem plano comprado -> bloqueia
        assertThatThrownBy(() -> tenantService.checkAndConsumeQuota("tenant-1", "clientes"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("É necessário adquirir um plano ativo");

        // 2. Com plano ativo de limite 2 clientes
        tenant.getTenantEntitlements().add(
                new TenantEntitlement("clientes", 2L, EntitlementSource.PLAN, Instant.now().plusSeconds(3600)));
        when(tenantRepository.save(any(TenantDocument.class))).thenAnswer(inv -> inv.getArgument(0));

        // Consome 1º e 2º cliente
        tenantService.checkAndConsumeQuota("tenant-1", "clientes");
        assertThat(tenant.getUsageCounters().get("clientes").getUsed()).isEqualTo(1L);

        tenantService.checkAndConsumeQuota("tenant-1", "clientes");
        assertThat(tenant.getUsageCounters().get("clientes").getUsed()).isEqualTo(2L);

        // 3. Tenta consumir o 3º cliente -> bloqueia por limite atingido
        assertThatThrownBy(() -> tenantService.checkAndConsumeQuota("tenant-1", "clientes"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Limite do plano para 'clientes' (2) atingido");
    }

    @Test
    @DisplayName("purchasePlan com priceId e cupom aplica desconto e grava PriceSnapshot imutável")
    void purchasePlan_comPriceIdECupom_gravaPriceSnapshot() {
        TenantDocument tenant = new TenantDocument("tenant-1", TenantType.PERSONAL_AUTONOMO, "Gabriel", "gabriel", "12345678901", null, "user-1");
        PlanDocument plan = new PlanDocument("personal_pro", "Personal Pro", "Desc", TenantType.PERSONAL_AUTONOMO, 8990L, 30, Map.of("clientes", 100L));

        PlanPriceDocument price = new PlanPriceDocument(
                "price_pro_mensal",
                "personal_pro",
                "Personal Pro Mensal",
                BillingCycle.MONTHLY,
                8990L,
                java.util.List.of(
                        new DiscountRule("disc_first", "Boas-Vindas 20%", DiscountType.PERCENTAGE, 20L, DiscountTrigger.FIRST_PURCHASE)
                )
        );

        when(tenantRepository.findById("tenant-1")).thenReturn(Optional.of(tenant));
        when(planRepository.findByIdAndActiveTrue("personal_pro")).thenReturn(Optional.of(plan));
        when(planPriceRepository.findByIdAndActiveTrue("price_pro_mensal")).thenReturn(Optional.of(price));
        when(tenantRepository.save(any(TenantDocument.class))).thenAnswer(inv -> inv.getArgument(0));

        TenantResponse res = tenantService.purchasePlan("tenant-1", "personal_pro", "price_pro_mensal", null);

        assertThat(res.priceSnapshot()).isNotNull();
        assertThat(res.priceSnapshot().getPriceId()).isEqualTo("price_pro_mensal");
        assertThat(res.priceSnapshot().getBasePriceCents()).isEqualTo(8990L);
        assertThat(res.priceSnapshot().getDiscountCentsApplied()).isEqualTo(1798L); // 20% de 8990 = 1798
        assertThat(res.priceSnapshot().getFinalPriceCents()).isEqualTo(7192L); // 8990 - 1798 = 7192
        assertThat(res.priceSnapshot().getBillingCycle()).isEqualTo(BillingCycle.MONTHLY);
    }

    @Test
    @DisplayName("purchasePlan sem priceId ignora tabela expirada e usa a vigente")
    void purchasePlan_semPriceId_usaTabelaVigente() {
        TenantDocument tenant = new TenantDocument("tenant-1", TenantType.PERSONAL_AUTONOMO, "G", "g", "12345678901", null, "user-1");
        PlanDocument plan = new PlanDocument("personal_pro", "Personal Pro", "D", TenantType.PERSONAL_AUTONOMO, 8990L, 30, Map.of("clientes", 100L));

        PlanPriceDocument expired = new PlanPriceDocument("price_expired", "personal_pro", "Exp",
                BillingCycle.MONTHLY, 1000L, List.of());
        expired.setValidFrom(LocalDate.now().minusMonths(3));
        expired.setValidTo(LocalDate.now().minusMonths(2));
        PlanPriceDocument current = new PlanPriceDocument("price_current", "personal_pro", "Cur",
                BillingCycle.MONTHLY, 8990L, List.of());
        current.setValidFrom(LocalDate.now().minusDays(1));
        current.setValidTo(LocalDate.now().plusMonths(1));

        when(tenantRepository.findById("tenant-1")).thenReturn(Optional.of(tenant));
        when(planRepository.findByIdAndActiveTrue("personal_pro")).thenReturn(Optional.of(plan));
        when(planPriceRepository.findByPlanIdAndActiveTrue("personal_pro")).thenReturn(List.of(expired, current));
        when(tenantRepository.save(any(TenantDocument.class))).thenAnswer(inv -> inv.getArgument(0));

        TenantResponse res = tenantService.purchasePlan("tenant-1", "personal_pro", null, null);

        assertThat(res.priceSnapshot()).isNotNull();
        assertThat(res.priceSnapshot().getPriceId()).isEqualTo("price_current");
        assertThat(res.priceSnapshot().getBasePriceCents()).isEqualTo(8990L);
    }

    @Test
    @DisplayName("compra sem tabela de preço não reaplica desconto de primeira compra na compra seguinte")
    void purchasePlan_compraSemPrecoNaoReaplicaDescontoDeEstreia() {
        TenantDocument tenant = new TenantDocument("tenant-1", TenantType.PERSONAL_AUTONOMO, "G", "g", "12345678901", null, "user-1");
        PlanDocument plan = new PlanDocument("personal_pro", "Personal Pro", "D", TenantType.PERSONAL_AUTONOMO, 8990L, 30, Map.of("clientes", 100L));

        when(tenantRepository.findById("tenant-1")).thenReturn(Optional.of(tenant));
        when(planRepository.findByIdAndActiveTrue("personal_pro")).thenReturn(Optional.of(plan));
        when(planPriceRepository.findByPlanIdAndActiveTrue("personal_pro")).thenReturn(List.of());
        when(tenantRepository.save(any(TenantDocument.class))).thenAnswer(inv -> inv.getArgument(0));

        tenantService.purchasePlan("tenant-1", "personal_pro", null, null);
        assertThat(tenant.getPriceSnapshot()).isNull();
        assertThat(tenant.getTenantEntitlements()).anyMatch(e -> e.getSource() == EntitlementSource.PLAN);

        PlanPriceDocument price = new PlanPriceDocument("price_pro", "personal_pro", "P",
                BillingCycle.MONTHLY, 8990L,
                List.of(new DiscountRule("disc_first", "Boas-Vindas 20%", DiscountType.PERCENTAGE,
                        20L, DiscountTrigger.FIRST_PURCHASE)));
        price.setValidFrom(LocalDate.now().minusDays(1));
        price.setValidTo(LocalDate.now().plusMonths(1));
        when(planPriceRepository.findByPlanIdAndActiveTrue("personal_pro")).thenReturn(List.of(price));

        TenantResponse res = tenantService.purchasePlan("tenant-1", "personal_pro", null, null);

        assertThat(res.priceSnapshot()).isNotNull();
        assertThat(res.priceSnapshot().getDiscountCentsApplied()).isZero();
        assertThat(res.priceSnapshot().getFinalPriceCents()).isEqualTo(8990L);
    }

    @Test
    @DisplayName("update proíbe troca de TenantType mesmo com PLAN_BETA e valida CPF/CNPJ conforme tipo persistido")
    void update_prohibitsTypeSwitchEvenOnBeta() {
        TenantDocument acad = new TenantDocument("tenant-1", TenantType.ACADEMIA, "Iron", "iron",
                TestDocumentGenerator.nextValidCnpj(), "Iron LTDA", "owner-1");
        acad.setActivePlanKey(PlanInitializer.PLAN_BETA);
        when(tenantRepository.findById("tenant-1")).thenReturn(Optional.of(acad));

        TenantRequest switchReq = new TenantRequest("Iron", null, null, TenantType.PERSONAL_AUTONOMO);
        assertThatThrownBy(() -> tenantService.update("tenant-1", switchReq))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("alterar o tipo");

        TenantDocument personal = new TenantDocument("tenant-p", TenantType.PERSONAL_AUTONOMO, "Personal", "personal",
                null, null, "owner-1");
        when(tenantRepository.findById("tenant-p")).thenReturn(Optional.of(personal));
        when(tenantRepository.save(any(TenantDocument.class))).thenAnswer(inv -> inv.getArgument(0));
        String cpf = TestDocumentGenerator.nextValidCpf();
        TenantRequest partialCpfUpdate = new TenantRequest("Personal", TestDocumentGenerator.formatCpf(cpf), null, null);
        TenantResponse updated = tenantService.update("tenant-p", partialCpfUpdate);
        assertThat(updated.documentNumber()).isEqualTo(cpf);
    }

    @Test
    @DisplayName("delete limpa referências nos usuários, convites e cache de permissões")
    void delete_cleansUpUsersInvitesAndCache() {
        TenantInviteRepository inviteRepo = org.mockito.Mockito.mock(TenantInviteRepository.class);
        tenantService.setTenantInviteRepository(inviteRepo);

        TenantDocument tenant = new TenantDocument("t-del", TenantType.ACADEMIA, "Gym", "gym", null, null, "owner-1");
        tenant.setMembers(new HashSet<>(Set.of("owner-1", "mem-1")));

        UserDocument owner = new UserDocument("owner-1", "own", "own@test.com", "pw",
                new HashMap<>(Map.of("t-del", Set.of(RoleInitializer.ROLE_ADMIN_ID))), true);
        owner.setTenantIds(new HashSet<>(Set.of("t-del")));

        UserDocument member = new UserDocument("mem-1", "mem", "mem@test.com", "pw",
                new HashMap<>(Map.of("t-del", Set.of(RoleInitializer.ROLE_EVALUATOR_ID))), true);
        member.setTenantIds(new HashSet<>(Set.of("t-del")));

        when(tenantRepository.findById("t-del")).thenReturn(Optional.of(tenant));
        when(userRepository.findByTenantIdsContaining("t-del")).thenReturn(List.of(owner, member));
        when(userRepository.findAllById(any())).thenReturn(List.of(owner, member));

        tenantService.delete("t-del");

        assertThat(owner.getTenantIds()).doesNotContain("t-del");
        assertThat(owner.getAcademiaRoles()).doesNotContainKey("t-del");
        assertThat(member.getTenantIds()).doesNotContain("t-del");
        assertThat(member.getAcademiaRoles()).doesNotContainKey("t-del");
        verify(inviteRepo).deleteByTenantId("t-del");
        verify(tenantRepository).deleteById("t-del");
        verify(userPermissionService).evict("owner-1");
        verify(userPermissionService).evict("mem-1");
    }

    @Test
    @DisplayName("purchasePlan rejeita PLAN_BETA tanto para PERSONAL_AUTONOMO quanto para ACADEMIA")
    void purchasePlan_rejeitaPlanoBetaParaPersonalEAcademia() {
        TenantDocument personalTenant = new TenantDocument(
                "tenant-p", TenantType.PERSONAL_AUTONOMO, "Gabriel Personal", "gabriel", "12345678901", null, "user-1");
        personalTenant.getTenantEntitlements().add(
                new TenantEntitlement(FeatureKey.SEATS.getKey(), 1L, EntitlementSource.TRIAL, Instant.now().plusSeconds(3600)));

        TenantDocument academiaTenant = new TenantDocument(
                "tenant-a", TenantType.ACADEMIA, "Iron", "iron", "12345678000190", "Iron LTDA", "user-2");
        academiaTenant.getTenantEntitlements().add(
                new TenantEntitlement(FeatureKey.SEATS.getKey(), 5L, EntitlementSource.TRIAL, Instant.now().plusSeconds(3600)));

        PlanDocument betaPlan = new PlanDocument(
                PlanInitializer.PLAN_BETA,
                "Plano Beta (Testes)",
                "Plano gratuito de trial",
                null,
                0L,
                90,
                Map.of("clientes", 100L, "avaliacoes_mes", 500L, "seats", 5L)
        );

        when(tenantRepository.findById("tenant-p")).thenReturn(Optional.of(personalTenant));
        when(tenantRepository.findById("tenant-a")).thenReturn(Optional.of(academiaTenant));
        when(planRepository.findByIdAndActiveTrue(PlanInitializer.PLAN_BETA)).thenReturn(Optional.of(betaPlan));

        assertThatThrownBy(() -> tenantService.purchasePlan("tenant-p", PlanInitializer.PLAN_BETA))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Beta");

        assertThatThrownBy(() -> tenantService.purchasePlan("tenant-a", PlanInitializer.PLAN_BETA))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Beta");

        verify(tenantRepository, never()).save(any(TenantDocument.class));
    }

    @Test
    @DisplayName("purchasePlan limita seats a 1 para PERSONAL_AUTONOMO em plano genérico (targetType=null)")
    void purchasePlan_limitaSeatsParaPersonalEmPlanoGenerico() {
        TenantDocument personalTenant = new TenantDocument(
                "tenant-p", TenantType.PERSONAL_AUTONOMO, "Gabriel Personal", "gabriel", "12345678901", null, "user-1");
        PlanDocument customShared = new PlanDocument(
                "custom_shared",
                "Custom Shared",
                "Plano genérico",
                null,
                9990L,
                30,
                Map.of("clientes", 50L, "seats", 5L)
        );

        when(tenantRepository.findById("tenant-p")).thenReturn(Optional.of(personalTenant));
        when(planRepository.findByIdAndActiveTrue("custom_shared")).thenReturn(Optional.of(customShared));
        when(tenantRepository.save(any(TenantDocument.class))).thenAnswer(inv -> inv.getArgument(0));

        tenantService.purchasePlan("tenant-p", "custom_shared");
        assertThat(personalTenant.getEffectiveLimit(FeatureKey.SEATS.getKey(), Instant.now())).isEqualTo(1L);

        Map<String, Long> unlimitedGrants = new HashMap<>();
        unlimitedGrants.put("clientes", 50L);
        unlimitedGrants.put("seats", null);
        PlanDocument customUnlimited = new PlanDocument(
                "custom_unlimited",
                "Custom Unlimited",
                "Plano genérico ilimitado",
                null,
                19990L,
                30,
                unlimitedGrants
        );
        when(planRepository.findByIdAndActiveTrue("custom_unlimited")).thenReturn(Optional.of(customUnlimited));

        tenantService.purchasePlan("tenant-p", "custom_unlimited");
        assertThat(personalTenant.getEffectiveLimit(FeatureKey.SEATS.getKey(), Instant.now())).isEqualTo(1L);
    }

    @Test
    @DisplayName("update rejeita mutação em organização inativa")
    void update_rejeitaOrganizacaoInativa() {
        TenantDocument doc = new TenantDocument("tenant-off", TenantType.ACADEMIA, "Off", "off",
                TestDocumentGenerator.nextValidCnpj(), "Off LTDA", "owner-1");
        doc.setActive(false);
        when(tenantRepository.findById("tenant-off")).thenReturn(Optional.of(doc));

        TenantRequest request = new TenantRequest("Off Renomeada", null, null, null);

        assertThatThrownBy(() -> tenantService.update("tenant-off", request))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("inativa");
        verify(tenantRepository, never()).save(any(TenantDocument.class));
    }

    @Test
    @DisplayName("updateFromSelf rejeita mutação em organização inativa")
    void updateFromSelf_rejeitaOrganizacaoInativa() {
        TenantDocument doc = new TenantDocument("tenant-off2", TenantType.ACADEMIA, "Off", "off",
                TestDocumentGenerator.nextValidCnpj(), "Off LTDA", "owner-1");
        doc.setActive(false);
        when(tenantRepository.findById("tenant-off2")).thenReturn(Optional.of(doc));

        MinhaAcademiaRequest request = new MinhaAcademiaRequest();
        request.setNomeFantasia("Off Renomeada");

        assertThatThrownBy(() -> tenantService.updateFromSelf("tenant-off2", request))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("inativa");
        verify(tenantRepository, never()).save(any(TenantDocument.class));
    }

    @Test
    @DisplayName("updateFromSelf rejeita CNPJ inválido para ACADEMIA")
    void updateFromSelf_rejeitaCnpjInvalido() {
        TenantDocument doc = new TenantDocument("tenant-acad", TenantType.ACADEMIA, "Gym", "gym",
                TestDocumentGenerator.nextValidCnpj(), "Gym LTDA", "owner-1");
        when(tenantRepository.findById("tenant-acad")).thenReturn(Optional.of(doc));

        MinhaAcademiaRequest request = new MinhaAcademiaRequest();
        request.setNomeFantasia("Gym Renomeada");
        request.setCnpj("123");

        assertThatThrownBy(() -> tenantService.updateFromSelf("tenant-acad", request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("CNPJ inválido");
        verify(tenantRepository, never()).save(any(TenantDocument.class));
    }
}
