package com.elsaidi.TalebSaidi.identity.application;

import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.identity.api.DeleteStudentAccountRequest;
import com.elsaidi.TalebSaidi.identity.api.StudentAccountDeletionResponse;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.domain.PhoneNormalizer;
import com.elsaidi.TalebSaidi.identity.domain.User;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.identity.domain.UserStatus;
import com.elsaidi.TalebSaidi.identity.infrastructure.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Self-service student account profile & irreversible deletion service implementing D-012
 * (Egyptian Personal Data Protection Law 151/2020 compliance for screen A-06 «ضبط حسابك»).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StudentAccountSelfService {

    private final UserRepository userRepository;
    private final UserLifecycleService userLifecycleService;
    private final PasswordHashService passwordHashService;
    private final ActiveSessionStore activeSessionStore;
    private final StudentDataErasurePort studentDataErasurePort;
    private final AuditTrailPublisher auditTrailPublisher;

    @Transactional(readOnly = true)
    public UserAccountView getOwnAccountProfile(UUID studentId) {
        Objects.requireNonNull(studentId, "studentId must not be null");
        UserAccountView view = userLifecycleService.getById(studentId);
        if (view.role() != UserRole.STUDENT) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED, "Endpoint restricted to STUDENT accounts");
        }
        return view;
    }

    @Transactional
    public StudentAccountDeletionResponse deleteOwnAccount(UUID studentId, DeleteStudentAccountRequest request) {
        Objects.requireNonNull(studentId, "studentId must not be null");
        Objects.requireNonNull(request, "request must not be null");

        User user = userRepository.findWithProfileById(studentId)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));

        if (user.getRole() != UserRole.STUDENT) {
            throw new BusinessException(
                    ErrorCode.ACCESS_DENIED,
                    "Self-service account deletion is restricted strictly to STUDENT accounts"
            );
        }

        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new BusinessException(
                    ErrorCode.ACCOUNT_STATE_INVALID,
                    "Only ACTIVE student accounts can perform self-service deletion"
            );
        }

        if (!passwordHashService.matches(request.currentPassword(), user.getPasswordHash())) {
            log.warn("Rejected student self-deletion due to invalid password studentId={}", studentId);
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, "Current password is incorrect");
        }

        String maskedPhoneBeforeErase = PhoneNormalizer.maskSafe(user.getPhone());
        Instant now = Instant.now();

        // 1. Purge devices, lesson watch progress, and in-app notifications immediately (D-012)
        studentDataErasurePort.erasePersonalActivityData(studentId);

        // 2. Anonymize PII, drop student_profiles (orphanRemoval), and free phone number for future reuse
        user.softDisableAndAnonymize();
        User saved = userRepository.saveAndFlush(user);

        // 3. Immediately revoke refresh tokens and active session
        userRepository.revokeActiveRefreshTokens(studentId, now);
        activeSessionStore.evictSession(studentId);

        // 4. Record append-only audit trail without storing raw PII
        Map<String, Object> meta = new HashMap<>();
        meta.put("maskedPhoneBeforeErase", maskedPhoneBeforeErase);
        meta.put("erasedEntities", "student_profiles,devices,lesson_progress,notifications,refresh_tokens");
        if (request.reason() != null && !request.reason().isBlank()) {
            meta.put("reason", request.reason().trim());
        }
        auditTrailPublisher.publishAs(
                studentId,
                UserRole.STUDENT.name(),
                "STUDENT_SELF_DELETED_ACCOUNT",
                "USER",
                studentId.toString(),
                meta
        );

        log.info("Completed D-012 student self-service account deletion and anonymization studentId={}", studentId);
        return new StudentAccountDeletionResponse(saved.getId(), saved.getStatus().name(), now);
    }
}
