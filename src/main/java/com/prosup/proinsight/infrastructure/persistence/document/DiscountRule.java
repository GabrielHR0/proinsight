package com.prosup.proinsight.infrastructure.persistence.document;

import com.prosup.proinsight.domain.enums.DiscountTrigger;
import com.prosup.proinsight.domain.enums.DiscountType;
import com.prosup.proinsight.domain.model.PricingContext;

import java.time.LocalDate;
import java.util.Objects;

public class DiscountRule {

    private String id;
    private String name;
    private DiscountType type;
    /**
     * Se type == PERCENTAGE, value representa a porcentagem (ex: 20 para 20%).
     * Se type == FIXED_AMOUNT, value representa o valor do desconto em centavos (ex: 2000 para R$ 20,00).
     */
    private long value;
    private DiscountTrigger trigger;
    private LocalDate validFrom;
    private LocalDate validTo;
    private String couponCode;
    private boolean active = true;

    public DiscountRule() {
    }

    public DiscountRule(String id, String name, DiscountType type, long value, DiscountTrigger trigger) {
        this.id = id;
        this.name = name;
        this.type = type;
        this.value = value;
        this.trigger = trigger;
        this.active = true;
    }

    public DiscountRule(String id, String name, DiscountType type, long value, DiscountTrigger trigger,
                        LocalDate validFrom, LocalDate validTo, String couponCode) {
        this.id = id;
        this.name = name;
        this.type = type;
        this.value = value;
        this.trigger = trigger;
        this.validFrom = validFrom;
        this.validTo = validTo;
        this.couponCode = couponCode;
        this.active = true;
    }

    public boolean isApplicable(PricingContext context) {
        if (!active) {
            return false;
        }
        if (context == null) {
            return false;
        }

        LocalDate now = context.evaluationDate() != null ? context.evaluationDate() : LocalDate.now();

        if (validFrom != null && now.isBefore(validFrom)) {
            return false;
        }
        if (validTo != null && now.isAfter(validTo)) {
            return false;
        }

        if (trigger == null) {
            return false;
        }

        return switch (trigger) {
            case FIRST_PURCHASE -> context.isFirstPurchase();
            case DATE_RANGE -> true;
            case COUPON -> couponCode != null && couponCode.equalsIgnoreCase(context.couponCode());
        };
    }

    public long calculateDiscountCents(long basePriceCents) {
        if (basePriceCents <= 0 || value <= 0 || type == null) {
            return 0L;
        }
        return switch (type) {
            case PERCENTAGE -> {
                long discount = Math.round(basePriceCents * (value / 100.0));
                yield Math.min(discount, basePriceCents);
            }
            case FIXED_AMOUNT -> Math.min(value, basePriceCents);
        };
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public DiscountType getType() {
        return type;
    }

    public void setType(DiscountType type) {
        this.type = type;
    }

    public long getValue() {
        return value;
    }

    public void setValue(long value) {
        this.value = value;
    }

    public DiscountTrigger getTrigger() {
        return trigger;
    }

    public void setTrigger(DiscountTrigger trigger) {
        this.trigger = trigger;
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

    public String getCouponCode() {
        return couponCode;
    }

    public void setCouponCode(String couponCode) {
        this.couponCode = couponCode;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        DiscountRule that = (DiscountRule) o;
        return Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}
