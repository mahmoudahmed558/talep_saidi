package com.elsaidi.TalebSaidi.identity.application;

import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.identity.domain.RefreshToken;
import com.elsaidi.TalebSaidi.identity.infrastructure.RefreshTokenRepository;
import com.elsaidi.TalebSaidi.identity.infrastructure.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

/**
 * Opaque refresh token issuance and atomic single-use rotation with reuse (theft) detection (ID-009, D-020).
 * <ul>
 *     <li>256-bit CSPRNG token; only its SHA-256 hex digest is persisted, the raw value is never logged.</li>
 *     <li>Rotation claims the old token with one conditional UPDATE, so exactly one concurrent request wins.</li>
 *     <li>Presenting an already-used token proves replay: the whole family is revoked and, if that family
 *         was the live one, the user's active session is cleared too.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RefreshTokenService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int MIN_RAW_LENGTH = 20;
    private static final int MAX_RAW_LENGTH = 128;

    private final RefreshTokenRepository refreshTokenRepository;
    private final UserRepository userRepository;
    private final ActiveSessionStore activeSessionStore;
    private final AppProperties appProperties;
    private final AuditTrailPublisher auditTrailPublisher;

    public record IssuedRefreshToken(String rawToken, Instant expiresAt, UUID familyId) {
        @Override
        public String toString() {
            return "IssuedRefreshToken{rawToken='******', expiresAt=" + expiresAt + ", familyId=" + familyId + '}';
        }
    }

    public record RotationResult(UUID userId, UUID deviceId, IssuedRefreshToken next) {
    }

    @Transactional
    public IssuedRefreshToken issueNewFamily(UUID userId, Instant now) {
        return issue(userId, UUID.randomUUID(), null, now);
    }

    @Transactional
    public IssuedRefreshToken issueNewFamily(UUID userId, UUID deviceId, Instant now) {
        return issue(userId, UUID.randomUUID(), deviceId, now);
    }

    private IssuedRefreshToken issue(UUID userId, UUID familyId, UUID deviceId, Instant now) {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant expiresAt = now.plus(Duration.ofDays(
                Math.max(1, appProperties.getSecurity().getJwt().getRefreshTokenExpirationDays())));
        refreshTokenRepository.saveAndFlush(RefreshToken.create(userId, familyId, deviceId, sha256Hex(raw), now, expiresAt));
        return new IssuedRefreshToken(raw, expiresAt, familyId);
    }

    /**
     * Atomically consumes {@code rawToken} and issues its successor in the same family.
     * Failures commit their side effects (family revocation) thanks to {@code noRollbackFor}.
     */
    @Transactional(noRollbackFor = BusinessException.class)
    public RotationResult rotate(String rawToken, Instant now) {
        if (rawToken == null || rawToken.length() < MIN_RAW_LENGTH || rawToken.length() > MAX_RAW_LENGTH) {
            throw invalid();
        }
        String hash = sha256Hex(rawToken);

        if (refreshTokenRepository.markUsedIfActive(hash, now) == 1) {
            RefreshToken used = refreshTokenRepository.findByTokenHash(hash).orElseThrow(this::invalid);
            IssuedRefreshToken next = issue(used.getUserId(), used.getFamilyId(), used.getDeviceId(), now);
            return new RotationResult(used.getUserId(), used.getDeviceId(), next);
        }

        RefreshToken existing = refreshTokenRepository.findByTokenHash(hash).orElseThrow(this::invalid);
        if (existing.getUsedAt() != null) {
            int revoked = refreshTokenRepository.revokeLiveTokensInFamily(existing.getFamilyId(), now);
            if (revoked > 0) {
                userRepository.clearActiveSessionById(existing.getUserId());
                activeSessionStore.evictSession(existing.getUserId());
            }
            log.warn("AUTH_EVENT=REFRESH_REUSE_DETECTED userId={} familyId={} familyWasLive={}",
                    existing.getUserId(), existing.getFamilyId(), revoked > 0);
            auditTrailPublisher.publishAs(
                    existing.getUserId(),
                    null,
                    "REFRESH_TOKEN_REUSE_DETECTED",
                    "REFRESH_TOKEN_FAMILY",
                    existing.getFamilyId().toString(),
                    java.util.Map.of(
                            "familyId", existing.getFamilyId().toString(),
                            "revokedTokensCount", revoked,
                            "familyWasLive", revoked > 0,
                            "severity", "HIGH_SECURITY_ALERT"
                    )
            );
            throw invalid();
        }
        if (existing.getRevokedAt() != null) {
            log.warn("AUTH_EVENT=REFRESH_REVOKED_TOKEN_PRESENTED userId={}", existing.getUserId());
            throw invalid();
        }
        log.info("AUTH_EVENT=REFRESH_EXPIRED userId={}", existing.getUserId());
        throw new BusinessException(ErrorCode.SESSION_EXPIRED, "Session has expired. Please log in again");
    }

    @Transactional(readOnly = true)
    public Optional<UUID> resolveUserId(String rawToken) {
        if (rawToken == null || rawToken.length() < MIN_RAW_LENGTH || rawToken.length() > MAX_RAW_LENGTH) {
            return Optional.empty();
        }
        return refreshTokenRepository.findByTokenHash(sha256Hex(rawToken)).map(RefreshToken::getUserId);
    }

    private BusinessException invalid() {
        return new BusinessException(ErrorCode.SESSION_EXPIRED, "Session has expired. Please log in again");
    }

    static String sha256Hex(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
