package com.prosup.proinsight.infrastructure.persistence.document;

import com.prosup.proinsight.domain.enums.BillingCycle;
import com.prosup.proinsight.domain.enums.DiscountTrigger;
import com.prosup.proinsight.domain.enums.DiscountType;
import com.prosup.proinsight.domain.model.PriceCalculationResult;
import com.prosup.proinsight.domain.model.PricingContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PlanPriceCalculationTest {

    @Test
    @DisplayName("Calcula preço sem desconto quando nenhuma regra é aplicável")
    void calculaSemDesconto() {
        PlanPriceDocument price = new PlanPriceDocument(
                "price_pro", "personal_pro", "Pro Mensal", BillingCycle.MONTHLY, 8990L, List.of()
        );

        PriceCalculationResult result = price.calculateFinalPrice(PricingContext.ofStandard());

        assertThat(result.basePriceCents()).isEqualTo(8990L);
        assertThat(result.discountCentsApplied()).isEqualTo(0L);
        assertThat(result.finalPriceCents()).isEqualTo(8990L);
        assertThat(result.hasDiscount()).isFalse();
    }

    @Test
    @DisplayName("Aplica desconto de primeira compra (PERCENTAGE) com sucesso")
    void aplicaDescontoPrimeiraCompra() {
        DiscountRule rule = new DiscountRule("rule_1", "20% OFF 1ª compra",
                DiscountType.PERCENTAGE, 20L, DiscountTrigger.FIRST_PURCHASE);

        PlanPriceDocument price = new PlanPriceDocument(
                "price_pro", "personal_pro", "Pro Mensal", BillingCycle.MONTHLY, 10000L, List.of(rule)
        );

        // Usuário em primeira compra
        PriceCalculationResult res1 = price.calculateFinalPrice(PricingContext.ofFirstPurchase());
        assertThat(res1.discountCentsApplied()).isEqualTo(2000L);
        assertThat(res1.finalPriceCents()).isEqualTo(8000L);
        assertThat(res1.appliedDiscountRuleName()).isEqualTo("20% OFF 1ª compra");

        // Usuário que já comprou antes
        PriceCalculationResult res2 = price.calculateFinalPrice(PricingContext.ofStandard());
        assertThat(res2.hasDiscount()).isFalse();
        assertThat(res2.finalPriceCents()).isEqualTo(10000L);
    }

    @Test
    @DisplayName("Aplica desconto de cupom (FIXED_AMOUNT) somente quando o código é correto")
    void aplicaDescontoCupom() {
        DiscountRule rule = new DiscountRule("rule_cupom", "Cupom VIP R$ 30 OFF",
                DiscountType.FIXED_AMOUNT, 3000L, DiscountTrigger.COUPON,
                LocalDate.now().minusDays(1), LocalDate.now().plusDays(10), "VIP30");

        PlanPriceDocument price = new PlanPriceDocument(
                "price_pro", "personal_pro", "Pro Mensal", BillingCycle.MONTHLY, 8990L, List.of(rule)
        );

        // Cupom correto (case insensitive)
        PriceCalculationResult resValido = price.calculateFinalPrice(PricingContext.ofCoupon("vip30"));
        assertThat(resValido.discountCentsApplied()).isEqualTo(3000L);
        assertThat(resValido.finalPriceCents()).isEqualTo(5990L);

        // Cupom errado
        PriceCalculationResult resInvalido = price.calculateFinalPrice(PricingContext.ofCoupon("ERRADO"));
        assertThat(resInvalido.hasDiscount()).isFalse();
        assertThat(resInvalido.finalPriceCents()).isEqualTo(8990L);
    }

    @Test
    @DisplayName("Não aplica desconto por data expirada")
    void naoAplicaDescontoDataExpirada() {
        DiscountRule ruleExpirada = new DiscountRule("rule_black", "Black Friday",
                DiscountType.PERCENTAGE, 50L, DiscountTrigger.DATE_RANGE,
                LocalDate.of(2025, 11, 20), LocalDate.of(2025, 11, 30), null);

        PlanPriceDocument price = new PlanPriceDocument(
                "price_pro", "personal_pro", "Pro Mensal", BillingCycle.MONTHLY, 8990L, List.of(ruleExpirada)
        );

        PriceCalculationResult res = price.calculateFinalPrice(PricingContext.ofStandard());
        assertThat(res.hasDiscount()).isFalse();
        assertThat(res.finalPriceCents()).isEqualTo(8990L);
    }

    @Test
    @DisplayName("Seleciona a regra mais vantajosa quando múltiplas regras são aplicáveis")
    void selecionaMelhorRegraEntreMultiplas() {
        DiscountRule rule1 = new DiscountRule("rule_10", "10% OFF",
                DiscountType.PERCENTAGE, 10L, DiscountTrigger.FIRST_PURCHASE);
        DiscountRule rule2 = new DiscountRule("rule_25", "25% OFF",
                DiscountType.PERCENTAGE, 25L, DiscountTrigger.FIRST_PURCHASE);

        PlanPriceDocument price = new PlanPriceDocument(
                "price_pro", "personal_pro", "Pro Mensal", BillingCycle.MONTHLY, 10000L, List.of(rule1, rule2)
        );

        PriceCalculationResult res = price.calculateFinalPrice(PricingContext.ofFirstPurchase());
        assertThat(res.discountCentsApplied()).isEqualTo(2500L);
        assertThat(res.finalPriceCents()).isEqualTo(7500L);
        assertThat(res.appliedDiscountRuleId()).isEqualTo("rule_25");
    }
}
