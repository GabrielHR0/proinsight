package com.prosup.proinsight.api.controller.api.v1;

import com.prosup.proinsight.api.annotation.Audited;
import com.prosup.proinsight.api.dto.request.PlanRequest;
import com.prosup.proinsight.api.dto.response.PageResponse;
import com.prosup.proinsight.api.pagination.PageQuery;
import com.prosup.proinsight.api.pagination.PaginationSupport;
import com.prosup.proinsight.infrastructure.persistence.document.PlanDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantType;
import com.prosup.proinsight.infrastructure.persistence.repository.PlanRepository;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.HashMap;
import java.util.List;
import java.util.NoSuchElementException;

@RestController
@RequestMapping("/plans")
public class PlanController {

    private final PlanRepository planRepository;

    public PlanController(PlanRepository planRepository) {
        this.planRepository = planRepository;
    }

    @GetMapping
    public ResponseEntity<PageResponse<PlanDocument>> listPlans(
            @RequestParam(required = false) TenantType type,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer page) {
        List<PlanDocument> plans = type != null
                ? planRepository.findByTargetTypeAndActiveTrue(type)
                : planRepository.findByActiveTrue();
        return ResponseEntity.ok(PaginationSupport.page(plans, PageQuery.of(size, cursor, page)));
    }

    @GetMapping("/{planKey}")
    public ResponseEntity<PlanDocument> getPlan(@PathVariable String planKey) {
        PlanDocument plan = planRepository.findByIdAndActiveTrue(planKey)
                .orElseThrow(() -> new NoSuchElementException("Plano não encontrado: " + planKey));
        return ResponseEntity.ok(plan);
    }

    @PostMapping
    @Audited
    @PreAuthorize("hasAuthority('SUPER_ADMIN')")
    public ResponseEntity<PlanDocument> createPlan(@Valid @RequestBody PlanRequest request) {
        if (planRepository.existsById(request.id())) {
            throw new IllegalArgumentException("Já existe um plano com o identificador: " + request.id());
        }
        PlanDocument doc = new PlanDocument(
                request.id(),
                request.name(),
                request.description(),
                request.targetType(),
                request.priceCents(),
                request.durationDays() > 0 ? request.durationDays() : 30,
                request.grants() != null ? new HashMap<>(request.grants()) : new HashMap<>()
        );
        doc.setActive(request.active());
        PlanDocument saved = planRepository.save(doc);
        return ResponseEntity.created(URI.create("/plans/" + saved.getId())).body(saved);
    }

    @PutMapping("/{planKey}")
    @Audited
    @PreAuthorize("hasAuthority('SUPER_ADMIN')")
    public ResponseEntity<PlanDocument> updatePlan(@PathVariable String planKey,
                                                   @Valid @RequestBody PlanRequest request) {
        PlanDocument existing = planRepository.findById(planKey)
                .orElseThrow(() -> new NoSuchElementException("Plano não encontrado: " + planKey));

        existing.setName(request.name());
        existing.setDescription(request.description());
        existing.setTargetType(request.targetType());
        existing.setPriceCents(request.priceCents());
        existing.setDurationDays(request.durationDays() > 0 ? request.durationDays() : 30);
        existing.setActive(request.active());
        existing.setGrants(request.grants() != null ? new HashMap<>(request.grants()) : new HashMap<>());

        return ResponseEntity.ok(planRepository.save(existing));
    }

    @DeleteMapping("/{planKey}")
    @Audited
    @PreAuthorize("hasAuthority('SUPER_ADMIN')")
    public ResponseEntity<Void> deletePlan(@PathVariable String planKey) {
        PlanDocument existing = planRepository.findById(planKey)
                .orElseThrow(() -> new NoSuchElementException("Plano não encontrado: " + planKey));
        existing.setActive(false);
        planRepository.save(existing);
        return ResponseEntity.noContent().build();
    }
}
