package com.elsaidi.TalebSaidi.identity.application;

import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.RequestIpHolder;
import com.elsaidi.TalebSaidi.identity.api.ForgotPasswordRequest;
import com.elsaidi.TalebSaidi.identity.api.PasswordResetCompletedEvent;
import com.elsaidi.TalebSaidi.identity.api.PasswordResetInitiatedResponse;
import com.elsaidi.TalebSaidi.identity.api.ResetPasswordRequest;
import com.elsaidi.TalebSaidi.identity.domain.OtpPurpose;
import com.elsaidi.TalebSaidi.identity.domain.PhoneNormalizer;
import com.elsaidi.TalebSaidi.identity.domain.User;
import com.elsaidi.TalebSaidi.identity.domain.UserStatus;
import com.elsaidi.TalebSaidi.identity.infrastructure.DeviceRepository;
import com.elsaidi.TalebSaidi.identity.infrastructure.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Application service orchestrating OTP-based password recovery and full session revocation (ID-013).
 * <p>
 * Security guarantees:
 * <ul>
 *     <li>Anti-enumeration on {@link #initiatePasswordReset}: returns the exact same generic response for unknown,
 *         PENDING, SUSPENDED, or DELETED phone numbers without dispatching SMS or leaking account existence.</li>
 *     <li>Purpose-bound OTP verification ({@link OtpPurpose#RESET_PASSWORD}): a {@code REGISTER} OTP can never be
 *         replayed to reset a password, and expired/consumed/exhausted challenges are rejected atomically.</li>
 *     <li>Password policy validated BEFORE OTP consumption so formatting errors do not burn a valid challenge.</li>
 *     <li>Unconditional revocation of {@code active_session_id} (DB + Redis) and ALL active {@code refresh_tokens};
 *         optional device revocation governed by {@code app.security.device.revoke-devices-on-password-reset}.</li>
 *     <li>Publishes {@link PasswordResetCompletedEvent} so the {@code notification} module records a security alert.</li>
 * </ul>
 */
@Slf4j
@Service
public class PasswordRecoveryService {

    private final UserRepository userRepository;
    private final DeviceRepository deviceRepository;
    private final OtpDeliveryService otpDeliveryService;
    private final PasswordHashService passwordHashService;
    private final ActiveSessionStore activeSessionStore;
    private final AppProperties appProperties;
    private final ApplicationEventPublisher eventPublisher;
    private final AuditTrailPublisher auditTrailPublisher;
    private volatile Clock clock;

    @Autowired
    public PasswordRecoveryService(
            UserRepository userRepository,
            DeviceRepository deviceRepository,
            OtpDeliveryService otpDeliveryService,
            PasswordHashService passwordHashService,
            ActiveSessionStore activeSessionStore,
            AppProperties appProperties,
            ApplicationEventPublisher eventPublisher,
            AuditTrailPublisher auditTrailPublisher) {
        this.userRepository = Objects.requireNonNull(userRepository, "userRepository must not be null");
        this.deviceRepository = Objects.requireNonNull(deviceRepository, "deviceRepository must not be null");
        this.otpDeliveryService = Objects.requireNonNull(otpDeliveryService, "otpDeliveryService must not be null");
        this.passwordHashService = Objects.requireNonNull(passwordHashService, "passwordHashService must not be null");
        this.activeSessionStore = Objects.requireNonNull(activeSessionStore, "activeSessionStore must not be null");
        this.appProperties = Objects.requireNonNull(appProperties, "appProperties must not be null");
        this.eventPublisher = Objects.requireNonNull(eventPublisher, "eventPublisher must not be null");
        this.auditTrailPublisher = Objects.requireNonNull(auditTrailPublisher, "auditTrailPublisher must not be null");
        this.clock = Clock.systemUTC();
    }

    public void setClock(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Initiates password recovery for an Egyptian mobile number.
     * Dispatches a {@link OtpPurpose#RESET_PASSWORD} SMS strictly when the account exists and is {@link UserStatus#ACTIVE}.
     * Always returns an identical anti-enumeration response shape.
     */
    @Transactional
    public PasswordResetInitiatedResponse initiatePasswordReset(ForgotPasswordRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        String normalizedPhone = PhoneNormalizer.normalize(request.phone());
        String maskedPhone = PhoneNormalizer.maskSafe(normalizedPhone);
        int cooldown = appProperties.getOtp().getResendCooldownSeconds();

        Optional<User> userOpt = userRepository.findByPhone(normalizedPhone);
        if (userOpt.isEmpty() || userOpt.get().getStatus() != UserStatus.ACTIVE) {
            String reason = userOpt.isEmpty() ? "USER_NOT_FOUND" : "STATUS_" + userOpt.get().getStatus();
            log.info("AUTH_EVENT=PASSWORD_RESET_OTP_SKIPPED reason={} phone={}", reason, maskedPhone);
            return new PasswordResetInitiatedResponse(maskedPhone, cooldown);
        }

        otpDeliveryService.requestOtp(normalizedPhone, OtpPurpose.RESET_PASSWORD);
        log.info("AUTH_EVENT=PASSWORD_RESET_OTP_DISPATCHED userId={} phone={}", userOpt.get().getId(), maskedPhone);
        return new PasswordResetInitiatedResponse(maskedPhone, cooldown);
    }

    /**
     * Verifies the {@link OtpPurpose#RESET_PASSWORD} challenge, updates the BCrypt password hash, revokes active
     * sessions and refresh tokens (and devices when configured by policy), and publishes a security notification event.
     * <p>
     * Uses {@code noRollbackFor = BusinessException.class} so failed OTP verification attempt increments persist.
     */
    @Transactional(noRollbackFor = BusinessException.class)
    public void resetPassword(ResetPasswordRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        String normalizedPhone = PhoneNormalizer.normalize(request.phone());
        String maskedPhone = PhoneNormalizer.maskSafe(normalizedPhone);
        Instant now = Instant.now(clock);

        // Validate password policy BEFORE consuming the single-use OTP challenge
        passwordHashService.validatePasswordPolicy(request.newPassword());

        // Atomically verify and consume the RESET_PASSWORD challenge (PESSIMISTIC_WRITE locked)
        otpDeliveryService.verifyOtp(normalizedPhone, OtpPurpose.RESET_PASSWORD, request.code());

        User user = userRepository.findByPhone(normalizedPhone)
                .flatMap(found -> userRepository.findByIdForUpdate(found.getId()))
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.OTP_INVALID_OR_EXPIRED,
                        "OTP is invalid or has expired"
                ));

        if (user.getStatus() != UserStatus.ACTIVE) {
            log.warn("AUTH_EVENT=PASSWORD_RESET_REJECTED reason=STATUS_{} userId={} phone={}",
                    user.getStatus(), user.getId(), maskedPhone);
            throw new BusinessException(
                    ErrorCode.ACCOUNT_STATE_INVALID,
                    "Password reset is only permitted for ACTIVE accounts"
            );
        }

        String newHash = passwordHashService.hash(request.newPassword());
        user.completePasswordReset(newHash);
        userRepository.saveAndFlush(user);

        int revokedRefreshTokens = userRepository.revokeActiveRefreshTokens(user.getId(), now);
        activeSessionStore.evictSession(user.getId());

        int revokedDevices = 0;
        if (appProperties.getSecurity().getDevice().isRevokeDevicesOnPasswordReset()) {
            revokedDevices = deviceRepository.revokeAllActiveDevices(user.getId());
        }

        log.info("AUTH_EVENT=PASSWORD_RESET_SUCCESS userId={} phone={} revokedRefreshTokens={} revokedDevices={}",
                user.getId(), maskedPhone, revokedRefreshTokens, revokedDevices);

        eventPublisher.publishEvent(new PasswordResetCompletedEvent(
                user.getId(),
                maskedPhone,
                now,
                revokedRefreshTokens,
                revokedDevices,
                RequestIpHolder.get()
        ));

        auditTrailPublisher.publishAs(
                user.getId(),
                user.getRole().name(),
                "PASSWORD_RESET_COMPLETED",
                "USER",
                user.getId().toString(),
                java.util.Map.of(
                        "phone", maskedPhone,
                        "revokedRefreshTokens", revokedRefreshTokens,
                        "revokedDevices", revokedDevices
                )
        );
    }
}
