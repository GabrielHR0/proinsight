package com.prosup.proinsight.service;

import com.prosup.proinsight.api.handler.InvalidRefreshTokenException;
import com.prosup.proinsight.infrastructure.persistence.document.RefreshTokenDocument;
import com.prosup.proinsight.infrastructure.persistence.document.UserDocument;
import com.prosup.proinsight.infrastructure.persistence.repository.RefreshTokenRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.UUID;

@Service
public class RefreshTokenService {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);

    private final RefreshTokenRepository repository;
    private final MongoTemplate mongoTemplate;
    private final UserPermissionService userPermissionService;
    private final long refreshExpirationMs;

    public RefreshTokenService(RefreshTokenRepository repository,
                               MongoTemplate mongoTemplate,
                               UserPermissionService userPermissionService,
                               @Value("${jwt.refresh-expiration:604800000}") long refreshExpirationMs) {
        this.repository = repository;
        this.mongoTemplate = mongoTemplate;
        this.userPermissionService = userPermissionService;
        this.refreshExpirationMs = refreshExpirationMs;
    }

    /**
     * Creates a refresh token and returns the raw value exactly once.
     * Only its SHA-256 hash is persisted, so a database leak does not expose
     * usable refresh tokens.
     */
    public String createRefreshToken(String userId) {
        String rawToken = UUID.randomUUID().toString();
        var token = new RefreshTokenDocument(
                sha256(rawToken),
                userId,
                Instant.now().plusMillis(refreshExpirationMs));
        repository.save(token);
        return rawToken;
    }

    public RefreshTokenDocument validateAndRevoke(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new InvalidRefreshTokenException("Refresh token inválido, revogado ou expirado");
        }

        String tokenHash = sha256(rawToken);
        Query query = Query.query(Criteria.where("_id").is(tokenHash)
                .and("revoked").is(false)
                .and("expiryDate").gt(Instant.now()));
        Update update = new Update().set("revoked", true);

        RefreshTokenDocument doc = mongoTemplate.findAndModify(
                query,
                update,
                FindAndModifyOptions.options().returnNew(true),
                RefreshTokenDocument.class);

        if (doc == null) {
            repository.findById(tokenHash).ifPresent(existing -> {
                if (existing.isRevoked()) {
                    String userId = existing.getUserId();
                    log.warn("Reutilização de refresh token revogado detectada: userId={}", userId);
                    revokeAllByUserId(userId);
                    if (userId != null && !userId.isBlank()) {
                        Instant validAfter = Instant.now().truncatedTo(ChronoUnit.MILLIS);
                        mongoTemplate.updateFirst(
                                Query.query(Criteria.where("_id").is(userId)),
                                Update.update("tokenValidAfter", validAfter),
                                UserDocument.class);
                        userPermissionService.evict(userId);
                    }
                }
            });
            throw new InvalidRefreshTokenException("Refresh token inválido, revogado ou expirado");
        }
        return doc;
    }

    public void revokeAllByUserId(String userId) {
        repository.deleteByUserId(userId);
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(
                    digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 indisponível", e);
        }
    }
}
