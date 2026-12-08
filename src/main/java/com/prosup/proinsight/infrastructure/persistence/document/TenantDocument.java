package com.prosup.proinsight.infrastructure.persistence.document;

import com.prosup.proinsight.domain.util.DocumentNumberUtils;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Document(collection = "tenants")
public class TenantDocument {

    @Id
    private String id;

    private TenantType type;

    private String name;

    @Indexed(unique = true, sparse = true)
    private String slug;

    @Indexed(unique = true, sparse = true)
    private String documentNumber;

    private String razaoSocial;

    @Indexed
    private String ownerId;

    private boolean active = true;

    private String activePlanKey;

    private TenantBranding branding = new TenantBranding();

    private TenantContact contact = new TenantContact();

    private TenantSettings settings = new TenantSettings();

    private Set<String> members = new HashSet<>();

    private Set<TenantEntitlement> tenantEntitlements = new HashSet<>();

    private Map<String, UsageCounter> usageCounters = new HashMap<>();

    private PriceSnapshot priceSnapshot;

    @CreatedDate
    private Instant createdAt;

    @LastModifiedDate
    private Instant updatedAt;

    public TenantDocument() {
    }

    public TenantDocument(String id, TenantType type, String name, String slug,
                          String documentNumber, String razaoSocial, String ownerId) {
        this.id = id;
        this.type = type;
        this.name = name;
        this.slug = slug;
        this.documentNumber = DocumentNumberUtils.normalizeDigits(documentNumber);
        this.razaoSocial = razaoSocial;
        this.ownerId = ownerId;
        this.active = true;
    }

    /**
     * Verifica se o tenant possui direito ativo (não expirado) para a feature informada.
     * Como os planos precisam ser comprados, um tenant recém-criado sem plano retorna false.
     */
    public boolean hasFeature(String featureKey, Instant now) {
        if (!this.active) return false;
        if (tenantEntitlements == null || featureKey == null) {
            return false;
        }
        return tenantEntitlements.stream()
                .anyMatch(e -> featureKey.equals(e.getFeatureKey()) && !e.isExpired(now));
    }

    /**
     * Calcula o limite efetivo somando todas as fontes ativas (PLAN + ADDON + OVERRIDE + TRIAL).
     * Retorna null se algum direito ativo conceder acesso ilimitado (limitValue == null ou < 0).
     * Retorna 0L se o tenant não possuir nenhum direito ativo para a feature.
     */
    public Long getEffectiveLimit(String featureKey, Instant now) {
        if (!hasFeature(featureKey, now)) {
            return 0L;
        }
        long total = 0L;
        for (TenantEntitlement e : tenantEntitlements) {
            if (featureKey.equals(e.getFeatureKey()) && !e.isExpired(now)) {
                if (e.getLimitValue() == null || e.getLimitValue() < 0) {
                    return null; // Ilimitado
                }
                total += e.getLimitValue();
            }
        }
        return total;
    }

    /**
     * Insere ou substitui o direito de uma feature/fonte.
     *
     * <p>{@link TenantEntitlement} usa (featureKey, source) como identidade no
     * {@link Set}. Um {@code add} simples descartaria silenciosamente uma
     * atualização de limite/expiração; aqui a versão anterior é removida antes
     * da inserção, garantindo semântica de upsert.</p>
     */
    public void addOrReplaceEntitlement(TenantEntitlement entitlement) {
        if (entitlement == null
                || entitlement.getFeatureKey() == null
                || entitlement.getSource() == null) {
            return;
        }
        if (tenantEntitlements == null) {
            tenantEntitlements = new HashSet<>();
        }
        tenantEntitlements.removeIf(e -> Objects.equals(e.getFeatureKey(), entitlement.getFeatureKey())
                && e.getSource() == entitlement.getSource());
        tenantEntitlements.add(entitlement);
    }

    /**
     * Verifica se o tenant possui plano/direito ativo para a feature e saldo disponível na quota.
     */
    public boolean canConsumeQuota(String featureKey, Instant now) {
        if (!hasFeature(featureKey, now)) {
            return false;
        }
        Long limit = getEffectiveLimit(featureKey, now);
        if (limit == null) {
            return true; // Ilimitado
        }
        UsageCounter counter = usageCounters != null ? usageCounters.get(featureKey) : null;
        if (counter != null) {
            counter.checkAndResetPeriod(LocalDate.now());
        }
        long used = counter != null ? counter.getUsed() : 0L;
        return used < limit;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public TenantType getType() {
        return type;
    }

    public void setType(TenantType type) {
        this.type = type;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getSlug() {
        return slug;
    }

    public void setSlug(String slug) {
        this.slug = slug;
    }

    public String getDocumentNumber() {
        return documentNumber;
    }

    public void setDocumentNumber(String documentNumber) {
        this.documentNumber = DocumentNumberUtils.normalizeDigits(documentNumber);
    }

    public String getRazaoSocial() {
        return razaoSocial;
    }

    public void setRazaoSocial(String razaoSocial) {
        this.razaoSocial = razaoSocial;
    }

    public String getOwnerId() {
        return ownerId;
    }

    public void setOwnerId(String ownerId) {
        this.ownerId = ownerId;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public String getActivePlanKey() {
        return activePlanKey;
    }

    public void setActivePlanKey(String activePlanKey) {
        this.activePlanKey = activePlanKey;
    }

    public TenantBranding getBranding() {
        return branding;
    }

    public void setBranding(TenantBranding branding) {
        this.branding = branding;
    }

    public TenantContact getContact() {
        return contact;
    }

    public void setContact(TenantContact contact) {
        this.contact = contact;
    }

    public TenantSettings getSettings() {
        return settings;
    }

    public void setSettings(TenantSettings settings) {
        this.settings = settings;
    }

    public Set<String> getMembers() {
        return members;
    }

    public void setMembers(Set<String> members) {
        this.members = members;
    }

    public Set<TenantEntitlement> getTenantEntitlements() {
        return tenantEntitlements;
    }

    public void setTenantEntitlements(Set<TenantEntitlement> tenantEntitlements) {
        this.tenantEntitlements = tenantEntitlements;
    }

    public Map<String, UsageCounter> getUsageCounters() {
        return usageCounters;
    }

    public void setUsageCounters(Map<String, UsageCounter> usageCounters) {
        this.usageCounters = usageCounters;
    }

    public PriceSnapshot getPriceSnapshot() {
        return priceSnapshot;
    }

    public void setPriceSnapshot(PriceSnapshot priceSnapshot) {
        this.priceSnapshot = priceSnapshot;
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
