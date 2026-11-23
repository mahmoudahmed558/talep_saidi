package com.elsaidi.TalebSaidi.identity.application;

import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.SupportPermission;
import com.elsaidi.TalebSaidi.identity.api.DeviceResetResponse;
import com.elsaidi.TalebSaidi.identity.api.OtpDeliveryView;
import com.elsaidi.TalebSaidi.identity.api.SupportScopeView;
import com.elsaidi.TalebSaidi.identity.api.SupportStudentSessionView;
import com.elsaidi.TalebSaidi.identity.api.SupportStudentSummaryView;
import com.elsaidi.TalebSaidi.identity.domain.OtpPurpose;
import com.elsaidi.TalebSaidi.identity.domain.PhoneNormalizer;
import com.elsaidi.TalebSaidi.identity.domain.StudentProfile;
import com.elsaidi.TalebSaidi.identity.domain.User;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.identity.domain.UserStatus;
import com.elsaidi.TalebSaidi.identity.infrastructure.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Bounded operational service for {@code SUPPORT} scope (TEN-007, final.pdf pp. 20, 61).
 *
 * <p>Security guarantees:
 * <ul>
 *   <li>Strictly targets {@link UserRole#STUDENT} accounts; touching teacher or super-admin accounts fails closed.</li>
 *   <li>Requires a non-blank operational reason and writes every access/mutation to append-only {@code audit_log}.</li>
 *   <li>Never exposes password hashes, JWT/refresh tokens, activeSessionId UUIDs, or plaintext OTP codes.</li>
 * </ul></p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SupportOperationsService {

    private static final int MAX_SEARCH_LIMIT = 25;

    private final UserRepository userRepository;
    private final DeviceManagementService deviceManagementService;
    private final OtpDeliveryService otpDeliveryService;
    private final AuditTrailPublisher auditTrailPublisher;

    public SupportScopeView getSupportScope(AuthenticatedUser actor) {
        return new SupportScopeView(
                actor.userId(),
                actor.role(),
                EnumSet.allOf(SupportPermission.class),
                SupportPermission.FORBIDDEN_AREAS
        );
    }

    @Transactional
    public List<SupportStudentSummaryView> searchStudents(
            String rawQuery,
            String rawReason,
            int limit,
            AuthenticatedUser actor) {
        String reason = validateReason(rawReason);
        String query = validateSearchQuery(rawQuery);
        int boundedLimit = Math.max(1, Math.min(limit, MAX_SEARCH_LIMIT));

        String normalizedPhone = tryNormalizeEgyptianPhone(query);
        List<User> students = userRepository.searchStudents(query, normalizedPhone, PageRequest.of(0, boundedLimit));

        String safeQueryLog = normalizedPhone != null ? PhoneNormalizer.maskSafe(normalizedPhone) : redactDigits(query);
        auditTrailPublisher.publishAs(
                actor.userId(),
                actor.role(),
                "SUPPORT_STUDENT_SEARCH",
                "STUDENT_SEARCH",
                actor.userId().toString(),
                Map.of(
                        "reason", reason,
                        "query", safeQueryLog,
                        "resultCount", students.size()
                )
        );

        return students.stream().map(this::toSupportStudentView).toList();
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public SupportStudentSummaryView getStudentSummary(UUID studentId, String rawReason, AuthenticatedUser actor) {
        String reason = validateReason(rawReason);
        User target = findAndAssertStudentTarget(studentId, actor, reason, "VIEW_STUDENT");

        auditTrailPublisher.publishAs(
                actor.userId(),
                actor.role(),
                "SUPPORT_STUDENT_VIEW",
                "USER",
                studentId.toString(),
                Map.of(
                        "reason", reason,
                        "maskedPhone", PhoneNormalizer.maskSafe(target.getPhone())
                )
        );
        return toSupportStudentView(target);
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public DeviceResetResponse resetStudentDeviceAndSession(UUID studentId, String rawReason, AuthenticatedUser actor) {
        String reason = validateReason(rawReason);
        User target = findAndAssertStudentTarget(studentId, actor, reason, "RESET_DEVICES");

        DeviceResetResponse result = deviceManagementService.resetDevices(studentId, actor.userId());
        auditTrailPublisher.publishAs(
                actor.userId(),
                actor.role(),
                "SUPPORT_DEVICE_SESSION_RESET",
                "USER",
                studentId.toString(),
                Map.of(
                        "reason", reason,
                        "maskedPhone", PhoneNormalizer.maskSafe(target.getPhone()),
                        "revokedDevicesCount", result.revokedDevicesCount(),
                        "revokedRefreshTokensCount", result.revokedRefreshTokensCount()
                )
        );
        return result;
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public OtpDeliveryView resendStudentOtp(
            UUID studentId,
            OtpPurpose purpose,
            String rawReason,
            AuthenticatedUser actor) {
        Objects.requireNonNull(purpose, "purpose must not be null");
        String reason = validateReason(rawReason);
        User target = findAndAssertStudentTarget(studentId, actor, reason, "RESEND_OTP");

        validateOtpResendPolicy(target, purpose);
        OtpDeliveryView view = otpDeliveryService.requestOtp(target.getPhone(), purpose);

        auditTrailPublisher.publishAs(
                actor.userId(),
                actor.role(),
                "SUPPORT_OTP_RESEND",
                "USER",
                studentId.toString(),
                Map.of(
                        "reason", reason,
                        "purpose", purpose.name(),
                        "challengeId", view.challengeId().toString(),
                        "maskedPhone", view.maskedPhone()
                )
        );
        return view;
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public SupportStudentSummaryView unlockStudentAccount(UUID studentId, String rawReason, AuthenticatedUser actor) {
        String reason = validateReason(rawReason);
        User target = findAndAssertStudentTarget(studentId, actor, reason, "UNLOCK_STUDENT");

        target.clearLockout();
        userRepository.save(target);

        auditTrailPublisher.publishAs(
                actor.userId(),
                actor.role(),
                "SUPPORT_STUDENT_UNLOCKED",
                "USER",
                studentId.toString(),
                Map.of(
                        "reason", reason,
                        "maskedPhone", PhoneNormalizer.maskSafe(target.getPhone())
                )
        );
        return toSupportStudentView(target);
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public SupportStudentSessionView getStudentSessionDetails(UUID studentId, String rawReason, AuthenticatedUser actor) {
        String reason = validateReason(rawReason);
        User target = findAndAssertStudentTarget(studentId, actor, reason, "VIEW_SESSION_DETAILS");

        long activeDevices = deviceManagementService.countActiveDevices(target.getId());
        boolean isLocked = target.isLocked(Instant.now());

        auditTrailPublisher.publishAs(
                actor.userId(),
                actor.role(),
                "SUPPORT_STUDENT_SESSION_VIEW",
                "USER",
                studentId.toString(),
                Map.of(
                        "reason", reason,
                        "maskedPhone", PhoneNormalizer.maskSafe(target.getPhone()),
                        "hasActiveSession", target.getActiveSessionId() != null,
                        "activeDevices", activeDevices,
                        "isLocked", isLocked
                )
        );

        return new SupportStudentSessionView(
                target.getId(),
                PhoneNormalizer.maskSafe(target.getPhone()),
                target.getActiveSessionId() != null,
                activeDevices,
                target.getFailedLoginCount(),
                isLocked,
                target.getLockedUntil()
        );
    }

    private User findAndAssertStudentTarget(UUID studentId, AuthenticatedUser actor, String reason, String attemptedOp) {
        User target = userRepository.findWithProfileById(studentId)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
        if (target.getRole() != UserRole.STUDENT) {
            auditTrailPublisher.publishAs(
                    actor.userId(),
                    actor.role(),
                    "SUPPORT_DENIED_NON_STUDENT_ACCESS",
                    "USER",
                    studentId.toString(),
                    Map.of(
                            "reason", reason,
                            "attemptedOp", attemptedOp,
                            "targetRole", target.getRole().name()
                    )
            );
            throw new BusinessException(
                    ErrorCode.SUPPORT_TARGET_NOT_STUDENT,
                    "Support operations are strictly restricted to STUDENT accounts"
            );
        }
        return target;
    }

    private void validateOtpResendPolicy(User target, OtpPurpose purpose) {
        UserStatus status = target.getStatus();
        if (status == UserStatus.SUSPENDED || status == UserStatus.DELETED) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_STATE_INVALID,
                    "Cannot resend OTP for a suspended or deleted student account"
            );
        }
        if (purpose == OtpPurpose.REGISTER && status != UserStatus.PENDING) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_STATE_INVALID,
                    "REGISTER OTP resend is only allowed for PENDING accounts"
            );
        }
        if (purpose == OtpPurpose.RESET_PASSWORD && status != UserStatus.ACTIVE) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_STATE_INVALID,
                    "RESET_PASSWORD OTP resend is only allowed for ACTIVE accounts"
            );
        }
    }

    private SupportStudentSummaryView toSupportStudentView(User student) {
        StudentProfile profile = student.getStudentProfile();
        long activeDevices = deviceManagementService.countActiveDevices(student.getId());
        return new SupportStudentSummaryView(
                student.getId(),
                student.getFullName(),
                PhoneNormalizer.maskSafe(student.getPhone()),
                student.getStatus(),
                profile != null ? profile.getGradeLevel() : null,
                profile != null ? profile.getGovernorate() : null,
                student.getPhoneVerifiedAt(),
                student.getActiveSessionId() != null,
                activeDevices,
                student.getLockedUntil(),
                student.getCreatedAt()
        );
    }

    private String validateReason(String rawReason) {
        if (rawReason == null || rawReason.isBlank() || rawReason.trim().length() < 5) {
            throw new BusinessException(
                    ErrorCode.SUPPORT_REASON_REQUIRED,
                    "Support actions require a meaningful operational reason (at least 5 characters)"
            );
        }
        String trimmed = rawReason.trim();
        return trimmed.length() > 300 ? trimmed.substring(0, 300) : trimmed;
    }

    private String validateSearchQuery(String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank() || rawQuery.trim().length() < 2) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "Search query must be at least 2 characters"
            );
        }
        return rawQuery.trim();
    }

    private String tryNormalizeEgyptianPhone(String query) {
        try {
            return PhoneNormalizer.normalize(query);
        } catch (RuntimeException ex) {
            return "__NO_EXACT_PHONE__";
        }
    }

    private String redactDigits(String input) {
        if (input == null) {
            return "";
        }
        return input.replaceAll("\\d{4,}", "****");
    }
}
