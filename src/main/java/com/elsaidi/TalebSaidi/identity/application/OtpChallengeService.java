package com.elsaidi.TalebSaidi.identity.application;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.identity.api.OtpIssueResult;
import com.elsaidi.TalebSaidi.identity.api.OtpVerificationView;
import com.elsaidi.TalebSaidi.identity.domain.OtpChallenge;
import com.elsaidi.TalebSaidi.identity.domain.OtpCodeHasher;
import com.elsaidi.TalebSaidi.identity.domain.OtpPurpose;
import com.elsaidi.TalebSaidi.identity.domain.PhoneNormalizer;
import com.elsaidi.TalebSaidi.identity.infrastructure.OtpChallengeRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Application service managing the full OTP challenge lifecycle (ID-003):
 * <ul>
 *     <li>Normalized Egyptian E.164 phone binding ({@link PhoneNormalizer}).</li>
 *     <li>Resend cooldown enforcement and automatic invalidation of superseded active challenges.</li>
 *     <li>HMAC-SHA256 hashed storage (never storing or logging plaintext OTP codes).</li>
 *     <li>Row-level pessimistic locking ({@code SELECT ... FOR UPDATE}) during verification to guarantee
 *         atomic single-use consumption and serialized brute-force attempt counting under concurrency.</li>
 * </ul>
 */
@Slf4j
@Service
public class OtpChallengeService {

    private final OtpChallengeRepository otpChallengeRepository;
    private final AppProperties appProperties;
    private volatile Clock clock;

    @Autowired
    public OtpChallengeService(OtpChallengeRepository otpChallengeRepository, AppProperties appProperties) {
        this(otpChallengeRepository, appProperties, Clock.systemUTC());
    }

    public OtpChallengeService(OtpChallengeRepository otpChallengeRepository, AppProperties appProperties, Clock clock) {
        this.otpChallengeRepository = Objects.requireNonNull(otpChallengeRepository, "otpChallengeRepository must not be null");
        this.appProperties = Objects.requireNonNull(appProperties, "appProperties must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Allows deterministic clock substitution in tests without {@code Thread.sleep}.
     */
    public void setClock(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Issues a new short-lived OTP challenge for the given Egyptian phone number and purpose.
     * Enforces resend cooldown and expires any prior unconsumed challenge for the same (phone, purpose).
     */
    @Transactional
    public OtpIssueResult issueChallenge(String rawPhone, OtpPurpose purpose) {
        Objects.requireNonNull(purpose, "purpose must not be null");
        String normalizedPhone = PhoneNormalizer.normalize(rawPhone);
        Instant now = Instant.now(clock);

        AppProperties.OtpProperties otpProps = appProperties.getOtp();
        int cooldownSeconds = otpProps.getResendCooldownSeconds();

        Optional<OtpChallenge> latestOpt = otpChallengeRepository.findLatestForUpdate(normalizedPhone, purpose);
        if (latestOpt.isPresent() && cooldownSeconds > 0) {
            OtpChallenge latest = latestOpt.get();
            Instant cooldownUntil = latest.getCreatedAt().plusSeconds(cooldownSeconds);
            if (now.isBefore(cooldownUntil)) {
                long remainingSeconds = Math.max(1L, Duration.between(now, cooldownUntil).toSeconds());
                log.warn("OTP resend cooldown active for phone={} purpose={} remainingSeconds={}",
                        PhoneNormalizer.maskSafe(normalizedPhone), purpose, remainingSeconds);
                throw new BusinessException(
                        ErrorCode.OTP_RATE_LIMITED,
                        "Please wait " + remainingSeconds + " seconds before requesting a new OTP code"
                );
            }
        }

        // Invalidate any previously issued, still-active challenges for this (phone, purpose)
        otpChallengeRepository.expireActiveChallenges(normalizedPhone, purpose, now);

        String plainCode = OtpCodeHasher.generateNumericCode(otpProps.getLength());
        String codeHash = OtpCodeHasher.hash(normalizedPhone, purpose, plainCode, otpProps.getHmacSecret());
        Instant expiresAt = now.plus(Duration.ofMinutes(otpProps.getExpirationMinutes()));

        OtpChallenge challenge = OtpChallenge.create(
                normalizedPhone,
                purpose,
                codeHash,
                now,
                expiresAt
        );
        OtpChallenge saved = otpChallengeRepository.saveAndFlush(challenge);

        log.info("Issued OTP challenge id={} phone={} purpose={} expiresAt={}",
                saved.getId(), PhoneNormalizer.maskSafe(normalizedPhone), purpose, expiresAt);

        return new OtpIssueResult(
                saved.getId(),
                normalizedPhone,
                purpose,
                plainCode,
                now,
                expiresAt,
                cooldownSeconds
        );
    }

    /**
     * Verifies and atomically consumes an OTP challenge.
     * <p>
     * Uses {@code noRollbackFor = BusinessException.class} so failed attempt increments ({@code attempts++})
     * are durably committed to PostgreSQL when an invalid code is submitted.
     */
    @Transactional(noRollbackFor = BusinessException.class)
    public OtpVerificationView verifyChallenge(String rawPhone, OtpPurpose purpose, String candidateCode) {
        Objects.requireNonNull(purpose, "purpose must not be null");
        String normalizedPhone = PhoneNormalizer.normalize(rawPhone);
        String cleanCandidate = OtpCodeHasher.normalizeCandidateCode(candidateCode);
        Instant now = Instant.now(clock);

        AppProperties.OtpProperties otpProps = appProperties.getOtp();
        int maxAttempts = otpProps.getMaxAttempts();

        OtpChallenge challenge = otpChallengeRepository.findLatestForUpdate(normalizedPhone, purpose)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.OTP_INVALID_OR_EXPIRED,
                        "OTP is invalid or has expired"
                ));

        if (challenge.isConsumed()) {
            log.warn("Rejected double-use of consumed OTP challenge id={} phone={} purpose={}",
                    challenge.getId(), PhoneNormalizer.maskSafe(normalizedPhone), purpose);
            throw new BusinessException(ErrorCode.OTP_INVALID_OR_EXPIRED, "OTP has already been used");
        }

        if (challenge.isExpired(now)) {
            log.warn("Rejected expired OTP challenge id={} phone={} purpose={} expiresAt={}",
                    challenge.getId(), PhoneNormalizer.maskSafe(normalizedPhone), purpose, challenge.getExpiresAt());
            throw new BusinessException(ErrorCode.OTP_INVALID_OR_EXPIRED, "OTP has expired");
        }

        if (challenge.isExhausted(maxAttempts)) {
            log.warn("Rejected exhausted OTP challenge id={} phone={} purpose={} attempts={}",
                    challenge.getId(), PhoneNormalizer.maskSafe(normalizedPhone), purpose, challenge.getAttempts());
            throw new BusinessException(
                    ErrorCode.OTP_RATE_LIMITED,
                    "Maximum OTP verification attempts exceeded. Please request a new code"
            );
        }

        boolean matched = OtpCodeHasher.matches(
                challenge.getCodeHash(),
                normalizedPhone,
                purpose,
                cleanCandidate,
                otpProps.getHmacSecret()
        );

        if (!matched) {
            int updatedAttempts = challenge.incrementAttempts();
            otpChallengeRepository.saveAndFlush(challenge);
            log.warn("Failed OTP verification attempt {}/{} for challenge id={} phone={} purpose={}",
                    updatedAttempts, maxAttempts, challenge.getId(), PhoneNormalizer.maskSafe(normalizedPhone), purpose);

            if (updatedAttempts >= maxAttempts) {
                throw new BusinessException(
                        ErrorCode.OTP_RATE_LIMITED,
                        "Maximum OTP verification attempts exceeded. Please request a new code"
                );
            }
            throw new BusinessException(ErrorCode.OTP_INVALID_OR_EXPIRED, "OTP is invalid or has expired");
        }

        challenge.markConsumed(now);
        otpChallengeRepository.saveAndFlush(challenge);

        log.info("Consumed OTP challenge id={} phone={} purpose={} consumedAt={}",
                challenge.getId(), PhoneNormalizer.maskSafe(normalizedPhone), purpose, now);

        return new OtpVerificationView(
                challenge.getId(),
                normalizedPhone,
                purpose,
                now
        );
    }
}
