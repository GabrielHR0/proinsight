package com.prosup.proinsight.service;

import com.prosup.proinsight.api.dto.request.OnboardingAcademiaRequest;
import com.prosup.proinsight.api.dto.request.OnboardingPersonalRequest;
import com.prosup.proinsight.api.dto.request.TenantRequest;
import com.prosup.proinsight.api.dto.response.LoginResponse;
import com.prosup.proinsight.api.dto.response.OnboardingResponse;
import com.prosup.proinsight.api.dto.response.TenantResponse;
import com.prosup.proinsight.infrastructure.persistence.document.TenantType;
import com.prosup.proinsight.infrastructure.persistence.document.UserDocument;
import com.prosup.proinsight.infrastructure.persistence.repository.UserRepository;
import org.springframework.stereotype.Service;

import java.util.NoSuchElementException;

@Service
public class OnboardingService {

    private final TenantService tenantService;
    private final TenantInviteService tenantInviteService;
    private final UserRepository userRepository;
    private final AuthTokenService authTokenService;

    public OnboardingService(TenantService tenantService,
                             TenantInviteService tenantInviteService,
                             UserRepository userRepository,
                             AuthTokenService authTokenService) {
        this.tenantService = tenantService;
        this.tenantInviteService = tenantInviteService;
        this.userRepository = userRepository;
        this.authTokenService = authTokenService;
    }

    public OnboardingResponse createAcademia(String userId, OnboardingAcademiaRequest request) {
        TenantRequest tenantRequest = new TenantRequest(
                request.getName().trim(),
                request.getDocumentNumber(),
                request.getRazaoSocial(),
                TenantType.ACADEMIA,
                request.getEmail(),
                request.getTelefone(),
                request.getEndereco(),
                null,
                null,
                null
        );
        TenantResponse tenant = tenantService.create(userId, tenantRequest);
        LoginResponse auth = issueFreshTokens(userId);
        return new OnboardingResponse(tenant, auth);
    }

    public OnboardingResponse createPersonal(String userId, OnboardingPersonalRequest request) {
        UserDocument user = userRepository.findById(userId)
                .orElseThrow(() -> new NoSuchElementException("Usuário não encontrado: " + userId));

        String resolvedName = (request != null && request.name() != null && !request.name().isBlank())
                ? request.name().trim()
                : "Personal - " + user.getUserName();

        TenantRequest tenantRequest = new TenantRequest(
                resolvedName,
                null,
                null,
                TenantType.PERSONAL_AUTONOMO
        );
        TenantResponse tenant = tenantService.create(userId, tenantRequest);
        LoginResponse auth = issueFreshTokens(userId);
        return new OnboardingResponse(tenant, auth);
    }

    public OnboardingResponse joinByInvite(String userId, String code) {
        TenantResponse tenant = tenantInviteService.acceptInvite(userId, code);
        LoginResponse auth = issueFreshTokens(userId);
        return new OnboardingResponse(tenant, auth);
    }

    private LoginResponse issueFreshTokens(String userId) {
        UserDocument updatedUser = userRepository.findById(userId)
                .orElseThrow(() -> new NoSuchElementException("Usuário não encontrado: " + userId));
        return authTokenService.issueTokens(updatedUser);
    }
}
