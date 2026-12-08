package com.prosup.proinsight.service;

import com.prosup.proinsight.api.handler.CaptchaRequiredException;
import com.prosup.proinsight.infrastructure.persistence.document.UserDocument;
import com.prosup.proinsight.infrastructure.persistence.repository.UserRepository;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.function.Consumer;

@Service
public class LoginLockoutService {

    private static final int MAX_ATTEMPTS = 10;

    private final UserRepository userRepository;
    private final UserPermissionService userPermissionService;

    public LoginLockoutService(UserRepository userRepository,
                               UserPermissionService userPermissionService) {
        this.userRepository = userRepository;
        this.userPermissionService = userPermissionService;
    }

    private void withUser(String login, Consumer<UserDocument> action) {
        userRepository.findByEmail(login)
                .or(() -> userRepository.findByUserName(login))
                .ifPresent(action);
    }

    /**
     * Contas que atingiram o limite de falhas passam a exigir captcha em vez de
     * ficarem bloqueadas por tempo. {@code lockedUntil} legado (já gravado em
     * banco) continua sendo honrado.
     */
    public void checkLockout(String login) {
        withUser(login, doc -> {
            boolean legacyLocked = doc.getLockedUntil() != null
                    && doc.getLockedUntil().isAfter(Instant.now());
            int attempts = doc.getFailedLoginAttempts() == null ? 0 : doc.getFailedLoginAttempts();
            if (legacyLocked || attempts >= MAX_ATTEMPTS) {
                throw new CaptchaRequiredException(
                        "Muitas tentativas de login. Resolva o captcha para continuar.");
            }
        });
    }

    public void recordFailedAttempt(String login) {
        withUser(login, doc -> {
            int attempts = (doc.getFailedLoginAttempts() == null ? 0 : doc.getFailedLoginAttempts()) + 1;
            doc.setFailedLoginAttempts(attempts);
            userRepository.save(doc);
            if (attempts >= MAX_ATTEMPTS) {
                userPermissionService.evict(doc.getId());
            }
        });
    }

    public void resetAttempts(String login) {
        withUser(login, doc -> {
            doc.setFailedLoginAttempts(0);
            doc.setLockedUntil(null);
            userRepository.save(doc);
        });
    }
}
