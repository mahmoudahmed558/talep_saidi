package com.elsaidi.TalebSaidi.enrollment.application;

import com.elsaidi.TalebSaidi.catalog.application.CourseCatalogGateway;
import com.elsaidi.TalebSaidi.catalog.application.CourseSummaryDto;
import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.PlatformRoles;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.common.security.TeacherQuotaGuard;
import com.elsaidi.TalebSaidi.common.security.TeacherScope;
import com.elsaidi.TalebSaidi.common.security.TenantDatabaseSessionHelper;
import com.elsaidi.TalebSaidi.enrollment.api.EnrollmentActionRequest;
import com.elsaidi.TalebSaidi.enrollment.api.EnrollmentStatusChangedEvent;
import com.elsaidi.TalebSaidi.enrollment.api.ManualEnrollRequest;
import com.elsaidi.TalebSaidi.enrollment.api.TeacherCourseEnrollmentView;
import com.elsaidi.TalebSaidi.enrollment.api.UpdateEnrollmentExpirationRequest;
import com.elsaidi.TalebSaidi.enrollment.domain.Enrollment;
import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentSource;
import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentStatus;
import com.elsaidi.TalebSaidi.enrollment.infrastructure.EnrollmentRepository;
import com.elsaidi.TalebSaidi.identity.api.UserSummaryView;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Teacher-scoped enrollment management service enforcing strict multi-tenant boundary checks,
 * mandatory operational reasons, append-only audit logging, and student notifications
 * (ENR-001, ENR-005, TEN-003, TEN-006, BR-13).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TeacherEnrollmentService {

    private final EnrollmentRepository enrollmentRepository;
    private final CourseCatalogGateway courseCatalogGateway;
    private final UserLifecycleService userLifecycleService;
    private final TeacherScope teacherScope;
    private final TenantDatabaseSessionHelper tenantDbSessionHelper;
    private final TeacherQuotaGuard teacherQuotaGuard;
    private final AuditTrailPublisher auditTrailPublisher;
    private final ApplicationEventPublisher eventPublisher;

    /**
     * Teacher-scoped search across all courses in the teacher's space (or filtered to a specific owned course),
     * supporting optional status filter and Arabic/English name or Egyptian phone query (ENR-005).
     */
    @Transactional(readOnly = true)
    public Page<TeacherCourseEnrollmentView> searchTeacherEnrollments(
            UUID courseIdOrNull,
            EnrollmentStatus statusOrNull,
            String queryOrNull,
            Pageable pageable) {
        UUID effectiveTeacherId = requireAuthorizedSpace(StaffPermission.STUDENTS_VIEW);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        Map<UUID, CourseSummaryDto> scopedCourses;
        if (courseIdOrNull != null) {
            CourseSummaryDto course = requireCourseInTeacherSpace(courseIdOrNull, StaffPermission.STUDENTS_VIEW);
            scopedCourses = Map.of(course.id(), course);
        } else {
            scopedCourses = courseCatalogGateway.findCoursesByTeacherId(effectiveTeacherId);
            if (scopedCourses.isEmpty()) {
                return new PageImpl<>(List.of(), pageable, 0);
            }
        }

        return executeScopedEnrollmentQuery(scopedCourses, statusOrNull, queryOrNull, pageable);
    }

    /**
     * Lists and optionally filters enrolled students for a single course within the teacher's authorized space.
     */
    @Transactional(readOnly = true)
    public Page<TeacherCourseEnrollmentView> getCourseEnrollments(
            UUID courseId,
            EnrollmentStatus statusOrNull,
            String queryOrNull,
            Pageable pageable) {
        CourseSummaryDto course = requireCourseInTeacherSpace(courseId, StaffPermission.STUDENTS_VIEW);
        tenantDbSessionHelper.bindTransactionTenant(course.teacherId());
        return executeScopedEnrollmentQuery(Map.of(course.id(), course), statusOrNull, queryOrNull, pageable);
    }

    /**
     * Manually grants (or explicitly re-grants a previously revoked/expired enrollment) to a STUDENT
     * with a mandatory operational reason, quota enforcement, audit trail, and student notification (ENR-005).
     */
    @Transactional
    public TeacherCourseEnrollmentView manualEnroll(UUID courseId, ManualEnrollRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        AuthenticatedUser actor = requireTeacherOwnerActor();
        CourseSummaryDto course = requireCourseInTeacherSpace(courseId, StaffPermission.STUDENTS_VIEW);
        tenantDbSessionHelper.bindTransactionTenant(course.teacherId());

        UserSummaryView studentSummary = requireStudentTarget(request.studentId());
        Instant now = Instant.now();

        Optional<Enrollment> existingOpt = enrollmentRepository.findByStudentIdAndCourseId(request.studentId(), courseId);
        Enrollment saved;
        EnrollmentStatus previousStatus;

        if (existingOpt.isPresent()) {
            Enrollment existing = existingOpt.get();
            previousStatus = existing.getStatus();
            if (existing.getStatus() == EnrollmentStatus.ACTIVE || existing.getStatus() == EnrollmentStatus.SUSPENDED) {
                throw new BusinessException(ErrorCode.CONCURRENCY_CONFLICT, "Student is already enrolled in this course");
            }
            // Explicit manual re-grant of a REVOKED or EXPIRED enrollment
            existing.regrantManual(request.startsAt(), request.expiresAt(), request.reason(), actor.userId(), now);
            saved = enrollmentRepository.saveAndFlush(existing);
        } else {
            previousStatus = null;
            teacherQuotaGuard.assertCanEnrollNewStudent(course.teacherId(), request.studentId());
            Enrollment enrollment = Enrollment.create(
                    request.studentId(),
                    courseId,
                    EnrollmentSource.MANUAL,
                    request.startsAt() != null ? request.startsAt() : now,
                    request.expiresAt()
            );
            enrollment.markManualGrantReason(request.reason(), actor.userId(), now);
            saved = enrollmentRepository.saveAndFlush(enrollment);
        }

        publishAuditAndNotification(
                "ENROLLMENT_MANUAL_GRANTED",
                EnrollmentStatusChangedEvent.Action.GRANTED,
                saved,
                course,
                previousStatus,
                saved.getStatusReason(),
                actor.userId(),
                now
        );

        return toView(saved, studentSummary, course, now);
    }

    /**
     * Temporarily suspends a student's enrollment with a mandatory reason, audit log, and student notification (ENR-005, BR-13).
     */
    @Transactional
    public TeacherCourseEnrollmentView suspendEnrollment(
            UUID courseId,
            UUID studentId,
            EnrollmentActionRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        AuthenticatedUser actor = requireTeacherOwnerActor();
        CourseSummaryDto course = requireCourseInTeacherSpace(courseId, StaffPermission.STUDENTS_VIEW);
        tenantDbSessionHelper.bindTransactionTenant(course.teacherId());

        Enrollment enrollment = enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Enrollment not found"));

        EnrollmentStatus previousStatus = enrollment.getStatus();
        Instant now = Instant.now();
        enrollment.suspend(request.reason(), actor.userId(), now);
        Enrollment saved = enrollmentRepository.saveAndFlush(enrollment);

        publishAuditAndNotification(
                "ENROLLMENT_SUSPENDED",
                EnrollmentStatusChangedEvent.Action.SUSPENDED,
                saved,
                course,
                previousStatus,
                saved.getStatusReason(),
                actor.userId(),
                now
        );

        UserSummaryView studentSummary = userLifecycleService.getSummariesByIds(Set.of(studentId)).get(studentId);
        return toView(saved, studentSummary, course, now);
    }

    /**
     * Reactivates a temporarily suspended enrollment with a mandatory reason, audit log, and student notification (ENR-005).
     */
    @Transactional
    public TeacherCourseEnrollmentView reactivateEnrollment(
            UUID courseId,
            UUID studentId,
            EnrollmentActionRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        AuthenticatedUser actor = requireTeacherOwnerActor();
        CourseSummaryDto course = requireCourseInTeacherSpace(courseId, StaffPermission.STUDENTS_VIEW);
        tenantDbSessionHelper.bindTransactionTenant(course.teacherId());

        Enrollment enrollment = enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Enrollment not found"));

        EnrollmentStatus previousStatus = enrollment.getStatus();
        Instant now = Instant.now();
        enrollment.reactivate(request.reason(), actor.userId(), now);
        Enrollment saved = enrollmentRepository.saveAndFlush(enrollment);

        publishAuditAndNotification(
                "ENROLLMENT_REACTIVATED",
                EnrollmentStatusChangedEvent.Action.REACTIVATED,
                saved,
                course,
                previousStatus,
                saved.getStatusReason(),
                actor.userId(),
                now
        );

        UserSummaryView studentSummary = userLifecycleService.getSummariesByIds(Set.of(studentId)).get(studentId);
        return toView(saved, studentSummary, course, now);
    }

    /**
     * Permanently revokes a student's enrollment with a mandatory reason, immediately blocking all course/lesson/video
     * access, recording an audit log entry, and notifying the student (ENR-005).
     */
    @Transactional
    public TeacherCourseEnrollmentView revokeEnrollment(
            UUID courseId,
            UUID studentId,
            EnrollmentActionRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        AuthenticatedUser actor = requireTeacherOwnerActor();
        CourseSummaryDto course = requireCourseInTeacherSpace(courseId, StaffPermission.STUDENTS_VIEW);
        tenantDbSessionHelper.bindTransactionTenant(course.teacherId());

        Enrollment enrollment = enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Enrollment not found"));

        EnrollmentStatus previousStatus = enrollment.getStatus();
        Instant now = Instant.now();
        enrollment.revoke(request.reason(), actor.userId(), now);
        Enrollment saved = enrollmentRepository.saveAndFlush(enrollment);

        publishAuditAndNotification(
                "ENROLLMENT_REVOKED",
                EnrollmentStatusChangedEvent.Action.REVOKED,
                saved,
                course,
                previousStatus,
                saved.getStatusReason(),
                actor.userId(),
                now
        );

        UserSummaryView studentSummary = userLifecycleService.getSummariesByIds(Set.of(studentId)).get(studentId);
        return toView(saved, studentSummary, course, now);
    }

    /**
     * Updates or extends the expiration date of an existing non-revoked enrollment with a mandatory reason (ENR-005).
     */
    @Transactional
    public TeacherCourseEnrollmentView updateEnrollmentExpiration(
            UUID courseId,
            UUID studentId,
            UpdateEnrollmentExpirationRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        AuthenticatedUser actor = requireTeacherOwnerActor();
        CourseSummaryDto course = requireCourseInTeacherSpace(courseId, StaffPermission.STUDENTS_VIEW);
        tenantDbSessionHelper.bindTransactionTenant(course.teacherId());

        Enrollment enrollment = enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Enrollment not found"));

        EnrollmentStatus previousStatus = enrollment.getStatus();
        Instant now = Instant.now();
        enrollment.updateExpiration(request.expiresAt(), request.reason(), actor.userId(), now);
        Enrollment saved = enrollmentRepository.saveAndFlush(enrollment);

        publishAuditAndNotification(
                "ENROLLMENT_EXPIRATION_UPDATED",
                EnrollmentStatusChangedEvent.Action.EXPIRATION_UPDATED,
                saved,
                course,
                previousStatus,
                saved.getStatusReason(),
                actor.userId(),
                now
        );

        UserSummaryView studentSummary = userLifecycleService.getSummariesByIds(Set.of(studentId)).get(studentId);
        return toView(saved, studentSummary, course, now);
    }

    private Page<TeacherCourseEnrollmentView> executeScopedEnrollmentQuery(
            Map<UUID, CourseSummaryDto> scopedCourses,
            EnrollmentStatus statusOrNull,
            String queryOrNull,
            Pageable pageable) {
        Set<UUID> courseIds = scopedCourses.keySet();
        Page<Enrollment> page;
        Map<UUID, UserSummaryView> studentSummaries;

        if (queryOrNull != null && !queryOrNull.isBlank()) {
            List<UUID> candidateStudentIds = enrollmentRepository.findDistinctStudentIdsByCourseIdsAndStatus(courseIds, statusOrNull);
            if (candidateStudentIds.isEmpty()) {
                return new PageImpl<>(List.of(), pageable, 0);
            }
            studentSummaries = userLifecycleService.searchSummariesByIdsAndQuery(candidateStudentIds, queryOrNull);
            if (studentSummaries.isEmpty()) {
                return new PageImpl<>(List.of(), pageable, 0);
            }
            page = enrollmentRepository.findScopedEnrollmentsForStudents(
                    courseIds, studentSummaries.keySet(), statusOrNull, pageable);
        } else {
            page = enrollmentRepository.findScopedEnrollments(courseIds, statusOrNull, pageable);
            if (page.isEmpty()) {
                return new PageImpl<>(List.of(), pageable, 0);
            }
            Set<UUID> studentIds = page.getContent().stream().map(Enrollment::getStudentId).collect(Collectors.toSet());
            studentSummaries = userLifecycleService.getSummariesByIds(studentIds);
        }

        Instant now = Instant.now();
        List<TeacherCourseEnrollmentView> views = page.getContent().stream()
                .map(e -> toView(e, studentSummaries.get(e.getStudentId()), scopedCourses.get(e.getCourseId()), now))
                .toList();
        return new PageImpl<>(views, pageable, page.getTotalElements());
    }

    private void publishAuditAndNotification(
            String auditAction,
            EnrollmentStatusChangedEvent.Action eventAction,
            Enrollment enrollment,
            CourseSummaryDto course,
            EnrollmentStatus previousStatus,
            String reason,
            UUID actorId,
            Instant occurredAt) {
        Map<String, Object> auditMeta = new LinkedHashMap<>();
        auditMeta.put("teacherId", course.teacherId().toString());
        auditMeta.put("courseId", course.id().toString());
        auditMeta.put("studentId", enrollment.getStudentId().toString());
        auditMeta.put("previousStatus", previousStatus != null ? previousStatus.name() : "NONE");
        auditMeta.put("newStatus", enrollment.getStatus().name());
        auditMeta.put("source", enrollment.getSource().name());
        auditMeta.put("reason", reason);
        if (enrollment.getExpiresAt() != null) {
            auditMeta.put("expiresAt", enrollment.getExpiresAt().toString());
        }

        auditTrailPublisher.publish(
                auditAction,
                "ENROLLMENT",
                enrollment.getId().toString(),
                auditMeta);

        eventPublisher.publishEvent(new EnrollmentStatusChangedEvent(
                enrollment.getId(),
                enrollment.getStudentId(),
                course.id(),
                course.title(),
                course.teacherId(),
                eventAction,
                previousStatus,
                enrollment.getStatus(),
                reason,
                actorId,
                occurredAt
        ));

        log.info("ENROLLMENT_EVENT={} enrollmentId={} teacherId={} courseId={} studentId={} previousStatus={} newStatus={}",
                auditAction, enrollment.getId(), course.teacherId(), course.id(), enrollment.getStudentId(),
                previousStatus, enrollment.getStatus());
    }

    private UserSummaryView requireStudentTarget(UUID studentId) {
        UserSummaryView summary = userLifecycleService.getSummariesByIds(Set.of(studentId)).get(studentId);
        if (summary == null) {
            throw new BusinessException(ErrorCode.USER_NOT_FOUND, "Student user not found");
        }
        if (summary.role() != UserRole.STUDENT) {
            throw new BusinessException(
                    ErrorCode.ENROLLMENT_TARGET_NOT_STUDENT,
                    "Enrollments can only be granted to STUDENT accounts");
        }
        return summary;
    }

    private UUID requireAuthorizedSpace(StaffPermission requiredPermission) {
        teacherScope.currentAuthenticatedUser()
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        if (!teacherScope.canManage(effectiveTeacherId, requiredPermission.name())) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED, "Insufficient permissions to view teacher enrollments");
        }
        return effectiveTeacherId;
    }

    private AuthenticatedUser requireTeacherOwnerActor() {
        AuthenticatedUser actor = teacherScope.currentAuthenticatedUser()
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        if (!PlatformRoles.TEACHER.equalsIgnoreCase(actor.role())) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED, "Only the owning teacher can modify student enrollments");
        }
        return actor;
    }

    private CourseSummaryDto requireCourseInTeacherSpace(UUID courseId, StaffPermission requiredPermission) {
        CourseSummaryDto course = courseCatalogGateway.findCourseSummary(courseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.COURSE_NOT_FOUND, "Course not found"));

        teacherScope.currentAuthenticatedUser()
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));

        if (!teacherScope.canManage(course.teacherId(), requiredPermission.name())) {
            throw new BusinessException(ErrorCode.TENANT_ACCESS_DENIED, "Access denied to other teacher's course enrollments");
        }

        return course;
    }

    private TeacherCourseEnrollmentView toView(
            Enrollment enrollment,
            UserSummaryView student,
            CourseSummaryDto course,
            Instant now) {
        return new TeacherCourseEnrollmentView(
                enrollment.getId(),
                enrollment.getStudentId(),
                student != null ? student.fullName() : "Unknown Student",
                student != null ? student.maskedPhone() : "",
                enrollment.getCourseId(),
                course != null ? course.title() : "Unknown Course",
                enrollment.getSource(),
                enrollment.getStatus(),
                enrollment.getStartsAt(),
                enrollment.getExpiresAt(),
                enrollment.isActive(now),
                enrollment.getStatusReason(),
                enrollment.getStatusChangedAt(),
                enrollment.getCreatedAt()
        );
    }
}
