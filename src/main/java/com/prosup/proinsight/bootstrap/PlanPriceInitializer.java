package com.prosup.proinsight.bootstrap;

import com.prosup.proinsight.domain.enums.BillingCycle;
import com.prosup.proinsight.domain.enums.DiscountTrigger;
import com.prosup.proinsight.domain.enums.DiscountType;
import com.prosup.proinsight.infrastructure.persistence.document.DiscountRule;
import com.prosup.proinsight.infrastructure.persistence.document.PlanPriceDocument;
import com.prosup.proinsight.infrastructure.persistence.repository.PlanPriceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;

@Component
@Order(2)
public class PlanPriceInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(PlanPriceInitializer.class);

    private final PlanPriceRepository planPriceRepository;

    public PlanPriceInitializer(PlanPriceRepository planPriceRepository) {
        this.planPriceRepository = planPriceRepository;
    }

    @Override
    public void run(String... args) {
        // Preço Beta (Gratuito para testes)
        ensurePrice(new PlanPriceDocument(
                "price_beta",
                PlanInitializer.PLAN_BETA,
                "Beta Gratuito (Degustação 90 dias)",
                BillingCycle.QUARTERLY,
                0L,
                List.of()
        ));

        // Personal Starter Mensal (R$ 49,90)
        ensurePrice(new PlanPriceDocument(
                "price_personal_starter_mensal",
                PlanInitializer.PLAN_PERSONAL_STARTER,
                "Personal Starter Mensal",
                BillingCycle.MONTHLY,
                4990L,
                List.of(
                        new DiscountRule("disc_starter_primeira_compra", "Desconto de Boas-Vindas (15% OFF)",
                                DiscountType.PERCENTAGE, 15L, DiscountTrigger.FIRST_PURCHASE)
                )
        ));

        // Personal Pro Mensal (R$ 89,90) com desconto de primeira compra (20% OFF) e cupom PRO2026
        ensurePrice(new PlanPriceDocument(
                "price_personal_pro_mensal",
                PlanInitializer.PLAN_PERSONAL_PRO,
                "Personal Pro Mensal",
                BillingCycle.MONTHLY,
                8990L,
                List.of(
                        new DiscountRule("disc_pro_primeira_compra", "Primeira Compra (20% OFF)",
                                DiscountType.PERCENTAGE, 20L, DiscountTrigger.FIRST_PURCHASE),
                        new DiscountRule("disc_pro_cupom_vip", "Cupom VIP (R$ 25 OFF)",
                                DiscountType.FIXED_AMOUNT, 2500L, DiscountTrigger.COUPON,
                                LocalDate.now().minusDays(10), LocalDate.now().plusMonths(6), "PRO2026")
                )
        ));

        // Personal Pro Anual (R$ 899,00 à vista = 2 meses grátis)
        ensurePrice(new PlanPriceDocument(
                "price_personal_pro_anual",
                PlanInitializer.PLAN_PERSONAL_PRO,
                "Personal Pro Anual (2 meses grátis)",
                BillingCycle.ANNUAL,
                89900L,
                List.of()
        ));

        // Academia Pro Mensal (R$ 199,90)
        ensurePrice(new PlanPriceDocument(
                "price_academia_pro_mensal",
                PlanInitializer.PLAN_ACADEMIA_PRO,
                "Academia Pro Mensal",
                BillingCycle.MONTHLY,
                19990L,
                List.of(
                        new DiscountRule("disc_academia_lancamento", "Promoção de Lançamento (R$ 50 OFF)",
                                DiscountType.FIXED_AMOUNT, 5000L, DiscountTrigger.DATE_RANGE,
                                LocalDate.now().minusDays(5), LocalDate.now().plusMonths(3), null)
                )
        ));

        // Academia Enterprise Mensal (R$ 399,90)
        ensurePrice(new PlanPriceDocument(
                "price_academia_enterprise_mensal",
                PlanInitializer.PLAN_ACADEMIA_ENTERPRISE,
                "Academia Enterprise Mensal",
                BillingCycle.MONTHLY,
                39990L,
                List.of()
        ));
    }

    private void ensurePrice(PlanPriceDocument price) {
        if (!planPriceRepository.existsById(price.getId())) {
            planPriceRepository.save(price);
            log.info("Tabela de Preço inicializada: {} ({}) - R$ {}", price.getName(), price.getId(),
                    String.format("%.2f", price.getPriceCents() / 100.0));
        }
    }
}
