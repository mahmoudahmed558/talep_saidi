package com.elsaidi.TalebSaidi.assessment.application;

import com.elsaidi.TalebSaidi.assessment.api.CreateExamRequest;
import com.elsaidi.TalebSaidi.assessment.api.CreateHomeworkRequest;
import com.elsaidi.TalebSaidi.assessment.api.StudentAssessmentView;
import com.elsaidi.TalebSaidi.assessment.api.TeacherAssessmentView;
import com.elsaidi.TalebSaidi.assessment.api.UpdateAssessmentRequest;
import com.elsaidi.TalebSaidi.assessment.domain.Exam;
import com.elsaidi.TalebSaidi.assessment.domain.ExamKind;
import com.elsaidi.TalebSaidi.assessment.domain.ExamStatus;
import com.elsaidi.TalebSaidi.assessment.infrastructure.ExamRepository;
import com.elsaidi.TalebSaidi.catalog.application.CourseCatalogGateway;
import com.elsaidi.TalebSaidi.catalog.application.CourseSummaryDto;
import com.elsaidi.TalebSaidi.catalog.application.LessonOwnershipSummaryDto;
import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.PlatformRoles;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.common.security.TeacherScope;
import com.elsaidi.TalebSaidi.common.security.TenantDatabaseSessionHelper;
import com.elsaidi.TalebSaidi.enrollment.application.EnrollmentAccessPolicy;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Application service managing lesson-linked Homeworks (ASM-003) and scheduled Exam configurations
 * (ASM-004, BR-06) plus student-authorized discovery enforcing active enrollment and publication gates.
 *
 * <p>Strictly adheres to Modular Monolith boundaries: communicates with {@code catalog} via
 * {@link CourseCatalogGateway} and with {@code enrollment} via {@link EnrollmentAccessPolicy}.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AssessmentManagementService {

    private final ExamRepository examRepository;
    private final CourseCatalogGateway courseCatalogGateway;
    private final EnrollmentAccessPolicy enrollmentAccessPolicy;
    private final TeacherScope teacherScope;
    private final TenantDatabaseSessionHelper tenantDbSessionHelper;
    private final AuditTrailPublisher auditTrailPublisher;

    // ==================== Teacher / Moderator (EXAM_DRAFT) Operations ====================

    @Transactional
    public TeacherAssessmentView createHomework(CreateHomeworkRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.EXAM_DRAFT);
        AuthenticatedUser actor = requireAuthenticatedActor();
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        requireOwnedCourse(request.courseId(), effectiveTeacherId);
        requireLessonInCourse(request.courseId(), request.lessonId(), effectiveTeacherId);

        Instant now = Instant.now();
        Exam homework = Exam.createHomework(
                effectiveTeacherId,
                request.courseId(),
                request.lessonId(),
                actor.userId(),
                request.title(),
                request.instructions(),
                request.startsAt(),
                request.dueAt(),
                request.durationMin(),
                request.maxAttempts(),
                request.resultPolicy(),
                request.shuffleQuestions(),
                request.totalMarks(),
                now
        );

        Exam saved = examRepository.saveAndFlush(homework);
        publishAudit("HOMEWORK_CREATED", saved);
        log.info("ASSESSMENT_EVENT=HOMEWORK_CREATED examId={} teacherId={} courseId={} lessonId={} resultPolicy={}",
                saved.getId(), effectiveTeacherId, saved.getCourseId(), saved.getLessonId(), saved.getResultPolicy());
        return toTeacherView(saved, now);
    }

    @Transactional
    public TeacherAssessmentView createExam(CreateExamRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.EXAM_DRAFT);
        AuthenticatedUser actor = requireAuthenticatedActor();
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        requireOwnedCourse(request.courseId(), effectiveTeacherId);
        if (request.lessonId() != null) {
            requireLessonInCourse(request.courseId(), request.lessonId(), effectiveTeacherId);
        }

        Instant now = Instant.now();
        Exam exam = Exam.createExam(
                effectiveTeacherId,
                request.courseId(),
                request.lessonId(),
                actor.userId(),
                request.title(),
                request.instructions(),
                request.startsAt(),
                request.endsAt(),
                request.durationMin(),
                request.maxAttempts(),
                request.resultPolicy(),
                request.shuffleQuestions(),
                request.totalMarks(),
                now
        );

        Exam saved = examRepository.saveAndFlush(exam);
        publishAudit("EXAM_CREATED", saved);
        log.info("ASSESSMENT_EVENT=EXAM_CREATED examId={} teacherId={} courseId={} startsAt={} endsAt={} durationMin={}",
                saved.getId(), effectiveTeacherId, saved.getCourseId(), saved.getStartsAt(), saved.getEndsAt(), saved.getDurationMin());
        return toTeacherView(saved, now);
    }

    @Transactional(readOnly = true)
    public Page<TeacherAssessmentView> listAssessments(
            UUID courseId,
            UUID lessonId,
            ExamKind kind,
            ExamStatus status,
            Pageable pageable) {
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.EXAM_DRAFT);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        if (courseId != null) {
            requireOwnedCourse(courseId, effectiveTeacherId);
        }

        Specification<Exam> spec = (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("teacherId"), effectiveTeacherId));
            if (courseId != null) {
                predicates.add(cb.equal(root.get("courseId"), courseId));
            }
            if (lessonId != null) {
                predicates.add(cb.equal(root.get("lessonId"), lessonId));
            }
            if (kind != null) {
                predicates.add(cb.equal(root.get("kind"), kind));
            }
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (cq != null && (cq.getOrderList() == null || cq.getOrderList().isEmpty())) {
                cq.orderBy(cb.desc(root.get("createdAt")));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        Instant now = Instant.now();
        return examRepository.findAll(spec, pageable).map(e -> toTeacherView(e, now));
    }

    @Transactional(readOnly = true)
    public TeacherAssessmentView getAssessment(UUID assessmentId) {
        Objects.requireNonNull(assessmentId, "assessmentId must not be null");
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.EXAM_DRAFT);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        Exam exam = findScopedOrThrow(assessmentId, effectiveTeacherId);
        return toTeacherView(exam, Instant.now());
    }

    @Transactional
    public TeacherAssessmentView updateAssessment(UUID assessmentId, UpdateAssessmentRequest request) {
        Objects.requireNonNull(assessmentId, "assessmentId must not be null");
        Objects.requireNonNull(request, "request must not be null");
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.EXAM_DRAFT);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        Exam exam = findScopedOrThrow(assessmentId, effectiveTeacherId);
        if (request.expectedVersion() != null && !Objects.equals(exam.getVersion(), request.expectedVersion())) {
            throw new BusinessException(
                    ErrorCode.CONCURRENCY_CONFLICT,
                    "Assessment was modified concurrently (expected version " + request.expectedVersion()
                            + ", actual version " + exam.getVersion() + ")");
        }

        UUID targetLessonId = request.lessonId() != null ? request.lessonId() : exam.getLessonId();
        if (exam.getKind() == ExamKind.EXAM && request.lessonId() == null) {
            targetLessonId = null;
        }
        if (targetLessonId != null) {
            requireLessonInCourse(exam.getCourseId(), targetLessonId, effectiveTeacherId);
        }

        Instant now = Instant.now();
        exam.updateConfiguration(
                targetLessonId,
                request.title(),
                request.instructions(),
                request.startsAt(),
                request.endsAt(),
                request.durationMin(),
                request.maxAttempts(),
                request.resultPolicy(),
                request.shuffleQuestions(),
                request.totalMarks(),
                now
        );

        Exam saved = examRepository.saveAndFlush(exam);
        publishAudit("ASSESSMENT_UPDATED", saved);
        log.info("ASSESSMENT_EVENT=ASSESSMENT_UPDATED examId={} teacherId={} kind={} version={}",
                saved.getId(), effectiveTeacherId, saved.getKind(), saved.getVersion());
        return toTeacherView(saved, now);
    }

    @Transactional
    public TeacherAssessmentView archiveAssessment(UUID assessmentId) {
        Objects.requireNonNull(assessmentId, "assessmentId must not be null");
        AuthenticatedUser actor = requireAuthenticatedActor();
        if (!PlatformRoles.TEACHER.equalsIgnoreCase(actor.role())) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED, "Only the owning teacher can archive an assessment");
        }
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        Exam exam = findScopedOrThrow(assessmentId, effectiveTeacherId);
        exam.archive();
        Exam saved = examRepository.saveAndFlush(exam);
        publishAudit("ASSESSMENT_ARCHIVED", saved);
        log.info("ASSESSMENT_EVENT=ASSESSMENT_ARCHIVED examId={} teacherId={} kind={}",
                saved.getId(), effectiveTeacherId, saved.getKind());
        return toTeacherView(saved, Instant.now());
    }

    // ==================== Student-Authorized Discovery (ASM-003 DoD) ====================

    /**
     * Lists PUBLISHED practice homeworks linked to a published lesson for an enrolled student ONLY (ASM-003 DoD).
     * Unenrolled, suspended, revoked, or expired students are denied with 403 BIZ-004; unpublished courses/lessons return 404.
     */
    @Transactional(readOnly = true)
    public List<StudentAssessmentView> listPublishedLessonHomeworksForStudent(
            UUID courseId,
            UUID lessonId,
            AuthenticatedUser caller) {
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(lessonId, "lessonId must not be null");
        requireStudentOrAuthorizedEnrolledAccess(courseId, caller);

        // BR-01: lesson must be published & visible inside a published course
        if (courseCatalogGateway.findPublishedLessonSummary(courseId, lessonId).isEmpty()) {
            throw new BusinessException(ErrorCode.LESSON_NOT_FOUND, "Lesson not found");
        }

        Instant now = Instant.now();
        return examRepository.findAllByCourseIdAndLessonIdAndKindAndStatusOrderByCreatedAtAsc(
                        courseId, lessonId, ExamKind.HOMEWORK, ExamStatus.PUBLISHED)
                .stream()
                .map(e -> toStudentView(e, now))
                .toList();
    }

    /**
     * Lists PUBLISHED homeworks and/or exams in a published course for an actively enrolled student ONLY.
     */
    @Transactional(readOnly = true)
    public List<StudentAssessmentView> listPublishedCourseAssessmentsForStudent(
            UUID courseId,
            ExamKind kindOrNull,
            AuthenticatedUser caller) {
        Objects.requireNonNull(courseId, "courseId must not be null");
        requireStudentOrAuthorizedEnrolledAccess(courseId, caller);

        Instant now = Instant.now();
        List<Exam> exams = kindOrNull != null
                ? examRepository.findAllByCourseIdAndKindAndStatusOrderByCreatedAtDesc(courseId, kindOrNull, ExamStatus.PUBLISHED)
                : examRepository.findAllByCourseIdAndStatusOrderByCreatedAtDesc(courseId, ExamStatus.PUBLISHED);
        return exams.stream().map(e -> toStudentView(e, now)).toList();
    }

    /**
     * Direct-ID fail-closed student lookup of a single PUBLISHED homework or exam.
     * Draft/pending/rejected/archived assessments return 404 ASM-004; unenrolled/revoked students receive 403 BIZ-004.
     */
    @Transactional(readOnly = true)
    public StudentAssessmentView getPublishedAssessmentForStudent(
            UUID courseId,
            UUID assessmentId,
            AuthenticatedUser caller) {
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(assessmentId, "assessmentId must not be null");
        requireStudentOrAuthorizedEnrolledAccess(courseId, caller);

        Exam exam = examRepository.findByIdAndCourseIdAndStatus(assessmentId, courseId, ExamStatus.PUBLISHED)
                .orElseThrow(() -> new BusinessException(ErrorCode.ASSESSMENT_NOT_FOUND, "Assessment not found"));

        if (exam.getLessonId() != null
                && courseCatalogGateway.findPublishedLessonSummary(courseId, exam.getLessonId()).isEmpty()) {
            throw new BusinessException(ErrorCode.ASSESSMENT_NOT_FOUND, "Assessment not found");
        }

        return toStudentView(exam, Instant.now());
    }

    private void requireStudentOrAuthorizedEnrolledAccess(UUID courseId, AuthenticatedUser caller) {
        if (caller == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "Authentication required to view course assessments");
        }
        if (!courseCatalogGateway.isCoursePubliclyPublished(courseId)) {
            throw new BusinessException(ErrorCode.COURSE_NOT_FOUND, "Course not found");
        }
        // Always enforce active enrollment for students (ASM-003 DoD: homework visible ONLY to authorized enrolled students)
        enrollmentAccessPolicy.assertCanAccessCourse(caller.userId(), courseId);
    }

    private CourseSummaryDto requireOwnedCourse(UUID courseId, UUID effectiveTeacherId) {
        CourseSummaryDto course = courseCatalogGateway.findCourseSummary(courseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.COURSE_NOT_FOUND, "Course not found"));
        if (!course.teacherId().equals(effectiveTeacherId)) {
            throw new BusinessException(ErrorCode.TENANT_ACCESS_DENIED, "Cannot manage assessments for another teacher's course");
        }
        return course;
    }

    private LessonOwnershipSummaryDto requireLessonInCourse(UUID courseId, UUID lessonId, UUID effectiveTeacherId) {
        LessonOwnershipSummaryDto lesson = courseCatalogGateway.findLessonOwnership(courseId, lessonId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.LESSON_NOT_FOUND,
                        "Lesson not found inside the specified course"));
        if (!lesson.teacherId().equals(effectiveTeacherId) || lesson.archived()) {
            throw new BusinessException(ErrorCode.LESSON_NOT_FOUND, "Lesson not found or archived");
        }
        return lesson;
    }

    private Exam findScopedOrThrow(UUID assessmentId, UUID effectiveTeacherId) {
        return examRepository.findByIdAndTeacherId(assessmentId, effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ASSESSMENT_NOT_FOUND, "Assessment not found"));
    }

    private AuthenticatedUser requireAuthenticatedActor() {
        return teacherScope.currentAuthenticatedUser()
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
    }

    private void publishAudit(String action, Exam exam) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("teacherId", exam.getTeacherId().toString());
        meta.put("courseId", exam.getCourseId().toString());
        if (exam.getLessonId() != null) {
            meta.put("lessonId", exam.getLessonId().toString());
        }
        meta.put("kind", exam.getKind().name());
        meta.put("status", exam.getStatus().name());
        meta.put("maxAttempts", exam.getMaxAttempts());
        meta.put("resultPolicy", exam.getResultPolicy().name());
        meta.put("totalMarks", exam.getTotalMarks().toPlainString());
        meta.put("version", exam.getVersion());
        auditTrailPublisher.publish(action, "EXAM", exam.getId().toString(), meta);
    }

    private TeacherAssessmentView toTeacherView(Exam exam, Instant now) {
        return new TeacherAssessmentView(
                exam.getId(),
                exam.getTeacherId(),
                exam.getCourseId(),
                exam.getLessonId(),
                exam.getKind(),
                exam.getTitle(),
                exam.getInstructions(),
                exam.getStartsAt(),
                exam.getEndsAt(),
                exam.getDurationMin(),
                exam.getMaxAttempts(),
                exam.getResultPolicy(),
                exam.isShuffleQuestions(),
                exam.getTotalMarks(),
                exam.getStatus(),
                exam.resolveWindowState(now),
                exam.getResultsReleasedAt(),
                exam.getCreatedBy(),
                exam.getApprovedBy(),
                exam.getReviewNote(),
                exam.getVersion(),
                exam.getCreatedAt(),
                exam.getUpdatedAt()
        );
    }

    private StudentAssessmentView toStudentView(Exam exam, Instant now) {
        return new StudentAssessmentView(
                exam.getId(),
                exam.getCourseId(),
                exam.getLessonId(),
                exam.getKind(),
                exam.getTitle(),
                exam.getInstructions(),
                exam.getStartsAt(),
                exam.getEndsAt(),
                exam.getDurationMin(),
                exam.getMaxAttempts(),
                exam.getResultPolicy(),
                exam.canShowAnswersToStudent(true, now),
                exam.isShuffleQuestions(),
                exam.getTotalMarks(),
                exam.resolveWindowState(now)
        );
    }
}
