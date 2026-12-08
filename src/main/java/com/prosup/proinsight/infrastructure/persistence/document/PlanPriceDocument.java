package com.prosup.proinsight.infrastructure.persistence.document;

import com.prosup.proinsight.domain.enums.BillingCycle;
import com.prosup.proinsight.domain.model.PriceCalculationResult;
import com.prosup.proinsight.domain.model.PricingContext;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Document(collection = "plan_prices")
public class PlanPriceDocument {

    @Id
    private String id;

    @Indexed
    private String planId;

    private String name;

    private BillingCycle billingCycle = BillingCycle.MONTHLY;

    private long priceCents;

    private String currency = "BRL";

    private boolean active = true;

    private LocalDate validFrom;

    private LocalDate validTo;

    private List<DiscountRule> discountRules = new ArrayList<>();

    @CreatedDate
    private Instant createdAt;

    @LastModifiedDate
    private Instant updatedAt;

    public PlanPriceDocument() {
    }

    public PlanPriceDocument(String id, String planId, String name, BillingCycle billingCycle,
                             long priceCents, List<DiscountRule> discountRules) {
        this.id = id;
        this.planId = planId;
        this.name = name;
        this.billingCycle = billingCycle != null ? billingCycle : BillingCycle.MONTHLY;
        this.priceCents = priceCents;
        this.currency = "BRL";
        this.active = true;
        this.discountRules = discountRules != null ? new ArrayList<>(discountRules) : new ArrayList<>();
    }

    /**
     * Calcula o preço final considerando o contexto da compra (data, primeira compra, cupom).
     * Seleciona a regra de desconto aplicável que concede o maior benefício econômico ao cliente.
     */
    public boolean isCurrentlyValid(LocalDate referenceDate) {
        if (!active) return false;
        LocalDate date = referenceDate != null ? referenceDate : LocalDate.now();
        if (validFrom != null && date.isBefore(validFrom)) return false;
        if (validTo != null && date.isAfter(validTo)) return false;
        return true;
    }

    public PriceCalculationResult calculateFinalPrice(PricingContext context) {
        if (priceCents <= 0) {
            return PriceCalculationResult.withoutDiscount(0L);
        }

        PricingContext ctx = context != null ? context : PricingContext.ofStandard();

        DiscountRule bestRule = null;
        long maxDiscount = 0L;

        if (discountRules != null) {
            for (DiscountRule rule : discountRules) {
                if (rule != null && rule.isApplicable(ctx)) {
                    long discount = rule.calculateDiscountCents(priceCents);
                    if (discount > maxDiscount) {
                        maxDiscount = discount;
                        bestRule = rule;
                    }
                }
            }
        }

        if (bestRule != null && maxDiscount > 0) {
            long finalPrice = Math.max(0L, priceCents - maxDiscount);
            return new PriceCalculationResult(
                    priceCents,
                    maxDiscount,
                    finalPrice,
                    bestRule.getId(),
                    bestRule.getName()
            );
        }

        return PriceCalculationResult.withoutDiscount(priceCents);
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getPlanId() {
        return planId;
    }

    public void setPlanId(String planId) {
        this.planId = planId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public BillingCycle getBillingCycle() {
        return billingCycle;
    }

    public void setBillingCycle(BillingCycle billingCycle) {
        this.billingCycle = billingCycle;
    }

    public long getPriceCents() {
        return priceCents;
    }

    public void setPriceCents(long priceCents) {
        this.priceCents = priceCents;
    }

    public String getCurrency() {
        return currency;
    }

    public void setCurrency(String currency) {
        this.currency = currency;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public LocalDate getValidFrom() {
        return validFrom;
    }

    public void setValidFrom(LocalDate validFrom) {
        this.validFrom = validFrom;
    }

    public LocalDate getValidTo() {
        return validTo;
    }

    public void setValidTo(LocalDate validTo) {
        this.validTo = validTo;
    }

    public List<DiscountRule> getDiscountRules() {
        return discountRules;
    }

    public void setDiscountRules(List<DiscountRule> discountRules) {
        this.discountRules = discountRules != null ? discountRules : new ArrayList<>();
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}
