package com.elsaidi.TalebSaidi.enrollment.application;

import com.elsaidi.TalebSaidi.catalog.application.CourseCatalogGateway;
import com.elsaidi.TalebSaidi.catalog.application.CourseSummaryDto;
import com.elsaidi.TalebSaidi.catalog.domain.CourseStatus;
import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.TeacherQuotaGuard;
import com.elsaidi.TalebSaidi.enrollment.api.RedeemActivationCodeRequest;
import com.elsaidi.TalebSaidi.enrollment.api.RedeemActivationCodeResponse;
import com.elsaidi.TalebSaidi.enrollment.domain.ActivationCodeHasher;
import com.elsaidi.TalebSaidi.enrollment.domain.ActivationCodeStatus;
import com.elsaidi.TalebSaidi.enrollment.domain.Enrollment;
import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentSource;
import com.elsaidi.TalebSaidi.enrollment.infrastructure.EnrollmentRepository;
import com.elsaidi.TalebSaidi.teacherspace.api.PublicTeacherProfileView;
import com.elsaidi.TalebSaidi.teacherspace.application.TeacherSpaceService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Atomic, race-condition-proof single-use activation code redemption service (ENR-003, DB-010 Pattern 1, BR-05).
 *
 * <p><strong>Concurrency & Transactional Guarantees:</strong>
 * <ul>
 *   <li>Uses a single PostgreSQL atomic conditional {@code UPDATE ... FROM ... WHERE status = 'NEW' RETURNING ...}
 *       statement inside a transaction so at most ONE concurrent request can ever claim a code.</li>
 *   <li>If any downstream validation fails (course unpublished, teacher suspended, student already actively enrolled,
 *       enrollment suspended, or teacher student quota exceeded), the transaction rolls back cleanly so the code
 *       remains {@code NEW} and is never accidentally burned.</li>
 *   <li><strong>Network-retry idempotency:</strong> If the exact same student replays a code they already redeemed,
 *       returns their existing enrollment with {@code idempotentReplay = true}; any other student receives
 *       {@code 409 BIZ-002 ACTIVATION_CODE_ALREADY_USED}.</li>
 *   <li>Plaintext codes and hashes are NEVER written to logs or {@code audit_log}.</li>
 * </ul>
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ActivationCodeRedemptionService {

    private static final String ATOMIC_CLAIM_SQL = """
            UPDATE activation_codes c
            SET status = 'USED',
                used_by = :studentId,
                used_at = :now
            FROM activation_code_batches b
            WHERE c.batch_id = b.id
              AND c.code_hash = :codeHash
              AND c.status = 'NEW'
              AND (b.expires_at IS NULL OR b.expires_at > :now)
            RETURNING c.id AS code_id,
                      c.batch_id AS batch_id,
                      b.teacher_id AS teacher_id,
                      b.course_id AS course_id,
                      b.expires_at AS batch_expires_at
            """;

    private static final String INSPECT_CODE_SQL = """
            SELECT c.id AS code_id,
                   c.batch_id AS batch_id,
                   c.status AS status,
                   c.used_by AS used_by,
                   b.teacher_id AS teacher_id,
                   b.course_id AS course_id,
                   b.expires_at AS batch_expires_at
            FROM activation_codes c
            JOIN activation_code_batches b ON b.id = c.batch_id
            WHERE c.code_hash = :codeHash
            """;

    private final JdbcClient jdbcClient;
    private final EnrollmentRepository enrollmentRepository;
    private final CourseCatalogGateway courseCatalogGateway;
    private final TeacherSpaceService teacherSpaceService;
    private final TeacherQuotaGuard teacherQuotaGuard;
    private final AuditTrailPublisher auditTrailPublisher;
    private final AppProperties appProperties;

    @Transactional
    public RedeemActivationCodeResponse redeem(UUID studentId, RedeemActivationCodeRequest request) {
        Objects.requireNonNull(studentId, "studentId must not be null");
        Objects.requireNonNull(request, "request must not be null");

        String hmacSecret = appProperties.getEnrollment().getActivationCodeHmacSecret();
        String codeHash = ActivationCodeHasher.hash(request.code(), hmacSecret);
        Instant now = Instant.now();

        Optional<ClaimedCodeRow> claimedOpt = jdbcClient.sql(ATOMIC_CLAIM_SQL)
                .param("studentId", studentId)
                .param("now", Timestamp.from(now))
                .param("codeHash", codeHash)
                .query((rs, rowNum) -> {
                    Timestamp expTs = rs.getTimestamp("batch_expires_at");
                    return new ClaimedCodeRow(
                            rs.getLong("code_id"),
                            rs.getObject("batch_id", UUID.class),
                            rs.getObject("teacher_id", UUID.class),
                            rs.getObject("course_id", UUID.class),
                            expTs != null ? expTs.toInstant() : null
                    );
                })
                .optional();

        if (claimedOpt.isEmpty()) {
            return handleUnclaimedCode(studentId, codeHash, now);
        }

        ClaimedCodeRow claimed = claimedOpt.get();

        // 1. Verify course exists & is PUBLISHED (BR-01) and owning teacher space is ACTIVE
        CourseSummaryDto course = courseCatalogGateway.findCourseSummary(claimed.courseId())
                .filter(c -> c.status() == CourseStatus.PUBLISHED)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.ACTIVATION_CODE_INVALID,
                        "Course associated with this activation code is not available for enrollment"));

        PublicTeacherProfileView teacher;
        try {
            teacher = teacherSpaceService.getPublicTeacherProfile(claimed.teacherId());
        } catch (BusinessException ex) {
            throw new BusinessException(
                    ErrorCode.ACTIVATION_CODE_INVALID,
                    "Teacher space associated with this activation code is currently unavailable");
        }

        // 2. Create or renew enrollment cleanly (protecting against burning a fresh code if already actively enrolled)
        Enrollment enrollment = createOrRenewEnrollment(studentId, claimed, now);

        // 3. Immutable audit record (strictly metadata only — ZERO plaintext codes or hashes)
        Map<String, Object> auditMeta = new LinkedHashMap<>();
        auditMeta.put("studentId", studentId.toString());
        auditMeta.put("courseId", claimed.courseId().toString());
        auditMeta.put("teacherId", claimed.teacherId().toString());
        auditMeta.put("batchId", claimed.batchId().toString());
        auditMeta.put("codeId", claimed.codeId());
        if (claimed.batchExpiresAt() != null) {
            auditMeta.put("expiresAt", claimed.batchExpiresAt().toString());
        }
        auditTrailPublisher.publish(
                "ACTIVATION_CODE_REDEEMED",
                "ENROLLMENT",
                enrollment.getId().toString(),
                auditMeta);

        log.info("ENROLLMENT_EVENT=ACTIVATION_CODE_REDEEMED enrollmentId={} studentId={} courseId={} batchId={} codeId={}",
                enrollment.getId(), studentId, claimed.courseId(), claimed.batchId(), claimed.codeId());

        return new RedeemActivationCodeResponse(
                enrollment.getId(),
                course.id(),
                course.title(),
                course.slug(),
                teacher.teacherId(),
                teacher.displayName(),
                enrollment.getStatus(),
                enrollment.getStartsAt(),
                enrollment.getExpiresAt(),
                false
        );
    }

    private Enrollment createOrRenewEnrollment(UUID studentId, ClaimedCodeRow claimed, Instant now) {
        Optional<Enrollment> existingOpt = enrollmentRepository.findByStudentIdAndCourseId(studentId, claimed.courseId());
        if (existingOpt.isPresent()) {
            Enrollment existing = existingOpt.get();
            if (existing.isRevoked()) {
                throw new BusinessException(
                        ErrorCode.ENROLLMENT_REQUIRED,
                        "Your enrollment in this course has been revoked. Please contact your teacher");
            }
            if (existing.isSuspended()) {
                throw new BusinessException(
                        ErrorCode.ENROLLMENT_REQUIRED,
                        "Your enrollment in this course is suspended. Please contact your teacher");
            }
            if (existing.isActive(now)) {
                // Roll back so the fresh activation code is NOT wasted
                throw new BusinessException(
                        ErrorCode.CONCURRENCY_CONFLICT,
                        "You already have an active enrollment in this course");
            }
            // Expired enrollment: renew via this activation code
            existing.renewFromCode(now, claimed.batchExpiresAt());
            return enrollmentRepository.saveAndFlush(existing);
        }

        // New enrollment: enforce teacher space student quota (TEN-006)
        teacherQuotaGuard.assertCanEnrollNewStudent(claimed.teacherId(), studentId);

        try {
            Enrollment created = Enrollment.create(
                    studentId,
                    claimed.courseId(),
                    EnrollmentSource.CODE,
                    now,
                    claimed.batchExpiresAt());
            return enrollmentRepository.saveAndFlush(created);
        } catch (DataIntegrityViolationException ex) {
            // Concurrent attempt by same student using two different codes for the same course (ux_enrollment)
            throw new BusinessException(
                    ErrorCode.CONCURRENCY_CONFLICT,
                    "You already have an enrollment in this course");
        }
    }

    private RedeemActivationCodeResponse handleUnclaimedCode(UUID studentId, String codeHash, Instant now) {
        Optional<InspectedCodeRow> inspectedOpt = jdbcClient.sql(INSPECT_CODE_SQL)
                .param("codeHash", codeHash)
                .query((rs, rowNum) -> {
                    Timestamp expTs = rs.getTimestamp("batch_expires_at");
                    return new InspectedCodeRow(
                            rs.getLong("code_id"),
                            rs.getObject("batch_id", UUID.class),
                            ActivationCodeStatus.valueOf(rs.getString("status")),
                            rs.getObject("used_by", UUID.class),
                            rs.getObject("teacher_id", UUID.class),
                            rs.getObject("course_id", UUID.class),
                            expTs != null ? expTs.toInstant() : null
                    );
                })
                .optional();

        if (inspectedOpt.isEmpty()) {
            throw new BusinessException(ErrorCode.ACTIVATION_CODE_INVALID, "Activation code is invalid");
        }

        InspectedCodeRow inspected = inspectedOpt.get();
        if (inspected.status() == ActivationCodeStatus.USED) {
            // Idempotency for network retries: same student replaying their own already-redeemed code
            if (studentId.equals(inspected.usedBy())) {
                Enrollment enrollment = enrollmentRepository.findByStudentIdAndCourseId(studentId, inspected.courseId())
                        .orElseThrow(() -> new BusinessException(ErrorCode.ACTIVATION_CODE_ALREADY_USED));
                CourseSummaryDto course = courseCatalogGateway.findCourseSummary(inspected.courseId()).orElse(null);
                String teacherName = "";
                try {
                    teacherName = teacherSpaceService.getPublicTeacherProfile(inspected.teacherId()).displayName();
                } catch (BusinessException ignored) {
                    // Teacher may have been suspended after original redemption; still return idempotent record
                }
                log.info("ENROLLMENT_EVENT=ACTIVATION_CODE_IDEMPOTENT_REPLAY enrollmentId={} studentId={} courseId={} codeId={}",
                        enrollment.getId(), studentId, inspected.courseId(), inspected.codeId());
                return new RedeemActivationCodeResponse(
                        enrollment.getId(),
                        inspected.courseId(),
                        course != null ? course.title() : "",
                        course != null ? course.slug() : "",
                        inspected.teacherId(),
                        teacherName,
                        enrollment.getStatus(),
                        enrollment.getStartsAt(),
                        enrollment.getExpiresAt(),
                        true
                );
            }
            throw new BusinessException(ErrorCode.ACTIVATION_CODE_ALREADY_USED);
        }

        if (inspected.status() == ActivationCodeStatus.REVOKED) {
            throw new BusinessException(ErrorCode.ACTIVATION_CODE_INVALID, "Activation code has been revoked");
        }

        if (inspected.batchExpiresAt() != null && !now.isBefore(inspected.batchExpiresAt())) {
            throw new BusinessException(ErrorCode.ACTIVATION_CODE_INVALID, "Activation code has expired");
        }

        throw new BusinessException(ErrorCode.ACTIVATION_CODE_INVALID, "Activation code cannot be redeemed");
    }

    private record ClaimedCodeRow(
            long codeId,
            UUID batchId,
            UUID teacherId,
            UUID courseId,
            Instant batchExpiresAt
    ) {
    }

    private record InspectedCodeRow(
            long codeId,
            UUID batchId,
            ActivationCodeStatus status,
            UUID usedBy,
            UUID teacherId,
            UUID courseId,
            Instant batchExpiresAt
    ) {
    }
}
