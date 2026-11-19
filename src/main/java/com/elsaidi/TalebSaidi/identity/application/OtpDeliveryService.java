package com.elsaidi.TalebSaidi.identity.application;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.identity.api.OtpDeliveryView;
import com.elsaidi.TalebSaidi.identity.api.OtpIssueResult;
import com.elsaidi.TalebSaidi.identity.api.OtpVerificationView;
import com.elsaidi.TalebSaidi.identity.domain.OtpPurpose;
import com.elsaidi.TalebSaidi.identity.domain.PhoneNormalizer;
import com.elsaidi.TalebSaidi.identity.infrastructure.OtpChallengeRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Objects;

/**
 * High-level application service orchestrating OTP generation, provider dispatch, and verification (ID-004).
 * <p>
 * Ensures the core security guarantee of ID-004:
 * <b>"فشل المزود لا يفعّل الحساب ولا يكشف OTP" (Provider failure must never activate an account or reveal plaintext OTP).</b>
 */
@Slf4j
@Service
public class OtpDeliveryService {

    private final OtpChallengeService otpChallengeService;
    private final OtpChallengeRepository otpChallengeRepository;
    private final SmsProvider smsProvider;
    private final OtpAbuseGuard otpAbuseGuard;

    @Autowired
    public OtpDeliveryService(
            OtpChallengeService otpChallengeService,
            OtpChallengeRepository otpChallengeRepository,
            SmsProvider smsProvider,
            OtpAbuseGuard otpAbuseGuard) {
        this.otpChallengeService = Objects.requireNonNull(otpChallengeService, "otpChallengeService must not be null");
        this.otpChallengeRepository = Objects.requireNonNull(otpChallengeRepository, "otpChallengeRepository must not be null");
        this.smsProvider = Objects.requireNonNull(smsProvider, "smsProvider must not be null");
        this.otpAbuseGuard = Objects.requireNonNull(otpAbuseGuard, "otpAbuseGuard must not be null");
    }

    /**
     * Issues a new challenge and dispatches the OTP via the configured {@link SmsProvider}.
     * Checks {@link OtpAbuseGuard} BEFORE creating the challenge or calling the SMS provider so exceeding
     * any rate limit or global cap never triggers an SMS charge (ID-012).
     * If SMS dispatch fails, the challenge is immediately invalidated so it cannot be used or brute-forced,
     * and an exception is raised without revealing the OTP.
     *
     * @param rawPhone Egyptian mobile phone number
     * @param purpose  challenge purpose (REGISTER or RESET_PASSWORD)
     * @return public {@link OtpDeliveryView} with masked phone and no plaintext code
     */
    @Transactional
    public OtpDeliveryView requestOtp(String rawPhone, OtpPurpose purpose) {
        String normalizedPhone = PhoneNormalizer.normalize(rawPhone);
        // Enforce OTP pumping / abuse limits BEFORE issuing challenge or sending SMS (ID-012)
        otpAbuseGuard.checkBeforeDispatch(normalizedPhone);

        OtpIssueResult issued = otpChallengeService.issueChallenge(normalizedPhone, purpose);

        SmsSendResult sendResult = smsProvider.sendOtp(issued.normalizedPhone(), issued.plainCode(), purpose);

        if (!sendResult.success()) {
            // Immediate invalidation: SMS failed so challenge must never be accepted
            otpChallengeRepository.expireActiveChallenges(issued.normalizedPhone(), purpose, Instant.now());

            log.error("SMS provider failed to deliver OTP: provider={} phone={} status={} error={}",
                    sendResult.providerName(),
                    PhoneNormalizer.maskSafe(issued.normalizedPhone()),
                    sendResult.status(),
                    sendResult.errorMessage());

            throw new BusinessException(
                    ErrorCode.INTERNAL_SERVER_ERROR,
                    "Failed to deliver verification code. Please check your network and retry"
            );
        }

        return OtpDeliveryView.of(
                issued.challengeId(),
                issued.normalizedPhone(),
                purpose,
                "DISPATCHED",
                issued.resendCooldownSeconds(),
                issued.expiresAt()
        );
    }

    /**
     * Verifies and consumes the OTP challenge.
     */
    public OtpVerificationView verifyOtp(String rawPhone, OtpPurpose purpose, String candidateCode) {
        return otpChallengeService.verifyChallenge(rawPhone, purpose, candidateCode);
    }
}
