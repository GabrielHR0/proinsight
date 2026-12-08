package com.prosup.proinsight.service;

import com.prosup.proinsight.api.dto.request.RegisterRequest;
import com.prosup.proinsight.api.dto.response.LoginResponse;
import com.prosup.proinsight.bootstrap.PlanInitializer;
import com.prosup.proinsight.bootstrap.RoleInitializer;
import com.prosup.proinsight.domain.enums.FeatureKey;
import com.prosup.proinsight.domain.util.DocumentNumberUtils;
import com.prosup.proinsight.infrastructure.persistence.document.EntitlementSource;
import com.prosup.proinsight.infrastructure.persistence.document.TenantDocument;
import com.prosup.proinsight.infrastructure.persistence.document.TenantEntitlement;
import com.prosup.proinsight.infrastructure.persistence.document.TenantSettings;
import com.prosup.proinsight.infrastructure.persistence.document.TenantType;
import com.prosup.proinsight.infrastructure.persistence.document.UserDocument;
import com.prosup.proinsight.infrastructure.persistence.mapper.UserMapper;
import com.prosup.proinsight.infrastructure.persistence.repository.TenantRepository;
import com.prosup.proinsight.infrastructure.persistence.repository.UserRepository;
import com.prosup.proinsight.infrastructure.transaction.MongoTransactionExecutor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Set;
import java.util.UUID;

@Service
public class RegistrationService {

    private static final Logger log = LoggerFactory.getLogger(RegistrationService.class);

    private final UserRepository userRepository;
    private final TenantRepository tenantRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthTokenService authTokenService;
    private final MongoTransactionExecutor transactionExecutor;

    public RegistrationService(UserRepository userRepository,
                               TenantRepository tenantRepository,
                               PasswordEncoder passwordEncoder,
                               AuthTokenService authTokenService,
                               MongoTransactionExecutor transactionExecutor) {
        this.userRepository = userRepository;
        this.tenantRepository = tenantRepository;
        this.passwordEncoder = passwordEncoder;
        this.authTokenService = authTokenService;
        this.transactionExecutor = transactionExecutor;
    }

    public LoginResponse register(RegisterRequest request) {
        String normalizedCpf = DocumentNumberUtils.normalizeDigits(request.getCpf());
        String normalizedDoc = request.hasAcademia()
                ? DocumentNumberUtils.normalizeDigits(request.getDocumentNumber())
                : null;

        boolean emailDuplicado = userRepository.findByEmail(request.getEmail()).isPresent();
        boolean userNameDuplicado = userRepository.findByUserName(request.getUserName()).isPresent();
        boolean cpfDuplicado = normalizedCpf != null && userRepository.findByCpf(normalizedCpf).isPresent();
        boolean cnpjDuplicado = normalizedDoc != null && tenantRepository.existsByDocumentNumber(normalizedDoc);

        if (emailDuplicado || userNameDuplicado || cpfDuplicado || cnpjDuplicado) {
            throw new DuplicateKeyException(
                    "Conflito ao salvar dados. Verifique se já existe um registro com os mesmos dados.");
        }

        // BCrypt é caro e não deve manter uma transação aberta.
        String pwHash = passwordEncoder.encode(request.getPassword());

        RegistrationPersistResult persisted = transactionExecutor.execute(
                () -> persistRegistration(request, pwHash));

        LoginResponse response = authTokenService.issueTokens(persisted.user());

        log.info("Usuário registrado: {} (tenant={})",
                request.getEmail(), persisted.tenantId() != null ? persisted.tenantId() : "none");

        return response;
    }

    private RegistrationPersistResult persistRegistration(RegisterRequest request, String pwHash) {
        var userDoc = UserMapper.toDocument(request.getUserName(), request.getEmail(), pwHash, new HashMap<>());
        userDoc.setCref(request.getCref());
        userDoc.setCpf(DocumentNumberUtils.normalizeDigits(request.getCpf()));
        var savedUser = userRepository.save(userDoc);

        if (!request.hasTenant()) {
            return new RegistrationPersistResult(savedUser, null);
        }

        String tenantId = createTenant(savedUser.getId(), request);

        savedUser.putAcademiaRole(tenantId, Set.of(RoleInitializer.ROLE_ADMIN_ID));
        savedUser.addAcademiaId(tenantId);
        savedUser = userRepository.save(savedUser);

        return new RegistrationPersistResult(savedUser, tenantId);
    }

    private record RegistrationPersistResult(UserDocument user, String tenantId) {
    }

    private String createTenant(String ownerId, RegisterRequest request) {
        boolean isAcademia = request.hasAcademia();
        TenantType type = isAcademia ? TenantType.ACADEMIA : TenantType.PERSONAL_AUTONOMO;
        String tenantName = isAcademia
                ? request.getTenantName()
                : (request.getTenantName() != null && !request.getTenantName().isBlank()
                        ? request.getTenantName().trim()
                        : "Personal - " + request.getUserName());
        String docNumber = isAcademia ? DocumentNumberUtils.normalizeDigits(request.getDocumentNumber()) : null;

        var tenantDoc = new TenantDocument();
        tenantDoc.setOwnerId(ownerId);
        tenantDoc.setType(type);
        tenantDoc.setName(tenantName);
        tenantDoc.setSlug(TenantService.slugify(tenantName) + "-" + UUID.randomUUID().toString().substring(0, 6));
        tenantDoc.setDocumentNumber(docNumber);
        tenantDoc.setRazaoSocial(request.getRazaoSocial());
        tenantDoc.setBranding(request.toTenantBranding());
        tenantDoc.setContact(request.toTenantContact());
        tenantDoc.setSettings(new TenantSettings(isAcademia, false));
        tenantDoc.setActive(true);
        tenantDoc.setActivePlanKey(PlanInitializer.PLAN_BETA);
        tenantDoc.getMembers().add(ownerId);

        Instant trialExpiresAt = Instant.now().plus(Duration.ofDays(90));
        tenantDoc.addOrReplaceEntitlement(new TenantEntitlement(FeatureKey.CLIENTES.getKey(), 100L, EntitlementSource.TRIAL, trialExpiresAt));
        tenantDoc.addOrReplaceEntitlement(new TenantEntitlement(FeatureKey.AVALIACOES_MES.getKey(), 500L, EntitlementSource.TRIAL, trialExpiresAt));
        tenantDoc.addOrReplaceEntitlement(new TenantEntitlement(FeatureKey.SEATS.getKey(), isAcademia ? 5L : 1L, EntitlementSource.TRIAL, trialExpiresAt));

        return tenantRepository.save(tenantDoc).getId();
    }
}
