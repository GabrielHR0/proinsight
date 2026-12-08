package com.prosup.proinsight.bootstrap;

import com.prosup.proinsight.infrastructure.persistence.document.PlanDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantType;
import com.prosup.proinsight.infrastructure.persistence.repository.PlanRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

@Component
public class PlanInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(PlanInitializer.class);

    public static final String PLAN_BETA = "beta";
    public static final String PLAN_PERSONAL_STARTER = "personal_starter";
    public static final String PLAN_PERSONAL_PRO = "personal_pro";
    public static final String PLAN_ACADEMIA_PRO = "academia_pro";
    public static final String PLAN_ACADEMIA_ENTERPRISE = "academia_enterprise";

    private final PlanRepository planRepository;

    public PlanInitializer(PlanRepository planRepository) {
        this.planRepository = planRepository;
    }

    @Override
    public void run(String... args) {
        Map<String, Long> betaGrants = new HashMap<>();
        betaGrants.put("clientes", 100L);
        betaGrants.put("avaliacoes_mes", 500L);
        betaGrants.put("seats", 5L);

        ensurePlan(new PlanDocument(
                PLAN_BETA,
                "Plano Beta (Testes)",
                "Plano inicial de degustação e testes com limites ampliados",
                null,
                0L,
                90,
                betaGrants
        ));

        ensurePlan(new PlanDocument(
                PLAN_PERSONAL_STARTER,
                "Personal Starter",
                "Plano essencial para personal trainers autônomos",
                TenantType.PERSONAL_AUTONOMO,
                4990L,
                30,
                Map.of(
                        "clientes", 25L,
                        "avaliacoes_mes", 80L
                )
        ));

        Map<String, Long> personalProGrants = new HashMap<>();
        personalProGrants.put("clientes", 100L);
        personalProGrants.put("avaliacoes_mes", 300L);

        ensurePlan(new PlanDocument(
                PLAN_PERSONAL_PRO,
                "Personal Pro",
                "Plano avançado para consultorias e personais com alta demanda",
                TenantType.PERSONAL_AUTONOMO,
                8990L,
                30,
                personalProGrants
        ));

        Map<String, Long> academiaProGrants = new HashMap<>();
        academiaProGrants.put("clientes", 300L);
        academiaProGrants.put("avaliacoes_mes", 1000L);
        academiaProGrants.put("seats", 10L);

        ensurePlan(new PlanDocument(
                PLAN_ACADEMIA_PRO,
                "Academia Pro",
                "Plano completo para academias e estúdios com compartilhamento entre equipe",
                TenantType.ACADEMIA,
                19990L,
                30,
                academiaProGrants
        ));

        Map<String, Long> enterpriseGrants = new HashMap<>();
        enterpriseGrants.put("clientes", null);
        enterpriseGrants.put("avaliacoes_mes", null);
        enterpriseGrants.put("seats", null);

        ensurePlan(new PlanDocument(
                PLAN_ACADEMIA_ENTERPRISE,
                "Academia Enterprise",
                "Plano ilimitado para grandes redes e centros de treinamento",
                TenantType.ACADEMIA,
                39990L,
                30,
                enterpriseGrants
        ));
    }

    private void ensurePlan(PlanDocument plan) {
        if (!planRepository.existsById(plan.getId())) {
            planRepository.save(plan);
            log.info("Plano SaaS inicializado: {} ({})", plan.getName(), plan.getId());
        }
    }
}
