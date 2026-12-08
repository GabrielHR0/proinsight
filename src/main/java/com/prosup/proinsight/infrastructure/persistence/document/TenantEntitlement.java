package com.prosup.proinsight.infrastructure.persistence.document;

import java.time.Instant;
import java.util.Objects;

public class TenantEntitlement {
    private String featureKey;
    private Long limitValue;
    private EntitlementSource source;
    private Instant expiresAt;

    public boolean isExpired(Instant now) {
        return expiresAt != null && expiresAt.isBefore(now);
    }

    public TenantEntitlement() {
    }

    public TenantEntitlement(String featureKey, Long limitValue, EntitlementSource source, Instant expiresAt) {
        this.featureKey = featureKey;
        this.limitValue = limitValue;
        this.source = source;
        this.expiresAt = expiresAt;
    }

    public String getFeatureKey() {
        return featureKey;
    }

    public void setFeatureKey(String featureKey) {
        this.featureKey = featureKey;
    }

    public Long getLimitValue() {
        return limitValue;
    }

    public void setLimitValue(Long limitValue) {
        this.limitValue = limitValue;
    }

    public EntitlementSource getSource() {
        return source;
    }

    public void setSource(EntitlementSource source) {
        this.source = source;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        TenantEntitlement that = (TenantEntitlement) o;
        return Objects.equals(featureKey, that.featureKey) && source == that.source;
    }

    @Override
    public int hashCode() {
        return Objects.hash(featureKey, source);
    }
}
