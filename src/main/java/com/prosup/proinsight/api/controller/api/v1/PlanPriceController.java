package com.prosup.proinsight.api.controller.api.v1;

import com.prosup.proinsight.api.annotation.Audited;
import com.prosup.proinsight.api.dto.request.PlanPriceRequest;
import com.prosup.proinsight.api.dto.response.PageResponse;
import com.prosup.proinsight.api.pagination.PageQuery;
import com.prosup.proinsight.api.pagination.PaginationSupport;
import com.prosup.proinsight.config.TenantContext;
import com.prosup.proinsight.domain.model.CustomUserDetails;
import com.prosup.proinsight.domain.model.PriceCalculationResult;
import com.prosup.proinsight.domain.model.PricingContext;
import com.prosup.proinsight.infrastructure.persistence.document.PlanPriceDocument;
import com.prosup.proinsight.infrastructure.persistence.repository.PlanPriceRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.TenantRepository;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import java.util.NoSuchElementException;

@RestController
@RequestMapping("/prices")
public class PlanPriceController {

    private final PlanPriceRepository planPriceRepository;
    private final TenantRepository tenantRepository;

    public PlanPriceController(PlanPriceRepository planPriceRepository,
                               TenantRepository tenantRepository) {
        this.planPriceRepository = planPriceRepository;
        this.tenantRepository = tenantRepository;
    }

    @GetMapping("/plan/{planKey}")
    public ResponseEntity<PageResponse<PlanPriceDocument>> listPricesByPlan(
            @PathVariable String planKey,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer page) {
        return ResponseEntity.ok(PaginationSupport.page(
                planPriceRepository.findByPlanIdAndActiveTrue(planKey),
                PageQuery.of(size, cursor, page)));
    }

    @GetMapping("/{priceId}")
    public ResponseEntity<PlanPriceDocument> getPrice(@PathVariable String priceId) {
        PlanPriceDocument price = planPriceRepository.findByIdAndActiveTrue(priceId)
                .orElseThrow(() -> new NoSuchElementException("Preço não encontrado: " + priceId));
        return ResponseEntity.ok(price);
    }

    @PostMapping("/{priceId}/calculate")
    public ResponseEntity<PriceCalculationResult> calculatePrice(
            @PathVariable String priceId,
            @RequestParam(required = false) String tenantId,
            @RequestParam(required = false) String couponCode
    ) {
        PlanPriceDocument price = planPriceRepository.findByIdAndActiveTrue(priceId)
                .orElseThrow(() -> new NoSuchElementException("Preço não encontrado: " + priceId));

        boolean isFirstPurchase = false;
        if (tenantId != null && !tenantId.isBlank()) {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth == null || !auth.isAuthenticated()
                    || auth instanceof AnonymousAuthenticationToken
                    || "anonymousUser".equals(auth.getPrincipal())) {
                throw new InsufficientAuthenticationException(
                        "Autenticação necessária para calcular preço com tenantId");
            }
            boolean isSuperAdmin = auth.getAuthorities().stream()
                    .anyMatch(a -> "SUPER_ADMIN".equals(a.getAuthority()));
            if (!isSuperAdmin) {
                String contextId = TenantContext.getAcademiaId();
                boolean hasTenant = auth.getPrincipal() instanceof CustomUserDetails cud
                        && cud.getAcademiaPermissoes() != null
                        && cud.getAcademiaPermissoes().containsKey(tenantId)
                        && !cud.getAcademiaPermissoes().get(tenantId).isEmpty();
                if (!hasTenant || (contextId != null && !contextId.isBlank() && !contextId.equals(tenantId))) {
                    throw new AccessDeniedException("Acesso negado ao tenant informado");
                }
            }
            isFirstPurchase = tenantRepository.findById(tenantId)
                    .map(t -> t.getPriceSnapshot() == null)
                    .orElse(false);
        }

        PricingContext ctx = new PricingContext(isFirstPurchase, LocalDate.now(), couponCode);
        return ResponseEntity.ok(price.calculateFinalPrice(ctx));
    }

    @PostMapping
    @Audited
    @PreAuthorize("hasAuthority('SUPER_ADMIN')")
    public ResponseEntity<PlanPriceDocument> createPrice(@Valid @RequestBody PlanPriceRequest request) {
        PlanPriceDocument doc = new PlanPriceDocument();
        if (request.id() != null && !request.id().isBlank()) {
            doc.setId(request.id().trim());
        }
        doc.setPlanId(request.planId().trim());
        doc.setName(request.name().trim());
        doc.setBillingCycle(request.billingCycle());
        doc.setPriceCents(request.priceCents());
        doc.setCurrency(request.currency() != null && !request.currency().isBlank()
                ? request.currency().trim() : "BRL");
        doc.setActive(request.active() != null ? request.active() : true);
        doc.setValidFrom(request.validFrom());
        doc.setValidTo(request.validTo());
        doc.setDiscountRules(request.discountRules());

        PlanPriceDocument saved = planPriceRepository.save(doc);
        return ResponseEntity.created(URI.create("/api/v1/prices/" + saved.getId())).body(saved);
    }

    @PutMapping("/{priceId}")
    @Audited
    @PreAuthorize("hasAuthority('SUPER_ADMIN')")
    public ResponseEntity<PlanPriceDocument> updatePrice(@PathVariable String priceId,
                                                         @Valid @RequestBody PlanPriceRequest request) {
        PlanPriceDocument existing = planPriceRepository.findById(priceId)
                .orElseThrow(() -> new NoSuchElementException("Preço não encontrado: " + priceId));

        existing.setPlanId(request.planId().trim());
        existing.setName(request.name().trim());
        existing.setBillingCycle(request.billingCycle());
        existing.setPriceCents(request.priceCents());
        existing.setCurrency(request.currency() != null && !request.currency().isBlank()
                ? request.currency().trim() : existing.getCurrency());
        if (request.active() != null) {
            existing.setActive(request.active());
        }
        existing.setValidFrom(request.validFrom());
        existing.setValidTo(request.validTo());
        existing.setDiscountRules(request.discountRules());

        return ResponseEntity.ok(planPriceRepository.save(existing));
    }

    @DeleteMapping("/{priceId}")
    @Audited
    @PreAuthorize("hasAuthority('SUPER_ADMIN')")
    public ResponseEntity<Void> deletePrice(@PathVariable String priceId) {
        PlanPriceDocument price = planPriceRepository.findById(priceId)
                .orElseThrow(() -> new NoSuchElementException("Preço não encontrado: " + priceId));
        price.setActive(false);
        planPriceRepository.save(price);
        return ResponseEntity.noContent().build();
    }
}
