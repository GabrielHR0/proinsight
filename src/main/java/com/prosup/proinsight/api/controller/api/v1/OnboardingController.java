package com.prosup.proinsight.api.controller.api.v1;

import com.prosup.proinsight.api.annotation.Audited;
import com.prosup.proinsight.api.dto.request.JoinInviteRequest;
import com.prosup.proinsight.api.dto.request.OnboardingAcademiaRequest;
import com.prosup.proinsight.api.dto.request.OnboardingPersonalRequest;
import com.prosup.proinsight.api.dto.response.OnboardingResponse;
import com.prosup.proinsight.domain.model.CustomUserDetails;
import com.prosup.proinsight.service.OnboardingService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
@RequestMapping("/onboarding")
public class OnboardingController {

    private final OnboardingService onboardingService;

    public OnboardingController(OnboardingService onboardingService) {
        this.onboardingService = onboardingService;
    }

    @PostMapping("/academia")
    @Audited
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<OnboardingResponse> createAcademia(
            @Valid @RequestBody OnboardingAcademiaRequest request) {
        OnboardingResponse response = onboardingService.createAcademia(currentUserId(), request);
        return ResponseEntity
                .created(URI.create("/api/v1/tenants/" + response.tenant().id()))
                .body(response);
    }

    @PostMapping("/personal")
    @Audited
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<OnboardingResponse> createPersonal(
            @Valid @RequestBody(required = false) OnboardingPersonalRequest request) {
        OnboardingResponse response = onboardingService.createPersonal(currentUserId(), request);
        return ResponseEntity
                .created(URI.create("/api/v1/tenants/" + response.tenant().id()))
                .body(response);
    }

    @PostMapping("/join")
    @Audited
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<OnboardingResponse> joinByInvite(
            @Valid @RequestBody JoinInviteRequest request) {
        OnboardingResponse response = onboardingService.joinByInvite(currentUserId(), request.code());
        return ResponseEntity.ok(response);
    }

    private String currentUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null
                && authentication.getPrincipal() instanceof CustomUserDetails userDetails
                && userDetails.getUser() != null
                && userDetails.getUser().getId() != null) {
            return userDetails.getUser().getId();
        }
        throw new InsufficientAuthenticationException("Autenticação de usuário necessária");
    }
}
