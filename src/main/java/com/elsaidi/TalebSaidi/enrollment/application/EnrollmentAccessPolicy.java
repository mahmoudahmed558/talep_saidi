package com.elsaidi.TalebSaidi.enrollment.application;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.enrollment.domain.Enrollment;
import com.elsaidi.TalebSaidi.enrollment.infrastructure.EnrollmentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Central authorization service for student course access (ENR-001, CAT-007, BR-01).
 *
 * <p>Evaluates whether a given student holds an active, non-expired, non-suspended enrollment
 * to a course before permitting access to protected lessons, videos, or attachments.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EnrollmentAccessPolicy {

    private final EnrollmentRepository enrollmentRepository;

    /**
     * Non-throwing access check.
     */
    @Transactional(readOnly = true)
    public boolean canAccessCourse(UUID studentId, UUID courseId) {
        return evaluateAccess(studentId, courseId).isAllowed();
    }

    /**
     * Throwing access assertion: throws {@link BusinessException} with {@link ErrorCode#ENROLLMENT_REQUIRED}
     * if the student cannot access the course.
     */
    @Transactional(readOnly = true)
    public void assertCanAccessCourse(UUID studentId, UUID courseId) {
        EnrollmentAccessDecision decision = evaluateAccess(studentId, courseId);
        if (!decision.isAllowed()) {
            log.warn("Access denied for studentId={} to courseId={}: {}", studentId, courseId, decision);
            throw new BusinessException(ErrorCode.ENROLLMENT_REQUIRED, decision.getDescription());
        }
    }

    /**
     * Evaluates access and returns the detailed decision.
     */
    @Transactional(readOnly = true)
    public EnrollmentAccessDecision evaluateAccess(UUID studentId, UUID courseId) {
        if (studentId == null || courseId == null) {
            return EnrollmentAccessDecision.NOT_ENROLLED;
        }

        Optional<Enrollment> optionalEnrollment = enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId);
        if (optionalEnrollment.isEmpty()) {
            return EnrollmentAccessDecision.NOT_ENROLLED;
        }

        Enrollment enrollment = optionalEnrollment.get();
        Instant now = Instant.now();

        if (enrollment.isRevoked()) {
            return EnrollmentAccessDecision.REVOKED;
        }
        if (enrollment.isSuspended()) {
            return EnrollmentAccessDecision.SUSPENDED;
        }
        if (!enrollment.hasStarted(now)) {
            return EnrollmentAccessDecision.NOT_STARTED_YET;
        }
        if (enrollment.isExpired(now)) {
            return EnrollmentAccessDecision.EXPIRED;
        }
        if (enrollment.isActive(now)) {
            return EnrollmentAccessDecision.GRANTED;
        }

        return EnrollmentAccessDecision.NOT_ENROLLED;
    }

    /**
     * Returns the expiration timestamp of an active enrollment (if finite) so downstream media/file
     * token issuers can clamp signed URL lifetimes so tokens never outlive the enrollment (LRN-004).
     */
    @Transactional(readOnly = true)
    public Optional<Instant> findActiveEnrollmentExpiry(UUID studentId, UUID courseId) {
        if (studentId == null || courseId == null) {
            return Optional.empty();
        }
        Optional<Enrollment> optionalEnrollment = enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId);
        if (optionalEnrollment.isEmpty()) {
            return Optional.empty();
        }
        Enrollment enrollment = optionalEnrollment.get();
        if (!enrollment.isActive(Instant.now())) {
            return Optional.empty();
        }
        return Optional.ofNullable(enrollment.getExpiresAt());
    }
}
