package com.elsaidi.TalebSaidi.identity.application;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.identity.domain.PhoneNormalizer;
import com.elsaidi.TalebSaidi.identity.domain.User;
import com.elsaidi.TalebSaidi.identity.domain.UserStatus;
import com.elsaidi.TalebSaidi.identity.infrastructure.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Password hashing, verification, transparent rehash detection, timing-equalization,
 * and password change policy service (ID-007).
 * <p>
 * Security design (D-019):
 * <ul>
 *     <li>Uses BCrypt with cost factor {@code >= 12} (60-char hash fitting {@code VARCHAR(100)} in V001).</li>
 *     <li>Enforces password length (8..72 chars) and 72-byte UTF-8 boundary to prevent BCrypt truncation.</li>
 *     <li>Detects legacy/lower-cost hashes via {@link #needsRehash(String)} for transparent upgrade on login.</li>
 *     <li>Precomputes a cost-12 dummy hash for constant-time comparison when a phone number does not exist.</li>
 *     <li>Enforces password change rules: current password verification, distinct new password, and immediate
 *         session + refresh token revocation.</li>
 * </ul>
 */
@Slf4j
@Service
public class PasswordHashService {

    private final PasswordEncoder passwordEncoder;
    private final AppProperties appProperties;
    private final UserRepository userRepository;
    private final ActiveSessionStore activeSessionStore;
    private final String dummyHash;

    @Autowired
    public PasswordHashService(
            PasswordEncoder passwordEncoder,
            AppProperties appProperties,
            UserRepository userRepository,
            ActiveSessionStore activeSessionStore) {
        this.passwordEncoder = Objects.requireNonNull(passwordEncoder, "passwordEncoder must not be null");
        this.appProperties = Objects.requireNonNull(appProperties, "appProperties must not be null");
        this.userRepository = Objects.requireNonNull(userRepository, "userRepository must not be null");
        this.activeSessionStore = activeSessionStore;
        this.dummyHash = this.passwordEncoder.encode("TalebSaidi_Dummy_Timing_Equalizer_2026!");
    }

    public PasswordHashService(
            PasswordEncoder passwordEncoder,
            AppProperties appProperties,
            UserRepository userRepository) {
        this(passwordEncoder, appProperties, userRepository, null);
    }

    /**
     * Validates raw password against length and BCrypt 72-byte safety constraints.
     */
    public void validatePasswordPolicy(String rawPassword) {
        if (rawPassword == null || rawPassword.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Password must not be blank");
        }
        AppProperties.PasswordProperties props = appProperties.getSecurity().getPassword();
        int minLen = Math.max(8, props.getMinLength());
        int maxLen = Math.min(72, props.getMaxLength());

        if (rawPassword.length() < minLen || rawPassword.length() > maxLen) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "Password length must be between " + minLen + " and " + maxLen + " characters"
            );
        }

        byte[] utf8Bytes = rawPassword.getBytes(StandardCharsets.UTF_8);
        if (utf8Bytes.length > 72) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "Password exceeds maximum 72-byte UTF-8 security limit"
            );
        }
    }

    /**
     * Validates password policy and hashes the password using BCrypt (cost >= 12).
     */
    public String hash(String rawPassword) {
        validatePasswordPolicy(rawPassword);
        return passwordEncoder.encode(rawPassword);
    }

    /**
     * Verifies a candidate plaintext password against a stored password hash.
     */
    public boolean matches(String rawPassword, String storedHash) {
        if (rawPassword == null || rawPassword.isBlank() || storedHash == null || storedHash.isBlank()) {
            return false;
        }
        if ("!DELETED!".equals(storedHash)) {
            return false;
        }
        try {
            return passwordEncoder.matches(rawPassword, storedHash);
        } catch (Exception ex) {
            return false;
        }
    }

    /**
     * Performs a full BCrypt cost-12 comparison against an internal dummy hash
     * to prevent timing-based user enumeration when a login phone number is not found.
     */
    public void performDummyCheck(String rawPassword) {
        String candidate = (rawPassword != null && !rawPassword.isBlank()) ? rawPassword : "dummy_fallback";
        passwordEncoder.matches(candidate, dummyHash);
    }

    /**
     * Determines whether an existing password hash needs to be re-hashed (e.g., cost factor < configured target cost >= 12).
     */
    public boolean needsRehash(String storedHash) {
        if (storedHash == null || storedHash.isBlank() || "!DELETED!".equals(storedHash)) {
            return false;
        }
        try {
            if (passwordEncoder.upgradeEncoding(storedHash)) {
                return true;
            }
            int targetCost = Math.max(12, appProperties.getSecurity().getPassword().getBcryptStrength());
            if (storedHash.startsWith("$2a$") || storedHash.startsWith("$2b$") || storedHash.startsWith("$2y$")) {
                String[] parts = storedHash.split("\\$");
                if (parts.length >= 3) {
                    int hashCost = Integer.parseInt(parts[2]);
                    return hashCost < targetCost;
                }
            }
            return true;
        } catch (Exception ex) {
            return true;
        }
    }

    /**
     * Changes a user's password after verifying their current password and enforcing password policy.
     * Immediately revokes the user's active session and any active refresh tokens.
     */
    @Transactional
    public void changePassword(UUID userId, String currentPassword, String newPassword) {
        Objects.requireNonNull(userId, "userId must not be null");
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));

        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_STATE_INVALID,
                    "Password can only be changed for ACTIVE accounts"
            );
        }

        if (!matches(currentPassword, user.getPasswordHash())) {
            log.warn("Rejected password change due to invalid current password userId={} phone={}",
                    userId, PhoneNormalizer.maskSafe(user.getPhone()));
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, "Current password is incorrect");
        }

        validatePasswordPolicy(newPassword);

        if (currentPassword.equals(newPassword)) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "New password must be different from the current password"
            );
        }

        String newHash = hash(newPassword);
        user.updatePasswordHash(newHash);
        user.clearActiveSession();
        userRepository.saveAndFlush(user);
        userRepository.revokeActiveRefreshTokens(userId, Instant.now());
        if (activeSessionStore != null) {
            activeSessionStore.evictSession(userId);
        }

        log.info("Changed password and revoked active sessions/tokens for userId={} phone={}",
                userId, PhoneNormalizer.maskSafe(user.getPhone()));
    }
}
