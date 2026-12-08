package com.prosup.proinsight.infrastructure.persistence.document;

import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

@Document(collection = "plans")
public class PlanDocument {

    @Id
    private String id;

    private String name;

    private String description;

    private TenantType targetType;

    private long priceCents;

    private int durationDays = 30;

    private boolean active = true;

    /**
     * Mapa de feature_key -> limit_value.
     * Valor null indica limite ilimitado (ou feature booleana ativa).
     */
    private Map<String, Long> grants = new HashMap<>();

    @CreatedDate
    private Instant createdAt;

    @LastModifiedDate
    private Instant updatedAt;

    public PlanDocument() {
    }

    public PlanDocument(String id, String name, String description, TenantType targetType,
                        long priceCents, int durationDays, Map<String, Long> grants) {
        this.id = id;
        this.name = name;
        this.description = description;
        this.targetType = targetType;
        this.priceCents = priceCents;
        this.durationDays = durationDays;
        this.active = true;
        this.grants = grants != null ? new HashMap<>(grants) : new HashMap<>();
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

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public TenantType getTargetType() {
        return targetType;
    }

    public void setTargetType(TenantType targetType) {
        this.targetType = targetType;
    }

    public long getPriceCents() {
        return priceCents;
    }

    public void setPriceCents(long priceCents) {
        this.priceCents = priceCents;
    }

    public int getDurationDays() {
        return durationDays;
    }

    public void setDurationDays(int durationDays) {
        this.durationDays = durationDays;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public Map<String, Long> getGrants() {
        return grants;
    }

    public void setGrants(Map<String, Long> grants) {
        this.grants = grants;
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
