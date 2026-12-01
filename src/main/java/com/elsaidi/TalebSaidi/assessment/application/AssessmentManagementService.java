package com.elsaidi.TalebSaidi.assessment.application;

import com.elsaidi.TalebSaidi.assessment.api.AddExamQuestionRequest;
import com.elsaidi.TalebSaidi.assessment.api.BatchAddExamQuestionsRequest;
import com.elsaidi.TalebSaidi.assessment.api.CreateExamRequest;
import com.elsaidi.TalebSaidi.assessment.api.CreateHomeworkRequest;
import com.elsaidi.TalebSaidi.assessment.api.RejectExamReviewRequest;
import com.elsaidi.TalebSaidi.assessment.api.ReorderExamQuestionsRequest;
import com.elsaidi.TalebSaidi.assessment.api.StudentAssessmentEntryView;
import com.elsaidi.TalebSaidi.assessment.api.StudentAssessmentView;
import com.elsaidi.TalebSaidi.assessment.api.SubmitExamReviewRequest;
import com.elsaidi.TalebSaidi.assessment.api.TeacherAssessmentView;
import com.elsaidi.TalebSaidi.assessment.api.TeacherExamQuestionOptionView;
import com.elsaidi.TalebSaidi.assessment.api.TeacherExamQuestionView;
import com.elsaidi.TalebSaidi.assessment.api.UpdateAssessmentRequest;
import com.elsaidi.TalebSaidi.assessment.api.UpdateExamQuestionRequest;
import com.elsaidi.TalebSaidi.assessment.domain.Exam;
import com.elsaidi.TalebSaidi.assessment.domain.ExamKind;
import com.elsaidi.TalebSaidi.assessment.domain.ExamQuestion;
import com.elsaidi.TalebSaidi.assessment.domain.ExamStatus;
import com.elsaidi.TalebSaidi.assessment.domain.Question;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionGroup;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionStatus;
import com.elsaidi.TalebSaidi.assessment.infrastructure.ExamQuestionRepository;
import com.elsaidi.TalebSaidi.assessment.infrastructure.ExamRepository;
import com.elsaidi.TalebSaidi.assessment.infrastructure.QuestionGroupRepository;
import com.elsaidi.TalebSaidi.assessment.infrastructure.QuestionRepository;
import com.elsaidi.TalebSaidi.catalog.application.CourseCatalogGateway;
import com.elsaidi.TalebSaidi.catalog.application.CourseSummaryDto;
import com.elsaidi.TalebSaidi.catalog.application.LessonOwnershipSummaryDto;
import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.audit.ContentReviewTrailPublisher;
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

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Application service managing lesson-linked Homeworks (ASM-003), scheduled Exam configurations
 * (ASM-004, BR-06), question assembly (ASM-005), Copy-on-Add frozen snapshots (ASM-006, BR-07),
 * and review workflow/schedule enforcement state machine (ASM-007, BR-02).
 *
 * <p>Strictly adheres to Modular Monolith boundaries: communicates with {@code catalog} via
 * {@link CourseCatalogGateway}, with {@code enrollment} via {@link EnrollmentAccessPolicy},
 * and records immutable review transitions via {@link ContentReviewTrailPublisher}.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AssessmentManagementService {

    private final ExamRepository examRepository;
    private final ExamQuestionRepository examQuestionRepository;
    private final QuestionRepository questionRepository;
    private final QuestionGroupRepository questionGroupRepository;
    private final CourseCatalogGateway courseCatalogGateway;
    private final EnrollmentAccessPolicy enrollmentAccessPolicy;
    private final TeacherScope teacherScope;
    private final TenantDatabaseSessionHelper tenantDbSessionHelper;
    private final AuditTrailPublisher auditTrailPublisher;
    private final ContentReviewTrailPublisher contentReviewTrailPublisher;
    private final com.elsaidi.TalebSaidi.media.application.MediaImageStorageService mediaImageStorageService;

    private volatile Clock clock = Clock.systemUTC();

    public void setClock(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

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
                request.answerRevealPolicy(),
                request.scoreAggregationPolicy(),
                request.shuffleQuestions(),
                request.shuffleOptions(),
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
                request.answerRevealPolicy(),
                request.scoreAggregationPolicy(),
                request.shuffleQuestions(),
                request.shuffleOptions(),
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
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        if (!teacherScope.canManageCurrentSpace(StaffPermission.EXAM_DRAFT.name())
                && !teacherScope.canManageCurrentSpace(StaffPermission.REPORTS_VIEW.name())) {
            throw new BusinessException(
                    ErrorCode.STAFF_PERMISSION_DENIED,
                    "Missing required permission: EXAM_DRAFT or REPORTS_VIEW"
            );
        }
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
        Page<Exam> page = examRepository.findAll(spec, pageable);
        if (page.isEmpty()) {
            return Page.empty(pageable);
        }

        List<UUID> examIds = page.getContent().stream().map(Exam::getId).toList();
        List<UUID> courseIds = page.getContent().stream().map(Exam::getCourseId).distinct().toList();
        List<UUID> lessonIds = page.getContent().stream().map(Exam::getLessonId).filter(Objects::nonNull).distinct().toList();

        Map<UUID, CourseSummaryDto> coursesById = courseCatalogGateway.findCoursesSummary(courseIds);
        Map<UUID, String> lessonTitlesById = courseCatalogGateway.findLessonTitlesByIds(lessonIds);
        Map<UUID, Long> questionCountsByExamId = new LinkedHashMap<>();
        for (Object[] row : examQuestionRepository.countGroupedByExamId(examIds)) {
            questionCountsByExamId.put((UUID) row[0], ((Number) row[1]).longValue());
        }

        return page.map(e -> toTeacherView(
                e,
                now,
                coursesById.containsKey(e.getCourseId()) ? coursesById.get(e.getCourseId()).title() : null,
                e.getLessonId() != null ? lessonTitlesById.get(e.getLessonId()) : null,
                questionCountsByExamId.getOrDefault(e.getId(), 0L)
        ));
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
                request.answerRevealPolicy(),
                request.scoreAggregationPolicy(),
                request.shuffleQuestions(),
                request.shuffleOptions(),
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
        contentReviewTrailPublisher.publish("EXAM", saved.getId(), "ARCHIVE", actor.userId(), null, Instant.now());
        log.info("ASSESSMENT_EVENT=ASSESSMENT_ARCHIVED examId={} teacherId={} kind={}",
                saved.getId(), effectiveTeacherId, saved.getKind());
        return toTeacherView(saved, Instant.now());
    }

    // ==================== Question Assembly & Snapshot (ASM-005, ASM-006) ====================

    @Transactional(readOnly = true)
    public List<TeacherExamQuestionView> listExamQuestions(UUID assessmentId) {
        Objects.requireNonNull(assessmentId, "assessmentId must not be null");
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.EXAM_DRAFT);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        findScopedOrThrow(assessmentId, effectiveTeacherId);
        return examQuestionRepository.findAllByExamIdOrderBySortOrderAsc(assessmentId)
                .stream()
                .map(this::toTeacherQuestionView)
                .toList();
    }

    @Transactional
    public TeacherExamQuestionView addQuestionToExam(UUID assessmentId, AddExamQuestionRequest request) {
        Objects.requireNonNull(assessmentId, "assessmentId must not be null");
        Objects.requireNonNull(request, "request must not be null");
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.EXAM_DRAFT);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        Exam exam = findScopedOrThrow(assessmentId, effectiveTeacherId);
        exam.assertIsEditable();

        Question question = questionRepository.findByIdAndTeacherId(request.questionId(), effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.QUESTION_NOT_FOUND,
                        "Question not found in your question bank"));
        if (question.getStatus() != QuestionStatus.ACTIVE) {
            throw new BusinessException(
                    ErrorCode.QUESTION_STATE_INVALID,
                    "Archived questions cannot be added to an assessment");
        }

        int sortOrder = request.sortOrder() != null
                ? Math.max(0, request.sortOrder())
                : (int) examQuestionRepository.countByExamId(assessmentId);

        ExamQuestion eq = ExamQuestion.fromQuestion(assessmentId, question, request.overrideMarks(), sortOrder);
        ExamQuestion savedQuestion = examQuestionRepository.saveAndFlush(eq);

        BigDecimal newTotal = examQuestionRepository.sumMarksByExamId(assessmentId);
        exam.recalculateTotalMarks(newTotal, Instant.now());
        examRepository.saveAndFlush(exam);

        publishQuestionAudit("ASSESSMENT_QUESTION_ADDED", exam, savedQuestion.getId(), savedQuestion.getMarks());
        log.info("ASSESSMENT_EVENT=QUESTION_ADDED examId={} questionId={} examQuestionId={} marks={}",
                assessmentId, question.getId(), savedQuestion.getId(), savedQuestion.getMarks());
        return toTeacherQuestionView(savedQuestion);
    }

    @Transactional
    public List<TeacherExamQuestionView> batchAddQuestionsToExam(UUID assessmentId, BatchAddExamQuestionsRequest request) {
        Objects.requireNonNull(assessmentId, "assessmentId must not be null");
        Objects.requireNonNull(request, "request must not be null");
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.EXAM_DRAFT);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        Exam exam = findScopedOrThrow(assessmentId, effectiveTeacherId);
        exam.assertIsEditable();

        int currentCount = (int) examQuestionRepository.countByExamId(assessmentId);
        java.util.Set<UUID> existingSourceIds = new java.util.HashSet<>(
                examQuestionRepository.findSourceQuestionIdsByExamId(assessmentId));
        List<ExamQuestion> toSave = new ArrayList<>();

        for (AddExamQuestionRequest item : request.questions()) {
            Question question = questionRepository.findByIdAndTeacherId(item.questionId(), effectiveTeacherId)
                    .orElseThrow(() -> new BusinessException(
                            ErrorCode.QUESTION_NOT_FOUND,
                            "Question " + item.questionId() + " not found in your question bank"));
            if (question.getStatus() != QuestionStatus.ACTIVE) {
                throw new BusinessException(
                        ErrorCode.QUESTION_STATE_INVALID,
                        "Archived question " + item.questionId() + " cannot be added to an assessment");
            }
            if (!existingSourceIds.add(question.getId())) {
                continue;
            }
            int order = item.sortOrder() != null ? Math.max(0, item.sortOrder()) : currentCount++;
            toSave.add(ExamQuestion.fromQuestion(assessmentId, question, item.overrideMarks(), order));
        }

        if (toSave.isEmpty()) {
            return List.of();
        }

        List<ExamQuestion> saved = examQuestionRepository.saveAllAndFlush(toSave);
        BigDecimal newTotal = examQuestionRepository.sumMarksByExamId(assessmentId);
        exam.recalculateTotalMarks(newTotal, Instant.now());
        examRepository.saveAndFlush(exam);

        publishAudit("ASSESSMENT_QUESTIONS_BATCH_ADDED", exam);
        log.info("ASSESSMENT_EVENT=QUESTIONS_BATCH_ADDED examId={} count={} totalMarks={}",
                assessmentId, saved.size(), exam.getTotalMarks());
        return saved.stream().map(this::toTeacherQuestionView).toList();
    }

    @Transactional
    public List<TeacherExamQuestionView> addQuestionGroupToExam(UUID assessmentId, UUID groupId) {
        Objects.requireNonNull(assessmentId, "assessmentId must not be null");
        Objects.requireNonNull(groupId, "groupId must not be null");
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.EXAM_DRAFT);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        Exam exam = findScopedOrThrow(assessmentId, effectiveTeacherId);
        exam.assertIsEditable();

        QuestionGroup group = questionGroupRepository.findById(groupId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.QUESTION_GROUP_NOT_FOUND,
                        "Question group not found"));
        if (!group.getTeacherId().equals(effectiveTeacherId)) {
            throw new BusinessException(
                    ErrorCode.TENANT_ACCESS_DENIED,
                    "Question group does not belong to the authenticated teacher space");
        }
        if (group.getStatus() != QuestionStatus.ACTIVE) {
            throw new BusinessException(
                    ErrorCode.QUESTION_GROUP_STATE_INVALID,
                    "Archived question groups cannot be added to an assessment");
        }

        List<Question> activeQuestions = questionRepository.findAllByTeacherIdAndGroupIdAndStatusOrderByCreatedAtAsc(
                effectiveTeacherId, groupId, QuestionStatus.ACTIVE);
        if (activeQuestions.isEmpty()) {
            throw new BusinessException(
                    ErrorCode.QUESTION_GROUP_STATE_INVALID,
                    "Question group does not contain any active questions to add");
        }

        int currentCount = (int) examQuestionRepository.countByExamId(assessmentId);
        java.util.Set<UUID> existingSourceIds = new java.util.HashSet<>(
                examQuestionRepository.findSourceQuestionIdsByExamId(assessmentId));
        List<ExamQuestion> toSave = new ArrayList<>();

        for (Question question : activeQuestions) {
            if (!existingSourceIds.add(question.getId())) {
                continue;
            }
            toSave.add(ExamQuestion.fromQuestion(assessmentId, question, null, currentCount++));
        }

        if (toSave.isEmpty()) {
            return List.of();
        }

        List<ExamQuestion> saved = examQuestionRepository.saveAllAndFlush(toSave);
        BigDecimal newTotal = examQuestionRepository.sumMarksByExamId(assessmentId);
        exam.recalculateTotalMarks(newTotal, Instant.now());
        examRepository.saveAndFlush(exam);

        Map<String, Object> auditMeta = new LinkedHashMap<>();
        auditMeta.put("teacherId", effectiveTeacherId.toString());
        auditMeta.put("examId", assessmentId.toString());
        auditMeta.put("groupId", groupId.toString());
        auditMeta.put("addedCount", saved.size());
        auditMeta.put("newTotalMarks", exam.getTotalMarks().toPlainString());
        auditTrailPublisher.publish("ASSESSMENT_QUESTION_GROUP_ADDED", "EXAM", assessmentId.toString(), auditMeta);
        log.info("ASSESSMENT_EVENT=QUESTION_GROUP_ADDED examId={} groupId={} count={} totalMarks={}",
                assessmentId, groupId, saved.size(), exam.getTotalMarks());
        return saved.stream().map(this::toTeacherQuestionView).toList();
    }

    @Transactional
    public TeacherExamQuestionView updateExamQuestion(
            UUID assessmentId,
            Long examQuestionId,
            UpdateExamQuestionRequest request) {
        Objects.requireNonNull(assessmentId, "assessmentId must not be null");
        Objects.requireNonNull(examQuestionId, "examQuestionId must not be null");
        Objects.requireNonNull(request, "request must not be null");
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.EXAM_DRAFT);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        Exam exam = findScopedOrThrow(assessmentId, effectiveTeacherId);
        exam.assertIsEditable();

        ExamQuestion eq = examQuestionRepository.findByIdAndExamId(examQuestionId, assessmentId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.QUESTION_NOT_FOUND,
                        "Question not found in this assessment"));

        eq.update(request.marks(), request.sortOrder());
        ExamQuestion savedQuestion = examQuestionRepository.saveAndFlush(eq);

        BigDecimal newTotal = examQuestionRepository.sumMarksByExamId(assessmentId);
        exam.recalculateTotalMarks(newTotal, Instant.now());
        examRepository.saveAndFlush(exam);

        publishQuestionAudit("ASSESSMENT_QUESTION_UPDATED", exam, savedQuestion.getId(), savedQuestion.getMarks());
        return toTeacherQuestionView(savedQuestion);
    }

    @Transactional
    public void removeExamQuestion(UUID assessmentId, Long examQuestionId) {
        Objects.requireNonNull(assessmentId, "assessmentId must not be null");
        Objects.requireNonNull(examQuestionId, "examQuestionId must not be null");
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.EXAM_DRAFT);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        Exam exam = findScopedOrThrow(assessmentId, effectiveTeacherId);
        exam.assertIsEditable();

        ExamQuestion eq = examQuestionRepository.findByIdAndExamId(examQuestionId, assessmentId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.QUESTION_NOT_FOUND,
                        "Question not found in this assessment"));

        examQuestionRepository.delete(eq);
        examQuestionRepository.flush();

        BigDecimal newTotal = examQuestionRepository.sumMarksByExamId(assessmentId);
        exam.recalculateTotalMarks(newTotal, Instant.now());
        examRepository.saveAndFlush(exam);

        publishQuestionAudit("ASSESSMENT_QUESTION_REMOVED", exam, examQuestionId, null);
        log.info("ASSESSMENT_EVENT=QUESTION_REMOVED examId={} examQuestionId={} newTotal={}",
                assessmentId, examQuestionId, exam.getTotalMarks());
    }

    @Transactional
    public List<TeacherExamQuestionView> reorderExamQuestions(
            UUID assessmentId,
            ReorderExamQuestionsRequest request) {
        Objects.requireNonNull(assessmentId, "assessmentId must not be null");
        Objects.requireNonNull(request, "request must not be null");
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.EXAM_DRAFT);
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        Exam exam = findScopedOrThrow(assessmentId, effectiveTeacherId);
        exam.assertIsEditable();

        List<ExamQuestion> existing = examQuestionRepository.findAllByExamIdOrderBySortOrderAsc(assessmentId);
        Map<Long, ExamQuestion> byId = existing.stream().collect(Collectors.toMap(ExamQuestion::getId, q -> q));

        if (request.questionIds().size() != existing.size() || !byId.keySet().containsAll(request.questionIds())) {
            throw new BusinessException(
                    ErrorCode.ASSESSMENT_CONFIG_INVALID,
                    "Reorder list must contain all questions of the assessment exactly once");
        }

        for (int i = 0; i < request.questionIds().size(); i++) {
            byId.get(request.questionIds().get(i)).setSortOrder(i);
        }
        examQuestionRepository.saveAllAndFlush(existing);

        publishAudit("ASSESSMENT_QUESTIONS_REORDERED", exam);
        return existing.stream()
                .sorted((a, b) -> Integer.compare(a.getSortOrder(), b.getSortOrder()))
                .map(this::toTeacherQuestionView)
                .toList();
    }

    // ==================== Review Workflow & Publishing State Machine (ASM-007, BR-02) ====================

    @Transactional
    public TeacherAssessmentView submitAssessmentForReview(UUID assessmentId, SubmitExamReviewRequest request) {
        Objects.requireNonNull(assessmentId, "assessmentId must not be null");
        UUID effectiveTeacherId = teacherScope.requirePermission(StaffPermission.EXAM_DRAFT);
        AuthenticatedUser actor = requireAuthenticatedActor();
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        Exam exam = findScopedOrThrow(assessmentId, effectiveTeacherId);
        long questionCount = examQuestionRepository.countByExamId(assessmentId);
        Instant now = Instant.now();

        exam.submitForReview(actor.userId(), request != null ? request.note() : null, now, questionCount);
        Exam saved = examRepository.saveAndFlush(exam);

        contentReviewTrailPublisher.publish("EXAM", saved.getId(), "SUBMIT", actor.userId(),
                request != null ? request.note() : null, now);
        publishAudit("ASSESSMENT_SUBMITTED_FOR_REVIEW", saved);
        log.info("ASSESSMENT_EVENT=SUBMIT_REVIEW examId={} actorId={} questionCount={} totalMarks={}",
                saved.getId(), actor.userId(), questionCount, saved.getTotalMarks());
        return toTeacherView(saved, now);
    }

    @Transactional
    public TeacherAssessmentView publishAssessment(UUID assessmentId) {
        Objects.requireNonNull(assessmentId, "assessmentId must not be null");
        AuthenticatedUser actor = requireAuthenticatedActor();
        if (!PlatformRoles.TEACHER.equalsIgnoreCase(actor.role())) {
            throw new BusinessException(
                    ErrorCode.MODERATOR_CANNOT_PUBLISH,
                    "Only the owning TEACHER can publish an assessment (BR-02)");
        }
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        Exam exam = findScopedOrThrow(assessmentId, effectiveTeacherId);
        long questionCount = examQuestionRepository.countByExamId(assessmentId);
        Instant now = Instant.now();

        exam.approveAndPublish(effectiveTeacherId, now, questionCount);
        Exam saved = examRepository.saveAndFlush(exam);

        contentReviewTrailPublisher.publish("EXAM", saved.getId(), "PUBLISH", effectiveTeacherId, null, now);
        publishAudit("ASSESSMENT_PUBLISHED", saved);
        log.info("ASSESSMENT_EVENT=ASSESSMENT_PUBLISHED examId={} teacherId={} totalMarks={} questionCount={}",
                saved.getId(), effectiveTeacherId, saved.getTotalMarks(), questionCount);
        return toTeacherView(saved, now);
    }

    @Transactional
    public TeacherAssessmentView rejectAssessmentReview(UUID assessmentId, RejectExamReviewRequest request) {
        Objects.requireNonNull(assessmentId, "assessmentId must not be null");
        Objects.requireNonNull(request, "request must not be null");
        AuthenticatedUser actor = requireAuthenticatedActor();
        if (!PlatformRoles.TEACHER.equalsIgnoreCase(actor.role())) {
            throw new BusinessException(
                    ErrorCode.ACCESS_DENIED,
                    "Only the owning TEACHER can reject an assessment review (BR-02)");
        }
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        Exam exam = findScopedOrThrow(assessmentId, effectiveTeacherId);
        Instant now = Instant.now();

        exam.rejectReview(effectiveTeacherId, request.reviewNote(), now);
        Exam saved = examRepository.saveAndFlush(exam);

        contentReviewTrailPublisher.publish("EXAM", saved.getId(), "REJECT", effectiveTeacherId,
                request.reviewNote(), now);
        publishAudit("ASSESSMENT_REVIEW_REJECTED", saved);
        log.info("ASSESSMENT_EVENT=REVIEW_REJECTED examId={} teacherId={} note={}",
                saved.getId(), effectiveTeacherId, request.reviewNote());
        return toTeacherView(saved, now);
    }

    @Transactional
    public TeacherAssessmentView releaseResults(UUID assessmentId) {
        Objects.requireNonNull(assessmentId, "assessmentId must not be null");
        AuthenticatedUser actor = requireAuthenticatedActor();
        if (!PlatformRoles.TEACHER.equalsIgnoreCase(actor.role())) {
            throw new BusinessException(
                    ErrorCode.ACCESS_DENIED,
                    "Only the owning TEACHER can release assessment results (ASM-014, BR-02)");
        }
        UUID effectiveTeacherId = teacherScope.requireEffectiveTeacherId();
        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        Exam exam = findScopedOrThrow(assessmentId, effectiveTeacherId);
        Instant now = Instant.now(clock);

        exam.releaseResults(effectiveTeacherId, now);
        Exam saved = examRepository.saveAndFlush(exam);

        publishAudit("ASSESSMENT_RESULTS_RELEASED", saved);
        log.info("ASSESSMENT_EVENT=RESULTS_RELEASED examId={} teacherId={} courseId={}",
                saved.getId(), effectiveTeacherId, saved.getCourseId());
        return toTeacherView(saved, now);
    }

    // ==================== Student-Authorized Discovery & Schedule Enforcement (ASM-007) ====================

    /**
     * Confirms the student can enter the assessment enforcing server-side window time (ASM-007).
     * Rejects UPCOMING or CLOSED windows with 403 ASSESSMENT_WINDOW_CLOSED.
     */
    @Transactional(readOnly = true)
    public StudentAssessmentEntryView enterAssessmentForStudent(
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

        Instant serverNow = Instant.now();
        exam.assertCanEnterAssessment(serverNow);

        long questionCount = examQuestionRepository.countByExamId(assessmentId);
        return new StudentAssessmentEntryView(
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
                exam.getAnswerRevealPolicy(),
                exam.getScoreAggregationPolicy(),
                exam.isShuffleQuestions(),
                exam.isShuffleOptions(),
                exam.getTotalMarks(),
                questionCount,
                exam.resolveWindowState(serverNow),
                serverNow
        );
    }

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
        meta.put("answerRevealPolicy", exam.getAnswerRevealPolicy().name());
        meta.put("scoreAggregationPolicy", exam.getScoreAggregationPolicy().name());
        meta.put("totalMarks", exam.getTotalMarks().toPlainString());
        meta.put("version", exam.getVersion());
        auditTrailPublisher.publish(action, "EXAM", exam.getId().toString(), meta);
    }

    private void publishQuestionAudit(String action, Exam exam, Long examQuestionId, BigDecimal marks) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("teacherId", exam.getTeacherId().toString());
        meta.put("examId", exam.getId().toString());
        meta.put("examQuestionId", examQuestionId != null ? examQuestionId.toString() : null);
        if (marks != null) {
            meta.put("marks", marks.toPlainString());
        }
        meta.put("newTotalMarks", exam.getTotalMarks().toPlainString());
        auditTrailPublisher.publish(action, "EXAM_QUESTION", examQuestionId != null ? examQuestionId.toString() : exam.getId().toString(), meta);
    }

    private TeacherAssessmentView toTeacherView(Exam exam, Instant now) {
        String courseTitle = courseCatalogGateway.findCourseSummary(exam.getCourseId())
                .map(CourseSummaryDto::title)
                .orElse(null);
        String lessonTitle = exam.getLessonId() != null
                ? courseCatalogGateway.findLessonOwnership(exam.getCourseId(), exam.getLessonId())
                        .map(LessonOwnershipSummaryDto::title)
                        .orElse(null)
                : null;
        long questionCount = examQuestionRepository.countByExamId(exam.getId());
        return toTeacherView(exam, now, courseTitle, lessonTitle, questionCount);
    }

    private TeacherAssessmentView toTeacherView(
            Exam exam,
            Instant now,
            String courseTitle,
            String lessonTitle,
            long questionCount) {
        return new TeacherAssessmentView(
                exam.getId(),
                exam.getTeacherId(),
                exam.getCourseId(),
                courseTitle,
                exam.getLessonId(),
                lessonTitle,
                exam.getKind(),
                exam.getTitle(),
                exam.getInstructions(),
                exam.getStartsAt(),
                exam.getEndsAt(),
                exam.getDurationMin(),
                exam.getMaxAttempts(),
                exam.getResultPolicy(),
                exam.getAnswerRevealPolicy(),
                exam.getScoreAggregationPolicy(),
                exam.isShuffleQuestions(),
                exam.isShuffleOptions(),
                questionCount,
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

    private TeacherExamQuestionView toTeacherQuestionView(ExamQuestion q) {
        List<TeacherExamQuestionOptionView> optionViews = q.getOptions() != null
                ? q.getOptions().stream()
                .map(opt -> new TeacherExamQuestionOptionView(opt.getId(), opt.getText(), opt.isCorrect(), opt.getSortOrder()))
                .toList()
                : List.of();
        return new TeacherExamQuestionView(
                q.getId(),
                q.getExamId(),
                q.getSourceQuestionId(),
                q.getType(),
                q.getText(),
                mediaImageStorageService.resolveImageUrl(q.getImageKey()),
                q.getMarks(),
                q.getExplanation(),
                q.getSortOrder(),
                optionViews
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
                exam.getAnswerRevealPolicy(),
                exam.getScoreAggregationPolicy(),
                exam.canShowAnswersToStudent(true, now),
                exam.isShuffleQuestions(),
                exam.isShuffleOptions(),
                exam.getTotalMarks(),
                exam.resolveWindowState(now)
        );
    }
}
