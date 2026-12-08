package com.prosup.proinsight.service;

import com.prosup.proinsight.config.TenantContext;
import com.prosup.proinsight.domain.enums.FeatureKey;
import com.prosup.proinsight.infrastructure.persistence.document.TenantDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantType;
import com.prosup.proinsight.infrastructure.persistence.document.UsageCounter;
import com.prosup.proinsight.infrastructure.persistence.repository.TenantRepository;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;

/**
 * Bean SpEL (@entitlement) para governança e verificação de regras de negócio
 * e limites de planos SaaS nas expressões de segurança @PreAuthorize e serviços.
 *
 * Exemplo de uso em controllers:
 * {@code @PreAuthorize("hasAuthority('CLIENTES_CRIAR') and @entitlement.canConsumeQuota(#request.academiaId, 'clientes')")}
 * {@code @PreAuthorize("hasAuthority('AVALIACOES_CRIAR') and @entitlement.canConsumeQuota('avaliacoes_mes')")}
 */
@Component("entitlement")
public class EntitlementService {

    private final TenantRepository tenantRepository;

    public EntitlementService(TenantRepository tenantRepository) {
        this.tenantRepository = tenantRepository;
    }

    /**
     * Verifica se o tenant ativo no contexto possui o direito informado.
     */
    public boolean hasFeature(String featureKey) {
        return hasFeature(resolveEffectiveTenantId(null), featureKey);
    }

    public boolean hasFeature(FeatureKey feature) {
        return feature != null && hasFeature(feature.getKey());
    }

    /**
     * Verifica se o tenant informado possui o direito informado e não expirado.
     */
    public boolean hasFeature(String tenantId, String featureKey) {
        String effectiveId = resolveEffectiveTenantId(tenantId);
        if (effectiveId == null || featureKey == null) {
            return false;
        }
        return findTenant(effectiveId)
                .map(tenant -> tenant.hasFeature(featureKey, Instant.now()))
                .orElse(false);
    }

    public boolean hasFeature(String tenantId, FeatureKey feature) {
        return feature != null && hasFeature(tenantId, feature.getKey());
    }

    /**
     * Verifica se o tenant ativo possui plano/direito ativo e saldo disponível na cota.
     */
    public boolean canConsumeQuota(String featureKey) {
        return canConsumeQuota(resolveEffectiveTenantId(null), featureKey);
    }

    public boolean canConsumeQuota(FeatureKey feature) {
        return feature != null && canConsumeQuota(feature.getKey());
    }

    /**
     * Verifica se o tenant informado possui plano/direito ativo e saldo disponível na cota.
     */
    public boolean canConsumeQuota(String tenantId, String featureKey) {
        String effectiveId = resolveEffectiveTenantId(tenantId);
        if (effectiveId == null || featureKey == null) {
            return false;
        }
        return findTenant(effectiveId)
                .map(tenant -> tenant.canConsumeQuota(featureKey, Instant.now()))
                .orElse(false);
    }

    public boolean canConsumeQuota(String tenantId, FeatureKey feature) {
        return feature != null && canConsumeQuota(tenantId, feature.getKey());
    }

    /**
     * Verifica se o tenant pode adicionar mais membros de equipe (seats).
     */
    public boolean canAddSeat(String tenantId) {
        String effectiveId = resolveEffectiveTenantId(tenantId);
        if (effectiveId == null) {
            return false;
        }
        return findTenant(effectiveId)
                .map(tenant -> {
                    if (!tenant.isActive() || tenant.getType() == TenantType.PERSONAL_AUTONOMO) {
                        return false;
                    }
                    Instant now = Instant.now();
                    if (!tenant.hasFeature(FeatureKey.SEATS.getKey(), now)) {
                        return false;
                    }
                    Long limit = tenant.getEffectiveLimit(FeatureKey.SEATS.getKey(), now);
                    if (limit == null) {
                        return true; // Ilimitado
                    }
                    if (limit <= 1) {
                        return false;
                    }
                    int currentMembers = tenant.getMembers() != null ? tenant.getMembers().size() : 0;
                    return currentMembers < limit;
                })
                .orElse(false);
    }

    /**
     * Retorna o limite efetivo para a feature no tenant.
     * Retorna null se ilimitado, ou 0L se não possuir a feature.
     */
    public Long getEffectiveLimit(String tenantId, String featureKey) {
        String effectiveId = resolveEffectiveTenantId(tenantId);
        if (effectiveId == null || featureKey == null) {
            return 0L;
        }
        return findTenant(effectiveId)
                .map(tenant -> tenant.getEffectiveLimit(featureKey, Instant.now()))
                .orElse(0L);
    }

    /**
     * Retorna o saldo restante na quota da feature (limite efetivo - utilizado).
     * Retorna null se ilimitado.
     */
    public Long getRemainingQuota(String tenantId, String featureKey) {
        String effectiveId = resolveEffectiveTenantId(tenantId);
        if (effectiveId == null || featureKey == null) {
            return 0L;
        }
        return findTenant(effectiveId)
                .map(tenant -> {
                    Instant now = Instant.now();
                    Long limit = tenant.getEffectiveLimit(featureKey, now);
                    if (limit == null) {
                        return null; // Ilimitado
                    }
                    UsageCounter counter = tenant.getUsageCounters() != null
                            ? tenant.getUsageCounters().get(featureKey) : null;
                    if (counter != null && counter.checkAndResetPeriod(LocalDate.now())) {
                        // Persiste o reset do ciclo para que leituras concorrentes não
                        // continuem enxergando o consumo do mês anterior.
                        tenantRepository.save(tenant);
                    }
                    long used = counter != null ? counter.getUsed() : 0L;
                    return Math.max(0L, limit - used);
                })
                .orElse(0L);
    }

    private Optional<TenantDocument> findTenant(String tenantId) {
        return tenantRepository.findById(tenantId);
    }

    private String resolveEffectiveTenantId(String explicitTenantId) {
        if (explicitTenantId != null && !explicitTenantId.isBlank()) {
            return explicitTenantId;
        }
        return TenantContext.getAcademiaId();
    }
}
