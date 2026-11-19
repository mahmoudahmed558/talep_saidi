package com.elsaidi.TalebSaidi.identity.application;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.LoginResponse;
import com.elsaidi.TalebSaidi.identity.api.LogoutRequest;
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
 * Application service implementing Login and Logout with anti-enumeration generic errors,
 * brute-force account lockout, inactive/suspended blocking, transparent BCrypt rehash,
 * and idempotent session/refresh revocation (ID-006, ID-007, D-013).
 */
@Slf4j
@Service
public class AuthenticationService {

    private static final String GENERIC_AUTH_FAILURE_MESSAGE = "Invalid phone number or password";

    private final UserRepository userRepository;
    private final PasswordHashService passwordHashService;
    private final AppProperties appProperties;
    private volatile Clock clock;

    @Autowired
    public AuthenticationService(
            UserRepository userRepository,
            PasswordHashService passwordHashService,
            AppProperties appProperties) {
        this(userRepository, passwordHashService, appProperties, Clock.systemUTC());
    }

    public AuthenticationService(
            UserRepository userRepository,
            PasswordHashService passwordHashService,
            AppProperties appProperties,
            Clock clock) {
        this.userRepository = Objects.requireNonNull(userRepository, "userRepository must not be null");
        this.passwordHashService = Objects.requireNonNull(passwordHashService, "passwordHashService must not be null");
        this.appProperties = Objects.requireNonNull(appProperties, "appProperties must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    public void setClock(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Authenticates a user by Egyptian mobile phone and password.
     * <p>
     * Guarantees:
     * <ul>
     *     <li><b>Anti-Enumeration (DoD):</b> Non-existent phone numbers, wrong passwords, locked accounts,
     *         and inactive/suspended accounts all return the exact same {@link ErrorCode#INVALID_CREDENTIALS}
     *         with message {@code "Invalid phone number or password"} and execute a full BCrypt comparison.</li>
     *     <li><b>Brute-Force Lockout:</b> Failed password attempts increment {@code failed_login_count} and lock
     *         the account for {@code lockDurationMinutes} once {@code maxFailedAttempts} is reached.</li>
     *     <li><b>Single Active Session (D-013):</b> Successful login rotates {@code active_session_id},
     *         immediately invalidating any previous session.</li>
     *     <li><b>Transparent Rehash (ID-007):</b> Automatically upgrades legacy/lower-cost password hashes to cost >= 12.</li>
     * </ul>
     */
    @Transactional(noRollbackFor = BusinessException.class)
    public LoginResponse login(LoginRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        String normalizedPhone = PhoneNormalizer.normalize(request.phone());
        String maskedPhone = PhoneNormalizer.maskSafe(normalizedPhone);
        Instant now = Instant.now(clock);

        Optional<User> userOpt = userRepository.findWithProfileByPhone(normalizedPhone);
        if (userOpt.isEmpty()) {
            passwordHashService.performDummyCheck(request.password());
            log.warn("AUTH_EVENT=LOGIN_FAILED reason=USER_NOT_FOUND phone={}", maskedPhone);
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, GENERIC_AUTH_FAILURE_MESSAGE);
        }

        User user = userOpt.get();

        // 1. Check temporary brute-force lockout
        if (user.isLocked(now)) {
            passwordHashService.performDummyCheck(request.password());
            log.warn("AUTH_EVENT=LOGIN_FAILED reason=ACCOUNT_LOCKED userId={} phone={} lockedUntil={}",
                    user.getId(), maskedPhone, user.getLockedUntil());
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, GENERIC_AUTH_FAILURE_MESSAGE);
        }

        // 2. Check inactive / suspended / pending / deleted status
        if (user.getStatus() != UserStatus.ACTIVE) {
            passwordHashService.performDummyCheck(request.password());
            log.warn("AUTH_EVENT=LOGIN_FAILED reason=ACCOUNT_INACTIVE status={} userId={} phone={}",
                    user.getStatus(), user.getId(), maskedPhone);
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, GENERIC_AUTH_FAILURE_MESSAGE);
        }

        // 3. Verify password hash
        if (!passwordHashService.matches(request.password(), user.getPasswordHash())) {
            AppProperties.LoginProperties loginProps = appProperties.getSecurity().getLogin();
            int maxAttempts = Math.max(1, loginProps.getMaxFailedAttempts());
            Duration lockDuration = Duration.ofMinutes(Math.max(1, loginProps.getLockDurationMinutes()));

            user.recordFailedLogin(now, maxAttempts, lockDuration);
            userRepository.saveAndFlush(user);

            log.warn("AUTH_EVENT=LOGIN_FAILED reason=WRONG_PASSWORD userId={} phone={} failedCount={} lockedUntil={}",
                    user.getId(), maskedPhone, user.getFailedLoginCount(), user.getLockedUntil());
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, GENERIC_AUTH_FAILURE_MESSAGE);
        }

        // 4. Transparent password rehash if cost < target cost (ID-007)
        if (passwordHashService.needsRehash(user.getPasswordHash())) {
            user.updatePasswordHash(passwordHashService.hash(request.password()));
            log.info("AUTH_EVENT=PASSWORD_REHASHED userId={} phone={}", user.getId(), maskedPhone);
        }

        // 5. Establish new single active session (D-013)
        UUID sessionId = UUID.randomUUID();
        user.recordSuccessfulLogin(sessionId);
        userRepository.saveAndFlush(user);

        log.info("AUTH_EVENT=LOGIN_SUCCESS userId={} phone={} role={} sessionId={}",
                user.getId(), maskedPhone, user.getRole(), sessionId);

        return new LoginResponse(
                user.getId(),
                sessionId,
                user.getPhone(),
                maskedPhone,
                user.getFullName(),
                user.getRole(),
                user.getStatus(),
                now
        );
    }

    /**
     * Idempotently logs out a user session, clearing {@code active_session_id} and revoking
     * any active rows in {@code refresh_tokens} (ID-006).
     * Repeated calls with the same session or user succeed cleanly without error.
     */
    @Transactional
    public void logout(LogoutRequest request) {
        Instant now = Instant.now(clock);
        if (request == null || (request.userId() == null && request.sessionId() == null)) {
            log.info("AUTH_EVENT=LOGOUT_IDEMPOTENT reason=NO_SESSION_SPECIFIED");
            return;
        }

        Optional<User> userOpt = Optional.empty();
        if (request.sessionId() != null) {
            userOpt = userRepository.findByActiveSessionId(request.sessionId());
        }
        if (userOpt.isEmpty() && request.userId() != null) {
            userOpt = userRepository.findById(request.userId());
        }

        if (userOpt.isEmpty()) {
            log.info("AUTH_EVENT=LOGOUT_IDEMPOTENT reason=ALREADY_CLEARED userId={} sessionId={}",
                    request.userId(), request.sessionId());
            return;
        }

        User user = userOpt.get();
        UUID currentSession = user.getActiveSessionId();
        boolean sessionCleared = false;

        if (currentSession != null && (request.sessionId() == null || request.sessionId().equals(currentSession))) {
            user.clearActiveSession();
            userRepository.saveAndFlush(user);
            sessionCleared = true;
        }

        int revokedTokens = userRepository.revokeActiveRefreshTokens(user.getId(), now);

        log.info("AUTH_EVENT=LOGOUT_SUCCESS userId={} phone={} sessionCleared={} revokedRefreshTokens={}",
                user.getId(), PhoneNormalizer.maskSafe(user.getPhone()), sessionCleared, revokedTokens);
    }
}
