package com.elsaidi.TalebSaidi.identity.application;

import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.identity.api.OtpDeliveryView;
import com.elsaidi.TalebSaidi.identity.api.OtpVerificationView;
import com.elsaidi.TalebSaidi.identity.api.ResendRegistrationOtpRequest;
import com.elsaidi.TalebSaidi.identity.api.StudentRegistrationRequest;
import com.elsaidi.TalebSaidi.identity.api.StudentRegistrationResponse;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.api.VerifyRegistrationOtpRequest;
import com.elsaidi.TalebSaidi.identity.domain.OtpPurpose;
import com.elsaidi.TalebSaidi.identity.domain.PhoneNormalizer;
import com.elsaidi.TalebSaidi.identity.domain.User;
import com.elsaidi.TalebSaidi.identity.domain.UserStatus;
import com.elsaidi.TalebSaidi.identity.infrastructure.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

/**
 * Application service orchestrating the end-to-end Student Registration journey (ID-005):
 * <ol>
 *     <li>Validates Egyptian phone & academic profile, prevents duplicate phone/email, hashes password,
 *         creates {@link UserStatus#PENDING} student account + {@code StudentProfile}, and dispatches OTP SMS.</li>
 *     <li>Verifies the single-use OTP challenge and transitions the student account to {@link UserStatus#ACTIVE}.</li>
 *     <li>Supports resending the registration OTP for pending accounts subject to the 60s resend cooldown.</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StudentRegistrationService {

    private final UserLifecycleService userLifecycleService;
    private final UserRepository userRepository;
    private final OtpDeliveryService otpDeliveryService;
    private final PasswordHashService passwordHashService;
    private final AuditTrailPublisher auditTrailPublisher;

    /**
     * Registers a new student in {@link UserStatus#PENDING} state and dispatches the registration OTP.
     * If SMS delivery fails, the transaction rolls back so no stranded pending user is left without an OTP.
     */
    @Transactional
    public StudentRegistrationResponse registerStudent(StudentRegistrationRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        String normalizedPhone = PhoneNormalizer.normalize(request.phone());

        String normalizedParentPhone = null;
        if (request.parentPhone() != null && !request.parentPhone().isBlank()) {
            normalizedParentPhone = PhoneNormalizer.normalize(request.parentPhone());
            if (normalizedParentPhone.equals(normalizedPhone)) {
                throw new BusinessException(
                        ErrorCode.VALIDATION_FAILED,
                        "Parent phone number must be different from the student's phone number"
                );
            }
        }

        String passwordHash = passwordHashService.hash(request.password());

        final UserAccountView createdAccount;
        try {
            createdAccount = userLifecycleService.createStudentAccount(
                    normalizedPhone,
                    request.email(),
                    passwordHash,
                    request.fullName(),
                    request.gradeLevel(),
                    request.governorate(),
                    normalizedParentPhone,
                    false
            );
        } catch (DataIntegrityViolationException ex) {
            String msg = ex.getMostSpecificCause().getMessage();
            if (msg != null && msg.contains("ux_users_email")) {
                throw new BusinessException(ErrorCode.EMAIL_ALREADY_REGISTERED);
            }
            throw new BusinessException(ErrorCode.PHONE_ALREADY_REGISTERED);
        }

        OtpDeliveryView otpDelivery = otpDeliveryService.requestOtp(normalizedPhone, OtpPurpose.REGISTER);

        log.info("Registered pending student account userId={} phone={} grade={} governorate={}",
                createdAccount.id(),
                createdAccount.maskedPhone(),
                request.gradeLevel(),
                request.governorate().trim());

        auditTrailPublisher.publishAs(
                createdAccount.id(),
                createdAccount.role().name(),
                "STUDENT_REGISTERED",
                "USER",
                createdAccount.id().toString(),
                java.util.Map.of(
                        "phone", createdAccount.maskedPhone(),
                        "gradeLevel", request.gradeLevel().name(),
                        "governorate", request.governorate().trim(),
                        "hasParentPhone", normalizedParentPhone != null
                )
        );

        return new StudentRegistrationResponse(
                createdAccount.id(),
                createdAccount.phone(),
                createdAccount.maskedPhone(),
                createdAccount.fullName(),
                createdAccount.role(),
                createdAccount.status(),
                createdAccount.studentProfile().gradeLevel(),
                createdAccount.studentProfile().governorate(),
                normalizedParentPhone != null ? PhoneNormalizer.maskSafe(normalizedParentPhone) : null,
                otpDelivery
        );
    }

    /**
     * Verifies the student's registration OTP and activates the pending account.
     * Uses {@code noRollbackFor = BusinessException.class} so failed OTP attempt counts are committed.
     */
    @Transactional(noRollbackFor = BusinessException.class)
    public UserAccountView verifyRegistrationOtp(VerifyRegistrationOtpRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        String normalizedPhone = PhoneNormalizer.normalize(request.phone());

        User user = userRepository.findWithProfileByPhone(normalizedPhone)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.OTP_INVALID_OR_EXPIRED,
                        "OTP is invalid or has expired"
                ));

        if (user.getStatus() == UserStatus.ACTIVE) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_STATE_INVALID,
                    "Account is already verified and active"
            );
        }

        if (user.getStatus() != UserStatus.PENDING) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_STATE_INVALID,
                    "Account cannot be verified in its current state"
            );
        }

        OtpVerificationView verified = otpDeliveryService.verifyOtp(
                normalizedPhone,
                OtpPurpose.REGISTER,
                request.code()
        );

        UserAccountView activated = userLifecycleService.activateAccount(user.getId(), verified.consumedAt());

        log.info("Verified OTP and activated student account userId={} phone={} verifiedAt={}",
                activated.id(), activated.maskedPhone(), activated.phoneVerifiedAt());

        auditTrailPublisher.publishAs(
                activated.id(),
                activated.role().name(),
                "STUDENT_ACCOUNT_ACTIVATED",
                "USER",
                activated.id().toString(),
                java.util.Map.of(
                        "phone", activated.maskedPhone(),
                        "verifiedAt", verified.consumedAt().toString()
                )
        );

        return activated;
    }

    /**
     * Resends the registration OTP for an existing {@link UserStatus#PENDING} student account.
     */
    @Transactional
    public OtpDeliveryView resendRegistrationOtp(ResendRegistrationOtpRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        String normalizedPhone = PhoneNormalizer.normalize(request.phone());

        User user = userRepository.findWithProfileByPhone(normalizedPhone)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.USER_NOT_FOUND,
                        "No pending registration found for this phone number"
                ));

        if (user.getStatus() != UserStatus.PENDING) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_STATE_INVALID,
                    "OTP resend is only allowed for pending accounts"
            );
        }

        return otpDeliveryService.requestOtp(normalizedPhone, OtpPurpose.REGISTER);
    }
}
