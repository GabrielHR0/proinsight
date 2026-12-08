package com.prosup.proinsight.infrastructure.persistence.document;

import com.prosup.proinsight.domain.enums.BillingCycle;

import java.time.Instant;

public class PriceSnapshot {

    private String priceId;
    private String planId;
    private BillingCycle billingCycle;
    private long basePriceCents;
    private long finalPriceCents;
    private long discountCentsApplied;
    private String appliedDiscountRuleName;
    private Instant purchasedAt;
    private Instant expiresAt;

    public PriceSnapshot() {
    }

    public PriceSnapshot(String priceId, String planId, BillingCycle billingCycle, long basePriceCents,
                         long finalPriceCents, long discountCentsApplied, String appliedDiscountRuleName,
                         Instant purchasedAt, Instant expiresAt) {
        this.priceId = priceId;
        this.planId = planId;
        this.billingCycle = billingCycle;
        this.basePriceCents = basePriceCents;
        this.finalPriceCents = finalPriceCents;
        this.discountCentsApplied = discountCentsApplied;
        this.appliedDiscountRuleName = appliedDiscountRuleName;
        this.purchasedAt = purchasedAt;
        this.expiresAt = expiresAt;
    }

    public String getPriceId() {
        return priceId;
    }

    public void setPriceId(String priceId) {
        this.priceId = priceId;
    }

    public String getPlanId() {
        return planId;
    }

    public void setPlanId(String planId) {
        this.planId = planId;
    }

    public BillingCycle getBillingCycle() {
        return billingCycle;
    }

    public void setBillingCycle(BillingCycle billingCycle) {
        this.billingCycle = billingCycle;
    }

    public long getBasePriceCents() {
        return basePriceCents;
    }

    public void setBasePriceCents(long basePriceCents) {
        this.basePriceCents = basePriceCents;
    }

    public long getFinalPriceCents() {
        return finalPriceCents;
    }

    public void setFinalPriceCents(long finalPriceCents) {
        this.finalPriceCents = finalPriceCents;
    }

    public long getDiscountCentsApplied() {
        return discountCentsApplied;
    }

    public void setDiscountCentsApplied(long discountCentsApplied) {
        this.discountCentsApplied = discountCentsApplied;
    }

    public String getAppliedDiscountRuleName() {
        return appliedDiscountRuleName;
    }

    public void setAppliedDiscountRuleName(String appliedDiscountRuleName) {
        this.appliedDiscountRuleName = appliedDiscountRuleName;
    }

    public Instant getPurchasedAt() {
        return purchasedAt;
    }

    public void setPurchasedAt(Instant purchasedAt) {
        this.purchasedAt = purchasedAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }
}
