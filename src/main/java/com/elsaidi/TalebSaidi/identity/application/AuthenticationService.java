package com.elsaidi.TalebSaidi.identity.application;

import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.identity.api.AccessTokenView;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.LoginResponse;
import com.elsaidi.TalebSaidi.identity.api.RefreshResponse;
import com.elsaidi.TalebSaidi.identity.application.RefreshTokenService.IssuedRefreshToken;
import com.elsaidi.TalebSaidi.identity.domain.PhoneNormalizer;
import com.elsaidi.TalebSaidi.identity.domain.User;
import com.elsaidi.TalebSaidi.identity.domain.UserStatus;
import com.elsaidi.TalebSaidi.identity.infrastructure.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Login, token refresh and logout (ID-006, ID-007, ID-008, ID-009, D-013, D-019, D-020).
 * <ul>
 *     <li>Anti-enumeration: every login failure returns the same generic {@code INVALID_CREDENTIALS}.</li>
 *     <li>Brute-force lockout, transparent BCrypt rehash and single active session (new login revokes all
 *         previous refresh tokens so the old device is rejected on its next refresh).</li>
 *     <li>Login issues a short-lived access JWT plus a rotating refresh token (delivered by the controller as an
 *         HttpOnly cookie, never in a response body).</li>
 * </ul>
 */
@Slf4j
@Service
public class AuthenticationService {

    private static final String GENERIC_AUTH_FAILURE_MESSAGE = "Invalid phone number or password";
    private static final String TOKEN_TYPE = "Bearer";

    public record LoginOutcome(LoginResponse body, IssuedRefreshToken refreshToken) {
    }

    public record RefreshOutcome(RefreshResponse body, IssuedRefreshToken refreshToken) {
    }

    private final UserRepository userRepository;
    private final PasswordHashService passwordHashService;
    private final AppProperties appProperties;
    private final JwtTokenService jwtTokenService;
    private final RefreshTokenService refreshTokenService;
    private final DeviceManagementService deviceManagementService;
    private final ActiveSessionStore activeSessionStore;
    private final AuditTrailPublisher auditTrailPublisher;
    private volatile Clock clock;

    @Autowired
    public AuthenticationService(
            UserRepository userRepository,
            PasswordHashService passwordHashService,
            AppProperties appProperties,
            JwtTokenService jwtTokenService,
            RefreshTokenService refreshTokenService,
            DeviceManagementService deviceManagementService,
            ActiveSessionStore activeSessionStore,
            AuditTrailPublisher auditTrailPublisher) {
        this.userRepository = Objects.requireNonNull(userRepository, "userRepository must not be null");
        this.passwordHashService = Objects.requireNonNull(passwordHashService, "passwordHashService must not be null");
        this.appProperties = Objects.requireNonNull(appProperties, "appProperties must not be null");
        this.jwtTokenService = Objects.requireNonNull(jwtTokenService, "jwtTokenService must not be null");
        this.refreshTokenService = Objects.requireNonNull(refreshTokenService, "refreshTokenService must not be null");
        this.deviceManagementService = Objects.requireNonNull(deviceManagementService, "deviceManagementService must not be null");
        this.activeSessionStore = Objects.requireNonNull(activeSessionStore, "activeSessionStore must not be null");
        this.auditTrailPublisher = Objects.requireNonNull(auditTrailPublisher, "auditTrailPublisher must not be null");
        this.clock = Clock.systemUTC();
    }

    public void setClock(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public LoginOutcome login(LoginRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        String normalizedPhone = PhoneNormalizer.normalize(request.phone());
        String maskedPhone = PhoneNormalizer.maskSafe(normalizedPhone);
        Instant now = Instant.now(clock);

        Optional<User> userOpt = userRepository.findWithProfileByPhone(normalizedPhone);
        if (userOpt.isEmpty()) {
            passwordHashService.performDummyCheck(request.password());
            log.warn("AUTH_EVENT=LOGIN_FAILED reason=USER_NOT_FOUND phone={}", maskedPhone);
            auditTrailPublisher.publishAs(
                    null,
                    null,
                    "USER_LOGIN_FAILED",
                    "USER",
                    "UNKNOWN",
                    java.util.Map.of("reason", "USER_NOT_FOUND", "phone", maskedPhone)
            );
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, GENERIC_AUTH_FAILURE_MESSAGE);
        }

        User user = userOpt.get();

        if (user.isLocked(now)) {
            passwordHashService.performDummyCheck(request.password());
            log.warn("AUTH_EVENT=LOGIN_FAILED reason=ACCOUNT_LOCKED userId={} phone={} lockedUntil={}",
                    user.getId(), maskedPhone, user.getLockedUntil());
            auditTrailPublisher.publishAs(
                    user.getId(),
                    user.getRole().name(),
                    "USER_LOGIN_FAILED",
                    "USER",
                    user.getId().toString(),
                    java.util.Map.of(
                            "reason", "ACCOUNT_LOCKED",
                            "phone", maskedPhone,
                            "lockedUntil", user.getLockedUntil() != null ? user.getLockedUntil().toString() : ""
                    )
            );
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, GENERIC_AUTH_FAILURE_MESSAGE);
        }

        if (user.getStatus() != UserStatus.ACTIVE) {
            passwordHashService.performDummyCheck(request.password());
            log.warn("AUTH_EVENT=LOGIN_FAILED reason=ACCOUNT_INACTIVE status={} userId={} phone={}",
                    user.getStatus(), user.getId(), maskedPhone);
            auditTrailPublisher.publishAs(
                    user.getId(),
                    user.getRole().name(),
                    "USER_LOGIN_FAILED",
                    "USER",
                    user.getId().toString(),
                    java.util.Map.of(
                            "reason", "ACCOUNT_INACTIVE",
                            "status", user.getStatus().name(),
                            "phone", maskedPhone
                    )
            );
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, GENERIC_AUTH_FAILURE_MESSAGE);
        }

        if (!passwordHashService.matches(request.password(), user.getPasswordHash())) {
            AppProperties.LoginProperties loginProps = appProperties.getSecurity().getLogin();
            int maxAttempts = Math.max(1, loginProps.getMaxFailedAttempts());
            Duration lockDuration = Duration.ofMinutes(Math.max(1, loginProps.getLockDurationMinutes()));

            user.recordFailedLogin(now, maxAttempts, lockDuration);
            userRepository.saveAndFlush(user);

            log.warn("AUTH_EVENT=LOGIN_FAILED reason=WRONG_PASSWORD userId={} phone={} failedCount={} lockedUntil={}",
                    user.getId(), maskedPhone, user.getFailedLoginCount(), user.getLockedUntil());

            java.util.Map<String, Object> failMeta = new java.util.LinkedHashMap<>();
            failMeta.put("reason", "WRONG_PASSWORD");
            failMeta.put("phone", maskedPhone);
            failMeta.put("failedCount", user.getFailedLoginCount());
            if (user.getLockedUntil() != null) {
                failMeta.put("lockedUntil", user.getLockedUntil().toString());
            }
            auditTrailPublisher.publishAs(
                    user.getId(),
                    user.getRole().name(),
                    "USER_LOGIN_FAILED",
                    "USER",
                    user.getId().toString(),
                    failMeta
            );
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, GENERIC_AUTH_FAILURE_MESSAGE);
        }

        if (passwordHashService.needsRehash(user.getPasswordHash())) {
            user.updatePasswordHash(passwordHashService.hash(request.password()));
            log.info("AUTH_EVENT=PASSWORD_REHASHED userId={} phone={}", user.getId(), maskedPhone);
        }

        // Enforce 1-device-per-student limit (ID-010, D-021) before establishing session
        UUID deviceId = deviceManagementService.registerOrVerifyOnLogin(
                user, request.deviceFingerprint(), request.deviceLabel(), now);

        UUID sessionId = UUID.randomUUID();
        user.recordSuccessfulLogin(sessionId);
        userRepository.saveAndFlush(user);
        activeSessionStore.cacheActiveSession(user.getId(), sessionId);

        // Single active session (D-013): every refresh token of the previous session dies now.
        int revoked = userRepository.revokeActiveRefreshTokens(user.getId(), now);
        IssuedRefreshToken refresh = refreshTokenService.issueNewFamily(user.getId(), deviceId, now);
        AccessTokenView access = toView(jwtTokenService.issue(user.getId(), user.getRole().name(), sessionId, now), now);

        log.info("AUTH_EVENT=LOGIN_SUCCESS userId={} phone={} role={} sessionId={} deviceId={} previousRefreshTokensRevoked={}",
                user.getId(), maskedPhone, user.getRole(), sessionId, deviceId, revoked);

        auditTrailPublisher.publishAs(
                user.getId(),
                user.getRole().name(),
                "USER_LOGIN_SUCCESS",
                "USER",
                user.getId().toString(),
                java.util.Map.of(
                        "phone", maskedPhone,
                        "role", user.getRole().name(),
                        "sessionId", sessionId.toString(),
                        "deviceId", deviceId != null ? deviceId.toString() : "NONE",
                        "previousRefreshTokensRevoked", revoked
                )
        );

        LoginResponse body = new LoginResponse(
                user.getId(),
                sessionId,
                user.getPhone(),
                maskedPhone,
                user.getFullName(),
                user.getRole(),
                user.getStatus(),
                now,
                access
        );
        return new LoginOutcome(body, refresh);
    }

    /**
     * Rotates the refresh token and issues a fresh access token (ID-009). The rotation outcome is committed even
     * when authentication fails afterwards, so reuse detection side effects are never rolled back.
     */
    @Transactional(noRollbackFor = BusinessException.class)
    public RefreshOutcome refresh(String rawRefreshToken) {
        Instant now = Instant.now(clock);
        RefreshTokenService.RotationResult rotation = refreshTokenService.rotate(rawRefreshToken, now);

        Optional<User> userOpt = userRepository.findById(rotation.userId());
        User user = userOpt.orElse(null);
        if (user == null || user.getStatus() != UserStatus.ACTIVE || user.getActiveSessionId() == null
                || !deviceManagementService.isDeviceActive(rotation.deviceId())) {
            userRepository.revokeActiveRefreshTokens(rotation.userId(), now);
            activeSessionStore.evictSession(rotation.userId());
            log.warn("AUTH_EVENT=REFRESH_REJECTED reason=ACCOUNT_OR_DEVICE_NOT_ACTIVE userId={}", rotation.userId());
            throw new BusinessException(ErrorCode.SESSION_EXPIRED, "Session has expired. Please log in again");
        }

        activeSessionStore.cacheActiveSession(user.getId(), user.getActiveSessionId());
        AccessTokenView access = toView(
                jwtTokenService.issue(user.getId(), user.getRole().name(), user.getActiveSessionId(), now), now);
        log.info("AUTH_EVENT=REFRESH_SUCCESS userId={} sessionId={}", user.getId(), user.getActiveSessionId());
        return new RefreshOutcome(
                new RefreshResponse(user.getId(), user.getActiveSessionId(), access),
                rotation.next());
    }

    /**
     * Idempotent logout. The caller identity comes ONLY from a verified access token or from the refresh token
     * itself, never from client-supplied ids. Repeated calls, stale sessions and unknown tokens all succeed quietly.
     */
    @Transactional
    public void logout(AuthenticatedUser principal, String rawRefreshToken) {
        Instant now = Instant.now(clock);
        Optional<UUID> userId = principal != null
                ? Optional.of(principal.userId())
                : refreshTokenService.resolveUserId(rawRefreshToken);

        if (userId.isEmpty()) {
            log.info("AUTH_EVENT=LOGOUT_IDEMPOTENT reason=NO_IDENTIFIABLE_SESSION");
            return;
        }
        User user = userRepository.findById(userId.get()).orElse(null);
        if (user == null) {
            log.info("AUTH_EVENT=LOGOUT_IDEMPOTENT reason=USER_NOT_FOUND");
            return;
        }

        UUID current = user.getActiveSessionId();
        if (principal != null && current != null && principal.sessionId() != null
                && !current.equals(principal.sessionId())) {
            log.info("AUTH_EVENT=LOGOUT_IDEMPOTENT reason=STALE_SESSION userId={}", user.getId());
            return;
        }

        boolean cleared = false;
        if (current != null) {
            user.clearActiveSession();
            userRepository.saveAndFlush(user);
            cleared = true;
        }
        int revoked = userRepository.revokeActiveRefreshTokens(user.getId(), now);
        activeSessionStore.evictSession(user.getId());
        log.info("AUTH_EVENT=LOGOUT_SUCCESS userId={} phone={} sessionCleared={} revokedRefreshTokens={}",
                user.getId(), PhoneNormalizer.maskSafe(user.getPhone()), cleared, revoked);

        auditTrailPublisher.publishAs(
                user.getId(),
                user.getRole().name(),
                "USER_LOGOUT",
                "USER",
                user.getId().toString(),
                java.util.Map.of(
                        "phone", PhoneNormalizer.maskSafe(user.getPhone()),
                        "sessionCleared", cleared,
                        "revokedRefreshTokens", revoked
                )
        );
    }

    private AccessTokenView toView(JwtTokenService.IssuedAccessToken issued, Instant now) {
        return new AccessTokenView(
                issued.token(),
                TOKEN_TYPE,
                issued.expiresAt(),
                Duration.between(now, issued.expiresAt()).toSeconds());
    }
}
