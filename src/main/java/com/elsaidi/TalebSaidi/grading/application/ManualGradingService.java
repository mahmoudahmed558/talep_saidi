package com.elsaidi.TalebSaidi.grading.application;

import com.elsaidi.TalebSaidi.catalog.application.CourseCatalogGateway;
import com.elsaidi.TalebSaidi.catalog.application.CourseSummaryDto;
import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.common.security.TeacherScope;
import com.elsaidi.TalebSaidi.common.security.TenantDatabaseSessionHelper;
import com.elsaidi.TalebSaidi.grading.api.AdjustScoreRequest;
import com.elsaidi.TalebSaidi.grading.api.AdjustScoreResponse;
import com.elsaidi.TalebSaidi.grading.api.BatchGradeEssayAnswersRequest;
import com.elsaidi.TalebSaidi.grading.api.BatchGradeEssayAnswersResponse;
import com.elsaidi.TalebSaidi.grading.api.EssayAnswerGradingItemView;
import com.elsaidi.TalebSaidi.grading.api.ExamReportSummaryView;
import com.elsaidi.TalebSaidi.grading.api.GradeEssayAnswerRequest;
import com.elsaidi.TalebSaidi.grading.api.GradeEssayAnswerResponse;
import com.elsaidi.TalebSaidi.grading.api.ManualGradingAttemptDetailView;
import com.elsaidi.TalebSaidi.grading.api.ManualGradingQueueItemView;
import com.elsaidi.TalebSaidi.grading.api.QuestionAnalyticsReportItemView;
import com.elsaidi.TalebSaidi.grading.api.StudentAttemptReportDetailView;
import com.elsaidi.TalebSaidi.grading.api.StudentExamScoreReportItemView;
import com.elsaidi.TalebSaidi.grading.domain.AttemptManualGradingCompletedEvent;
import com.elsaidi.TalebSaidi.grading.domain.ExamScoreAdjustedEvent;
import com.elsaidi.TalebSaidi.grading.domain.ScoreCalculationPolicy;
import com.elsaidi.TalebSaidi.grading.infrastructure.JdbcManualGradingRepository;
import com.elsaidi.TalebSaidi.grading.infrastructure.JdbcManualGradingRepository.AttemptHeaderRow;
import com.elsaidi.TalebSaidi.grading.infrastructure.JdbcManualGradingRepository.AttemptQuestionAnswerRow;
import com.elsaidi.TalebSaidi.grading.infrastructure.JdbcManualGradingRepository.ExamReportSummaryData;
import com.elsaidi.TalebSaidi.grading.infrastructure.JdbcManualGradingRepository.PendingAttemptRow;
import com.elsaidi.TalebSaidi.grading.infrastructure.JdbcManualGradingRepository.QuestionAnalyticsData;
import com.elsaidi.TalebSaidi.grading.infrastructure.JdbcManualGradingRepository.StudentReportAttemptRow;
import com.elsaidi.TalebSaidi.identity.api.UserSummaryView;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.media.application.MediaImageStorageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Application service orchestrating manual essay grading queue retrieval (GRD-001),
 * essay answer grading with feedback & idempotency (GRD-002), and authoritative final score
 * aggregation with atomic {@code PENDING_MANUAL -> GRADED} transition (GRD-003).
 *
 * <p><strong>Security & Isolation:</strong> Every operation enforces {@link StaffPermission#ESSAY_GRADE}
 * within the caller's server-resolved {@code effectiveTeacherId}, binds the transaction-local
 * PostgreSQL tenant context, and returns {@code 404 GRD-001} on cross-tenant attempt lookups (anti-IDOR).</p>
 */
@Service
public class ManualGradingService {

    private static final Logger log = LoggerFactory.getLogger(ManualGradingService.class);

    private final JdbcManualGradingRepository gradingRepository;
    private final TeacherScope teacherScope;
    private final TenantDatabaseSessionHelper tenantDatabaseSessionHelper;
    private final UserLifecycleService userLifecycleService;
    private final CourseCatalogGateway courseCatalogGateway;
    private final AuditTrailPublisher auditTrailPublisher;
    private final ApplicationEventPublisher eventPublisher;
    private final MediaImageStorageService mediaImageStorageService;
    private Clock clock = Clock.systemUTC();

    public ManualGradingService(
            JdbcManualGradingRepository gradingRepository,
            TeacherScope teacherScope,
            TenantDatabaseSessionHelper tenantDatabaseSessionHelper,
            UserLifecycleService userLifecycleService,
            CourseCatalogGateway courseCatalogGateway,
            AuditTrailPublisher auditTrailPublisher,
            ApplicationEventPublisher eventPublisher) {
        this(
                gradingRepository,
                teacherScope,
                tenantDatabaseSessionHelper,
                userLifecycleService,
                courseCatalogGateway,
                auditTrailPublisher,
                eventPublisher,
                null
        );
    }

    @Autowired
    public ManualGradingService(
            JdbcManualGradingRepository gradingRepository,
            TeacherScope teacherScope,
            TenantDatabaseSessionHelper tenantDatabaseSessionHelper,
            UserLifecycleService userLifecycleService,
            CourseCatalogGateway courseCatalogGateway,
            AuditTrailPublisher auditTrailPublisher,
            ApplicationEventPublisher eventPublisher,
            MediaImageStorageService mediaImageStorageService) {
        this.gradingRepository = Objects.requireNonNull(gradingRepository, "gradingRepository must not be null");
        this.teacherScope = Objects.requireNonNull(teacherScope, "teacherScope must not be null");
        this.tenantDatabaseSessionHelper = Objects.requireNonNull(tenantDatabaseSessionHelper, "tenantDatabaseSessionHelper must not be null");
        this.userLifecycleService = Objects.requireNonNull(userLifecycleService, "userLifecycleService must not be null");
        this.courseCatalogGateway = Objects.requireNonNull(courseCatalogGateway, "courseCatalogGateway must not be null");
        this.auditTrailPublisher = Objects.requireNonNull(auditTrailPublisher, "auditTrailPublisher must not be null");
        this.eventPublisher = Objects.requireNonNull(eventPublisher, "eventPublisher must not be null");
        this.mediaImageStorageService = mediaImageStorageService;
    }

    /**
     * Package/test-visible clock hook for deterministic UTC timestamp verification.
     */
    public void setClock(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    // ==================== GRD-001: Manual Grading Queue ====================

    /**
     * Lists {@code PENDING_MANUAL} attempts belonging strictly to the authenticated teacher space,
     * with optional filters by {@code examId}, {@code courseId}, {@code studentId}, and/or
     * {@code studentQuery} (Arabic/English student name or Egyptian phone number).
     */
    @Transactional(readOnly = true)
    public Page<ManualGradingQueueItemView> listManualGradingQueue(
            UUID examId,
            UUID courseId,
            UUID studentId,
            String studentQuery,
            Pageable pageable) {
        UUID teacherId = teacherScope.requirePermission(StaffPermission.ESSAY_GRADE);
        tenantDatabaseSessionHelper.bindTransactionTenant(teacherId);

        if (courseId != null) {
            CourseSummaryDto course = courseCatalogGateway.findCourseSummary(courseId)
                    .filter(c -> teacherId.equals(c.teacherId()))
                    .orElseThrow(() -> new BusinessException(ErrorCode.COURSE_NOT_FOUND));
            Objects.requireNonNull(course);
        }
        if (examId != null && !gradingRepository.isExamOwnedByTeacher(teacherId, examId)) {
            throw new BusinessException(ErrorCode.ASSESSMENT_NOT_FOUND);
        }

        Collection<UUID> matchedStudentIds = null;
        Map<UUID, UserSummaryView> preloadedUsers = Map.of();

        if (studentQuery != null && !studentQuery.isBlank()) {
            List<UUID> scopedPendingStudentIds = gradingRepository.findDistinctPendingStudentIdsForTeacher(
                    teacherId, examId, courseId);
            if (scopedPendingStudentIds.isEmpty()) {
                return Page.empty(pageable);
            }
            preloadedUsers = userLifecycleService.searchSummariesByIdsAndQuery(scopedPendingStudentIds, studentQuery);
            if (preloadedUsers.isEmpty()) {
                return Page.empty(pageable);
            }
            matchedStudentIds = preloadedUsers.keySet();
        }

        Page<PendingAttemptRow> page = gradingRepository.findPendingManualAttempts(
                teacherId, examId, courseId, studentId, matchedStudentIds, pageable);

        if (page.isEmpty()) {
            return Page.empty(pageable);
        }

        Set<UUID> courseIds = page.getContent().stream()
                .map(PendingAttemptRow::courseId)
                .collect(Collectors.toSet());
        Map<UUID, CourseSummaryDto> courses = courseCatalogGateway.findCoursesSummary(courseIds);

        Set<UUID> studentIds = page.getContent().stream()
                .map(PendingAttemptRow::studentId)
                .collect(Collectors.toSet());
        Map<UUID, UserSummaryView> users = preloadedUsers.isEmpty()
                ? userLifecycleService.getSummariesByIds(studentIds)
                : preloadedUsers;

        List<ManualGradingQueueItemView> items = page.getContent().stream()
                .map(row -> {
                    CourseSummaryDto course = courses.get(row.courseId());
                    UserSummaryView student = users.get(row.studentId());
                    return new ManualGradingQueueItemView(
                            row.attemptId(),
                            row.examId(),
                            row.examKind(),
                            row.examTitle(),
                            row.courseId(),
                            course != null ? course.title() : null,
                            row.studentId(),
                            student != null ? student.fullName() : null,
                            student != null ? student.maskedPhone() : null,
                            row.attemptNo(),
                            row.status(),
                            row.submitReason(),
                            row.submittedAt(),
                            row.autoScore(),
                            row.manualScore(),
                            row.finalScore(),
                            row.totalMarks(),
                            row.totalEssayCount(),
                            row.gradedEssayCount(),
                            row.pendingEssayCount(),
                            row.scoreVersion()
                    );
                })
                .toList();

        return new PageImpl<>(items, pageable, page.getTotalElements());
    }

    /**
     * Retrieves detailed grading workbench information for a single attempt strictly owned by the teacher space.
     */
    @Transactional(readOnly = true)
    public ManualGradingAttemptDetailView getAttemptGradingDetail(UUID attemptId) {
        Objects.requireNonNull(attemptId, "attemptId must not be null");
        UUID teacherId = teacherScope.requirePermission(StaffPermission.ESSAY_GRADE);
        tenantDatabaseSessionHelper.bindTransactionTenant(teacherId);

        AttemptHeaderRow attempt = gradingRepository.findAttemptForTeacher(teacherId, attemptId)
                .orElseThrow(() -> new BusinessException(ErrorCode.GRADING_ATTEMPT_NOT_FOUND));

        List<AttemptQuestionAnswerRow> qaRows = gradingRepository.findAttemptQuestionsAndAnswers(attemptId);
        ScoreCalculationPolicy.FinalScoreSummary scoreSummary = computeScoreSummary(attempt, qaRows);

        Set<UUID> userIdsToLoad = new LinkedHashSet<>();
        userIdsToLoad.add(attempt.studentId());
        for (AttemptQuestionAnswerRow row : qaRows) {
            if (row.gradedBy() != null) {
                userIdsToLoad.add(row.gradedBy());
            }
        }
        Map<UUID, UserSummaryView> users = userLifecycleService.getSummariesByIds(userIdsToLoad);
        UserSummaryView student = users.get(attempt.studentId());

        String courseTitle = courseCatalogGateway.findCourseSummary(attempt.courseId())
                .map(CourseSummaryDto::title)
                .orElse(null);

        List<EssayAnswerGradingItemView> essayItems = qaRows.stream()
                .filter(row -> ScoreCalculationPolicy.QUESTION_TYPE_ESSAY.equals(row.type()))
                .map(row -> {
                    UserSummaryView grader = row.gradedBy() != null ? users.get(row.gradedBy()) : null;
                    boolean hasResponse = (row.answerText() != null && !row.answerText().isBlank())
                            || (row.answerImageKey() != null && !row.answerImageKey().isBlank());
                    String resolvedQuestionImage = mediaImageStorageService != null
                            ? mediaImageStorageService.resolveImageUrl(row.imageKey())
                            : row.imageKey();
                    return new EssayAnswerGradingItemView(
                            row.examQuestionId(),
                            row.sortOrder(),
                            row.text(),
                            resolvedQuestionImage,
                            row.marks(),
                            row.explanation(),
                            row.answerText(),
                            row.answerImageKey(),
                            hasResponse,
                            row.score(),
                            row.isCorrect(),
                            row.feedback(),
                            row.gradedBy(),
                            grader != null ? grader.fullName() : null,
                            row.gradedAt(),
                            row.score() == null
                    );
                })
                .toList();

        return new ManualGradingAttemptDetailView(
                attempt.attemptId(),
                attempt.examId(),
                attempt.examKind(),
                attempt.examTitle(),
                attempt.courseId(),
                courseTitle,
                attempt.studentId(),
                student != null ? student.fullName() : null,
                student != null ? student.maskedPhone() : null,
                attempt.attemptNo(),
                attempt.status(),
                attempt.submitReason(),
                attempt.startedAt(),
                attempt.submittedAt(),
                scoreSummary.autoScore(),
                scoreSummary.autoMaxScore(),
                scoreSummary.manualScore(),
                scoreSummary.manualMaxScore(),
                scoreSummary.finalScore(),
                scoreSummary.maxScore(),
                scoreSummary.percentage(),
                scoreSummary.totalEssayCount(),
                scoreSummary.gradedEssayCount(),
                scoreSummary.pendingEssayCount(),
                attempt.scoreVersion(),
                essayItems
        );
    }

    // ==================== GRD-002 & GRD-003: Single Essay Grading & Final Score Aggregation ====================

    /**
     * Grades a single essay answer with score validation, feedback sanitization, grader identity recording,
     * idempotent replay protection, row-level attempt locking, and automatic final score aggregation.
     */
    @Transactional
    public GradeEssayAnswerResponse gradeEssayAnswer(
            UUID attemptId,
            Long examQuestionId,
            GradeEssayAnswerRequest request) {
        Objects.requireNonNull(attemptId, "attemptId must not be null");
        Objects.requireNonNull(examQuestionId, "examQuestionId must not be null");
        Objects.requireNonNull(request, "request must not be null");

        UUID teacherId = teacherScope.requirePermission(StaffPermission.ESSAY_GRADE);
        AuthenticatedUser actor = requireAuthenticatedActor();
        tenantDatabaseSessionHelper.bindTransactionTenant(teacherId);

        AttemptHeaderRow lockedAttempt = gradingRepository.lockAttemptForTeacher(teacherId, attemptId)
                .orElseThrow(() -> new BusinessException(ErrorCode.GRADING_ATTEMPT_NOT_FOUND));

        if (ScoreCalculationPolicy.STATUS_IN_PROGRESS.equals(lockedAttempt.status())) {
            throw new BusinessException(
                    ErrorCode.GRADING_ATTEMPT_NOT_PENDING,
                    "Attempt is still IN_PROGRESS and has not been submitted yet");
        }

        List<AttemptQuestionAnswerRow> qaRows = gradingRepository.findAttemptQuestionsAndAnswers(attemptId);
        AttemptQuestionAnswerRow target = qaRows.stream()
                .filter(row -> examQuestionId.equals(row.examQuestionId()))
                .findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.GRADING_ANSWER_NOT_FOUND));

        if (!ScoreCalculationPolicy.QUESTION_TYPE_ESSAY.equals(target.type())) {
            throw new BusinessException(
                    ErrorCode.GRADING_QUESTION_NOT_ESSAY,
                    "Question " + examQuestionId + " has type " + target.type() + " and cannot be manually essay-graded");
        }

        BigDecimal normalizedScore = ScoreCalculationPolicy.validateAndNormalizeEssayScore(
                request.score(), target.marks());
        String normalizedFeedback = ScoreCalculationPolicy.normalizeFeedback(request.feedback());

        // Idempotent replay check: identical score & feedback on an already-graded essay returns safely without side effects
        if (target.score() != null) {
            if (ScoreCalculationPolicy.isIdempotentReplay(
                    target.score(), target.feedback(), normalizedScore, normalizedFeedback)) {
                ScoreCalculationPolicy.FinalScoreSummary currentSummary = computeScoreSummary(lockedAttempt, qaRows);
                return new GradeEssayAnswerResponse(
                        lockedAttempt.attemptId(),
                        lockedAttempt.examId(),
                        examQuestionId,
                        ScoreCalculationPolicy.normalizeScale(target.score()),
                        ScoreCalculationPolicy.normalizeScale(target.marks()),
                        target.isCorrect(),
                        ScoreCalculationPolicy.normalizeFeedback(target.feedback()),
                        target.gradedBy(),
                        target.gradedAt(),
                        lockedAttempt.status(),
                        currentSummary.autoScore(),
                        currentSummary.autoMaxScore(),
                        currentSummary.manualScore(),
                        currentSummary.manualMaxScore(),
                        currentSummary.finalScore(),
                        currentSummary.maxScore(),
                        currentSummary.percentage(),
                        currentSummary.totalEssayCount(),
                        currentSummary.gradedEssayCount(),
                        currentSummary.pendingEssayCount(),
                        lockedAttempt.scoreVersion(),
                        true
                );
            }
            throw new BusinessException(
                    ErrorCode.GRADING_ANSWER_ALREADY_GRADED,
                    "Essay question " + examQuestionId + " has already been graded with score " + target.score());
        }

        if (!ScoreCalculationPolicy.STATUS_PENDING_MANUAL.equals(lockedAttempt.status())) {
            throw new BusinessException(
                    ErrorCode.GRADING_ATTEMPT_NOT_PENDING,
                    "Attempt status is " + lockedAttempt.status() + "; only PENDING_MANUAL attempts accept manual grading");
        }

        if (request.expectedVersion() != null && !request.expectedVersion().equals(lockedAttempt.scoreVersion())) {
            throw new BusinessException(
                    ErrorCode.CONCURRENCY_CONFLICT,
                    "Attempt was modified concurrently (expected version " + request.expectedVersion()
                            + ", actual " + lockedAttempt.scoreVersion() + ")");
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        boolean isCorrect = ScoreCalculationPolicy.deriveEssayCorrectness(normalizedScore, target.marks());

        gradingRepository.saveEssayAnswerGrade(
                attemptId,
                examQuestionId,
                target.attemptAnswerId(),
                normalizedScore,
                isCorrect,
                actor.userId(),
                now,
                normalizedFeedback
        );

        // Build updated snapshot for authoritative final score aggregation (GRD-003)
        List<AttemptQuestionAnswerRow> updatedRows = qaRows.stream()
                .map(row -> examQuestionId.equals(row.examQuestionId())
                        ? new AttemptQuestionAnswerRow(
                                row.examQuestionId(), row.type(), row.text(), row.imageKey(),
                                row.marks(), row.explanation(), row.sortOrder(), row.attemptAnswerId(),
                                row.answerText(), row.answerImageKey(), isCorrect, normalizedScore,
                                actor.userId(), now, normalizedFeedback)
                        : row)
                .toList();

        ScoreCalculationPolicy.FinalScoreSummary summary = computeScoreSummary(lockedAttempt, updatedRows);
        long newVersion = gradingRepository.updateAttemptScoresAndStatus(
                attemptId,
                summary.manualScore(),
                summary.finalScore(),
                summary.targetStatus()
        );

        publishEssayGradedAudit(lockedAttempt, examQuestionId, normalizedScore, target.marks(),
                normalizedFeedback != null, summary, newVersion);

        if (summary.isCompleted()) {
            publishGradingCompletedAuditAndEvent(lockedAttempt, summary, newVersion, actor.userId(), now);
        }

        log.info("GRADING_EVENT=ESSAY_ANSWER_GRADED attemptId={} examId={} questionId={} score={}/{} status={} pendingEssays={} version={}",
                attemptId, lockedAttempt.examId(), examQuestionId, normalizedScore, target.marks(),
                summary.targetStatus(), summary.pendingEssayCount(), newVersion);

        return new GradeEssayAnswerResponse(
                lockedAttempt.attemptId(),
                lockedAttempt.examId(),
                examQuestionId,
                normalizedScore,
                ScoreCalculationPolicy.normalizeScale(target.marks()),
                isCorrect,
                normalizedFeedback,
                actor.userId(),
                now,
                summary.targetStatus(),
                summary.autoScore(),
                summary.autoMaxScore(),
                summary.manualScore(),
                summary.manualMaxScore(),
                summary.finalScore(),
                summary.maxScore(),
                summary.percentage(),
                summary.totalEssayCount(),
                summary.gradedEssayCount(),
                summary.pendingEssayCount(),
                newVersion,
                false
        );
    }

    // ==================== GRD-002 & GRD-003: Atomic Batch Essay Grading ====================

    /**
     * Atomically validates and grades one or more essay answers for an attempt in a single transaction,
     * computing the updated final score once all essays are saved.
     */
    @Transactional
    public BatchGradeEssayAnswersResponse gradeAttemptEssaysBatch(
            UUID attemptId,
            BatchGradeEssayAnswersRequest request) {
        Objects.requireNonNull(attemptId, "attemptId must not be null");
        Objects.requireNonNull(request, "request must not be null");

        UUID teacherId = teacherScope.requirePermission(StaffPermission.ESSAY_GRADE);
        AuthenticatedUser actor = requireAuthenticatedActor();
        tenantDatabaseSessionHelper.bindTransactionTenant(teacherId);

        // Reject duplicate examQuestionId in same batch
        Set<Long> seenQuestionIds = new HashSet<>();
        for (BatchGradeEssayAnswersRequest.Item item : request.items()) {
            if (!seenQuestionIds.add(item.examQuestionId())) {
                throw new BusinessException(
                        ErrorCode.VALIDATION_FAILED,
                        "Duplicate examQuestionId in batch grading request: " + item.examQuestionId());
            }
        }

        AttemptHeaderRow lockedAttempt = gradingRepository.lockAttemptForTeacher(teacherId, attemptId)
                .orElseThrow(() -> new BusinessException(ErrorCode.GRADING_ATTEMPT_NOT_FOUND));

        if (ScoreCalculationPolicy.STATUS_IN_PROGRESS.equals(lockedAttempt.status())) {
            throw new BusinessException(
                    ErrorCode.GRADING_ATTEMPT_NOT_PENDING,
                    "Attempt is still IN_PROGRESS and has not been submitted yet");
        }

        List<AttemptQuestionAnswerRow> qaRows = gradingRepository.findAttemptQuestionsAndAnswers(attemptId);
        Map<Long, AttemptQuestionAnswerRow> rowByQuestionId = qaRows.stream()
                .collect(Collectors.toMap(AttemptQuestionAnswerRow::examQuestionId, Function.identity(), (a, b) -> a, LinkedHashMap::new));

        // Phase 1: Validate every item before writing any mutation (all-or-nothing atomicity)
        List<ValidatedBatchItem> validatedItems = new ArrayList<>(request.items().size());
        int newMutationCount = 0;

        for (BatchGradeEssayAnswersRequest.Item item : request.items()) {
            AttemptQuestionAnswerRow target = rowByQuestionId.get(item.examQuestionId());
            if (target == null) {
                throw new BusinessException(
                        ErrorCode.GRADING_ANSWER_NOT_FOUND,
                        "Question " + item.examQuestionId() + " does not belong to attempt " + attemptId);
            }
            if (!ScoreCalculationPolicy.QUESTION_TYPE_ESSAY.equals(target.type())) {
                throw new BusinessException(
                        ErrorCode.GRADING_QUESTION_NOT_ESSAY,
                        "Question " + item.examQuestionId() + " has type " + target.type() + " and cannot be manually essay-graded");
            }
            BigDecimal normalizedScore = ScoreCalculationPolicy.validateAndNormalizeEssayScore(item.score(), target.marks());
            String normalizedFeedback = ScoreCalculationPolicy.normalizeFeedback(item.feedback());

            if (target.score() != null) {
                if (ScoreCalculationPolicy.isIdempotentReplay(
                        target.score(), target.feedback(), normalizedScore, normalizedFeedback)) {
                    validatedItems.add(new ValidatedBatchItem(target, normalizedScore, normalizedFeedback, true));
                    continue;
                }
                throw new BusinessException(
                        ErrorCode.GRADING_ANSWER_ALREADY_GRADED,
                        "Essay question " + item.examQuestionId() + " has already been graded with score " + target.score());
            }
            newMutationCount++;
            validatedItems.add(new ValidatedBatchItem(target, normalizedScore, normalizedFeedback, false));
        }

        // Pure idempotent replay of the entire batch
        if (newMutationCount == 0) {
            ScoreCalculationPolicy.FinalScoreSummary currentSummary = computeScoreSummary(lockedAttempt, qaRows);
            List<BatchGradeEssayAnswersResponse.GradedItem> replayedItems = validatedItems.stream()
                    .map(v -> new BatchGradeEssayAnswersResponse.GradedItem(
                            v.target().examQuestionId(),
                            ScoreCalculationPolicy.normalizeScale(v.target().score()),
                            ScoreCalculationPolicy.normalizeScale(v.target().marks()),
                            v.target().isCorrect(),
                            ScoreCalculationPolicy.normalizeFeedback(v.target().feedback()),
                            v.target().gradedBy(),
                            v.target().gradedAt(),
                            true))
                    .toList();
            return new BatchGradeEssayAnswersResponse(
                    lockedAttempt.attemptId(),
                    lockedAttempt.examId(),
                    lockedAttempt.status(),
                    currentSummary.autoScore(),
                    currentSummary.autoMaxScore(),
                    currentSummary.manualScore(),
                    currentSummary.manualMaxScore(),
                    currentSummary.finalScore(),
                    currentSummary.maxScore(),
                    currentSummary.percentage(),
                    currentSummary.totalEssayCount(),
                    currentSummary.gradedEssayCount(),
                    currentSummary.pendingEssayCount(),
                    lockedAttempt.scoreVersion(),
                    true,
                    replayedItems
            );
        }

        if (!ScoreCalculationPolicy.STATUS_PENDING_MANUAL.equals(lockedAttempt.status())) {
            throw new BusinessException(
                    ErrorCode.GRADING_ATTEMPT_NOT_PENDING,
                    "Attempt status is " + lockedAttempt.status() + "; only PENDING_MANUAL attempts accept manual grading");
        }

        if (request.expectedVersion() != null && !request.expectedVersion().equals(lockedAttempt.scoreVersion())) {
            throw new BusinessException(
                    ErrorCode.CONCURRENCY_CONFLICT,
                    "Attempt was modified concurrently (expected version " + request.expectedVersion()
                            + ", actual " + lockedAttempt.scoreVersion() + ")");
        }

        // Phase 2: Persist newly graded essay items
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        Map<Long, AttemptQuestionAnswerRow> updatedMap = new LinkedHashMap<>(rowByQuestionId);
        List<BatchGradeEssayAnswersResponse.GradedItem> responseItems = new ArrayList<>(validatedItems.size());

        for (ValidatedBatchItem v : validatedItems) {
            AttemptQuestionAnswerRow target = v.target();
            if (v.idempotentReplay()) {
                responseItems.add(new BatchGradeEssayAnswersResponse.GradedItem(
                        target.examQuestionId(),
                        ScoreCalculationPolicy.normalizeScale(target.score()),
                        ScoreCalculationPolicy.normalizeScale(target.marks()),
                        target.isCorrect(),
                        ScoreCalculationPolicy.normalizeFeedback(target.feedback()),
                        target.gradedBy(),
                        target.gradedAt(),
                        true));
                continue;
            }

            boolean isCorrect = ScoreCalculationPolicy.deriveEssayCorrectness(v.normalizedScore(), target.marks());
            gradingRepository.saveEssayAnswerGrade(
                    attemptId,
                    target.examQuestionId(),
                    target.attemptAnswerId(),
                    v.normalizedScore(),
                    isCorrect,
                    actor.userId(),
                    now,
                    v.normalizedFeedback()
            );

            updatedMap.put(target.examQuestionId(), new AttemptQuestionAnswerRow(
                    target.examQuestionId(), target.type(), target.text(), target.imageKey(),
                    target.marks(), target.explanation(), target.sortOrder(), target.attemptAnswerId(),
                    target.answerText(), target.answerImageKey(), isCorrect, v.normalizedScore(),
                    actor.userId(), now, v.normalizedFeedback()));

            responseItems.add(new BatchGradeEssayAnswersResponse.GradedItem(
                    target.examQuestionId(),
                    v.normalizedScore(),
                    ScoreCalculationPolicy.normalizeScale(target.marks()),
                    isCorrect,
                    v.normalizedFeedback(),
                    actor.userId(),
                    now,
                    false));
        }

        // Phase 3: Recompute authoritative final score summary & update attempt atomically
        ScoreCalculationPolicy.FinalScoreSummary summary = computeScoreSummary(
                lockedAttempt, new ArrayList<>(updatedMap.values()));
        long newVersion = gradingRepository.updateAttemptScoresAndStatus(
                attemptId,
                summary.manualScore(),
                summary.finalScore(),
                summary.targetStatus()
        );

        for (ValidatedBatchItem v : validatedItems) {
            if (!v.idempotentReplay()) {
                publishEssayGradedAudit(lockedAttempt, v.target().examQuestionId(), v.normalizedScore(),
                        v.target().marks(), v.normalizedFeedback() != null, summary, newVersion);
            }
        }

        if (summary.isCompleted()) {
            publishGradingCompletedAuditAndEvent(lockedAttempt, summary, newVersion, actor.userId(), now);
        }

        log.info("GRADING_EVENT=ESSAY_BATCH_GRADED attemptId={} examId={} newlyGraded={} status={} pendingEssays={} version={}",
                attemptId, lockedAttempt.examId(), newMutationCount, summary.targetStatus(), summary.pendingEssayCount(), newVersion);

        return new BatchGradeEssayAnswersResponse(
                lockedAttempt.attemptId(),
                lockedAttempt.examId(),
                summary.targetStatus(),
                summary.autoScore(),
                summary.autoMaxScore(),
                summary.manualScore(),
                summary.manualMaxScore(),
                summary.finalScore(),
                summary.maxScore(),
                summary.percentage(),
                summary.totalEssayCount(),
                summary.gradedEssayCount(),
                summary.pendingEssayCount(),
                newVersion,
                false,
                responseItems
        );
    }

    // ==================== GRD-004: Score Adjustment with Mandatory Audit Reason (BR-12) ====================

    /**
     * Adjusts the awarded score for an already graded question answer with a mandatory reason,
     * immutable audit logging, optimistic concurrency checking, and final score recalculation (GRD-004, BR-12).
     */
    @Transactional
    public AdjustScoreResponse adjustScore(
            UUID attemptId,
            Long examQuestionId,
            AdjustScoreRequest request) {
        Objects.requireNonNull(attemptId, "attemptId must not be null");
        Objects.requireNonNull(examQuestionId, "examQuestionId must not be null");
        Objects.requireNonNull(request, "request must not be null");

        UUID teacherId = teacherScope.requireEffectiveTeacherId();
        AuthenticatedUser actor = requireAuthenticatedActor();
        if (!"TEACHER".equalsIgnoreCase(actor.role()) || !teacherId.equals(actor.userId())) {
            throw new BusinessException(
                    ErrorCode.ACCESS_DENIED,
                    "Audited score adjustments on graded attempts are restricted strictly to the owning TEACHER (BR-02, BR-12)");
        }
        tenantDatabaseSessionHelper.bindTransactionTenant(teacherId);

        String trimmedReason = request.reason() != null ? request.reason().trim() : "";
        if (trimmedReason.length() < 5 || trimmedReason.length() > 500) {
            throw new BusinessException(
                    ErrorCode.GRADING_ADJUSTMENT_REASON_REQUIRED,
                    "Score adjustment requires a valid reason between 5 and 500 characters (BR-12)");
        }

        AttemptHeaderRow lockedAttempt = gradingRepository.lockAttemptForTeacher(teacherId, attemptId)
                .orElseThrow(() -> new BusinessException(ErrorCode.GRADING_ATTEMPT_NOT_FOUND));

        if (ScoreCalculationPolicy.STATUS_IN_PROGRESS.equals(lockedAttempt.status())) {
            throw new BusinessException(
                    ErrorCode.GRADING_ATTEMPT_NOT_PENDING,
                    "Attempt is still IN_PROGRESS and cannot have scores adjusted");
        }

        List<AttemptQuestionAnswerRow> qaRows = gradingRepository.findAttemptQuestionsAndAnswers(attemptId);
        AttemptQuestionAnswerRow target = qaRows.stream()
                .filter(row -> examQuestionId.equals(row.examQuestionId()))
                .findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.GRADING_ANSWER_NOT_FOUND));

        if (target.score() == null) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "Question " + examQuestionId + " has not been graded yet; use initial essay grading endpoint");
        }

        if (request.expectedVersion() != null && !request.expectedVersion().equals(lockedAttempt.scoreVersion())) {
            throw new BusinessException(
                    ErrorCode.CONCURRENCY_CONFLICT,
                    "Attempt was modified concurrently (expected version " + request.expectedVersion()
                            + ", actual " + lockedAttempt.scoreVersion() + ")");
        }

        BigDecimal normalizedNewScore = ScoreCalculationPolicy.validateAndNormalizeEssayScore(
                request.newScore(), target.marks());
        BigDecimal previousScore = target.score();
        BigDecimal delta = normalizedNewScore.subtract(previousScore);

        String effectiveFeedback = request.feedback() != null
                ? ScoreCalculationPolicy.normalizeFeedback(request.feedback())
                : ScoreCalculationPolicy.normalizeFeedback(target.feedback());

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        boolean isCorrect = ScoreCalculationPolicy.deriveEssayCorrectness(normalizedNewScore, target.marks());

        gradingRepository.saveEssayAnswerGrade(
                attemptId,
                examQuestionId,
                target.attemptAnswerId(),
                normalizedNewScore,
                isCorrect,
                actor.userId(),
                now,
                effectiveFeedback
        );

        List<AttemptQuestionAnswerRow> updatedRows = qaRows.stream()
                .map(row -> examQuestionId.equals(row.examQuestionId())
                        ? new AttemptQuestionAnswerRow(
                                row.examQuestionId(), row.type(), row.text(), row.imageKey(),
                                row.marks(), row.explanation(), row.sortOrder(), row.attemptAnswerId(),
                                row.answerText(), row.answerImageKey(), isCorrect, normalizedNewScore,
                                actor.userId(), now, effectiveFeedback)
                        : row)
                .toList();

        ScoreCalculationPolicy.FinalScoreSummary summary = computeScoreSummary(lockedAttempt, updatedRows);
        long newVersion = gradingRepository.updateAttemptScoresAndStatus(
                attemptId,
                summary.manualScore(),
                summary.finalScore(),
                summary.targetStatus()
        );

        // Audit Trail log entry (BR-12)
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("teacherId", lockedAttempt.teacherId().toString());
        meta.put("examId", lockedAttempt.examId().toString());
        meta.put("courseId", lockedAttempt.courseId().toString());
        meta.put("studentId", lockedAttempt.studentId().toString());
        meta.put("examQuestionId", examQuestionId);
        meta.put("previousScore", previousScore);
        meta.put("newScore", normalizedNewScore);
        meta.put("scoreDelta", delta);
        meta.put("questionMaxMarks", ScoreCalculationPolicy.normalizeScale(target.marks()));
        meta.put("reason", trimmedReason);
        meta.put("adjustedBy", actor.userId().toString());
        meta.put("newFinalScore", summary.finalScore());
        meta.put("scoreVersion", newVersion);

        auditTrailPublisher.publish(
                "SCORE_ADJUSTED",
                "EXAM_ATTEMPT",
                lockedAttempt.attemptId().toString(),
                meta
        );

        // Publish domain event for student notification and downstream consumers (GRD-005)
        eventPublisher.publishEvent(new ExamScoreAdjustedEvent(
                lockedAttempt.attemptId(),
                lockedAttempt.examId(),
                lockedAttempt.courseId(),
                lockedAttempt.teacherId(),
                lockedAttempt.studentId(),
                examQuestionId,
                previousScore,
                normalizedNewScore,
                delta,
                trimmedReason,
                summary.finalScore(),
                summary.maxScore(),
                summary.percentage(),
                newVersion,
                actor.userId(),
                now
        ));

        log.info("GRADING_EVENT=SCORE_ADJUSTED attemptId={} questionId={} prev={} new={} delta={} reason='{}' version={}",
                attemptId, examQuestionId, previousScore, normalizedNewScore, delta, trimmedReason, newVersion);

        return new AdjustScoreResponse(
                lockedAttempt.attemptId(),
                lockedAttempt.examId(),
                examQuestionId,
                ScoreCalculationPolicy.normalizeScale(previousScore),
                normalizedNewScore,
                ScoreCalculationPolicy.normalizeScale(delta),
                ScoreCalculationPolicy.normalizeScale(target.marks()),
                isCorrect,
                trimmedReason,
                effectiveFeedback,
                actor.userId(),
                now,
                summary.targetStatus(),
                summary.autoScore(),
                summary.autoMaxScore(),
                summary.manualScore(),
                summary.manualMaxScore(),
                summary.finalScore(),
                summary.maxScore(),
                summary.percentage(),
                newVersion
        );
    }

    // ==================== GRD-006: Basic Teacher Reports ====================

    /**
     * Retrieves aggregated assessment performance KPIs (pass rate, averages, status breakdown) (GRD-006).
     */
    @Transactional(readOnly = true)
    public ExamReportSummaryView getExamReportSummary(UUID examId) {
        Objects.requireNonNull(examId, "examId must not be null");
        UUID teacherId = teacherScope.requirePermission(StaffPermission.REPORTS_VIEW);
        tenantDatabaseSessionHelper.bindTransactionTenant(teacherId);

        ExamReportSummaryData data = gradingRepository.getExamReportSummary(teacherId, examId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ASSESSMENT_NOT_FOUND));

        String courseTitle = courseCatalogGateway.findCourseSummary(data.courseId())
                .map(CourseSummaryDto::title)
                .orElse(null);

        BigDecimal passingMarks = data.totalMarks() != null
                ? data.totalMarks().multiply(BigDecimal.valueOf(0.50)).setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(2);

        BigDecimal passRate = data.completedAttempts() > 0
                ? BigDecimal.valueOf(data.passCount() * 100.0 / data.completedAttempts()).setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(2);

        return new ExamReportSummaryView(
                data.examId(),
                data.examTitle(),
                data.examKind(),
                data.courseId(),
                courseTitle,
                data.scoreAggregationPolicy(),
                ScoreCalculationPolicy.normalizeScale(data.totalMarks()),
                passingMarks,
                data.uniqueStudentsCount(),
                data.totalAttempts(),
                data.completedAttempts(),
                data.pendingManualAttempts(),
                data.inProgressAttempts(),
                data.averageScore(),
                data.maxScore(),
                data.minScore(),
                data.passCount(),
                data.failCount(),
                passRate
        );
    }

    /**
     * Retrieves question error rates and average scores ordered by highest error rate first (الأسئلة الأكثر خطأ) (GRD-006).
     */
    @Transactional(readOnly = true)
    public List<QuestionAnalyticsReportItemView> getExamQuestionsAnalytics(UUID examId) {
        Objects.requireNonNull(examId, "examId must not be null");
        UUID teacherId = teacherScope.requirePermission(StaffPermission.REPORTS_VIEW);
        tenantDatabaseSessionHelper.bindTransactionTenant(teacherId);

        if (!gradingRepository.isExamOwnedByTeacher(teacherId, examId)) {
            throw new BusinessException(ErrorCode.ASSESSMENT_NOT_FOUND);
        }

        List<QuestionAnalyticsData> rows = gradingRepository.getExamQuestionsAnalytics(teacherId, examId);

        return rows.stream()
                .map(row -> {
                    BigDecimal errorRate = row.totalAnswersCount() > 0
                            ? BigDecimal.valueOf(row.incorrectAnswersCount() * 100.0 / row.totalAnswersCount()).setScale(2, RoundingMode.HALF_UP)
                            : BigDecimal.ZERO.setScale(2);

                    return new QuestionAnalyticsReportItemView(
                            row.examQuestionId(),
                            row.sortOrder(),
                            row.type(),
                            row.text(),
                            ScoreCalculationPolicy.normalizeScale(row.marks()),
                            row.totalAnswersCount(),
                            row.correctAnswersCount(),
                            row.incorrectAnswersCount(),
                            row.averageScore(),
                            errorRate
                    );
                })
                .toList();
    }

    /**
     * Retrieves a paginated list of student scores for an assessment with search and masked phone (D-018) (GRD-006).
     */
    @Transactional(readOnly = true)
    public Page<StudentExamScoreReportItemView> getStudentExamScoresReport(
            UUID examId,
            String studentQuery,
            Pageable pageable) {
        Objects.requireNonNull(examId, "examId must not be null");
        Objects.requireNonNull(pageable, "pageable must not be null");

        UUID teacherId = teacherScope.requirePermission(StaffPermission.REPORTS_VIEW);
        tenantDatabaseSessionHelper.bindTransactionTenant(teacherId);

        if (!gradingRepository.isExamOwnedByTeacher(teacherId, examId)) {
            throw new BusinessException(ErrorCode.ASSESSMENT_NOT_FOUND);
        }

        Collection<UUID> matchedStudentIds = null;
        Map<UUID, UserSummaryView> preloadedUsers = Map.of();

        if (studentQuery != null && !studentQuery.isBlank()) {
            List<UUID> scopedStudentIds = gradingRepository.findDistinctAttemptStudentIdsForTeacher(teacherId, examId);
            if (scopedStudentIds.isEmpty()) {
                return Page.empty(pageable);
            }
            preloadedUsers = userLifecycleService.searchSummariesByIdsAndQuery(scopedStudentIds, studentQuery);
            if (preloadedUsers.isEmpty()) {
                return Page.empty(pageable);
            }
            matchedStudentIds = preloadedUsers.keySet();
        }

        Page<StudentReportAttemptRow> page = gradingRepository.findStudentExamScoresReport(
                teacherId, examId, matchedStudentIds, pageable);

        if (page.isEmpty()) {
            return Page.empty(pageable);
        }

        Set<UUID> studentIds = page.getContent().stream()
                .map(StudentReportAttemptRow::studentId)
                .collect(Collectors.toSet());

        Map<UUID, UserSummaryView> users = preloadedUsers.isEmpty()
                ? userLifecycleService.getSummariesByIds(studentIds)
                : preloadedUsers;

        List<StudentExamScoreReportItemView> items = page.getContent().stream()
                .map(row -> {
                    UserSummaryView student = users.get(row.studentId());
                    BigDecimal totalMarks = row.totalMarks() != null ? row.totalMarks() : BigDecimal.ZERO;
                    BigDecimal passingMarks = totalMarks.multiply(BigDecimal.valueOf(0.50));
                    BigDecimal officialScore = row.finalScore() != null
                            ? ScoreCalculationPolicy.normalizeScale(row.finalScore())
                            : null;
                    boolean passed = "GRADED".equals(row.status())
                            && officialScore != null
                            && officialScore.compareTo(passingMarks) >= 0;

                    BigDecimal percentage = (officialScore != null && totalMarks.compareTo(BigDecimal.ZERO) > 0)
                            ? officialScore.multiply(BigDecimal.valueOf(100))
                                    .divide(totalMarks, 2, RoundingMode.HALF_UP)
                            : null;

                    return new StudentExamScoreReportItemView(
                            row.attemptId(),
                            row.studentId(),
                            student != null ? student.fullName() : null,
                            student != null ? student.maskedPhone() : null,
                            row.attemptNo(),
                            row.attemptsCount(),
                            row.scoreAggregationPolicy(),
                            row.status(),
                            row.submitReason(),
                            row.startedAt(),
                            row.submittedAt(),
                            row.autoScore() != null ? ScoreCalculationPolicy.normalizeScale(row.autoScore()) : null,
                            row.manualScore() != null ? ScoreCalculationPolicy.normalizeScale(row.manualScore()) : null,
                            officialScore,
                            officialScore,
                            row.firstScore() != null ? ScoreCalculationPolicy.normalizeScale(row.firstScore()) : null,
                            row.highestScore() != null ? ScoreCalculationPolicy.normalizeScale(row.highestScore()) : null,
                            row.latestScore() != null ? ScoreCalculationPolicy.normalizeScale(row.latestScore()) : null,
                            ScoreCalculationPolicy.normalizeScale(totalMarks),
                            percentage,
                            passed
                    );
                })
                .toList();

        return new PageImpl<>(items, pageable, page.getTotalElements());
    }

    /**
     * Lists every individual attempt submitted by {@code studentId} for {@code examId},
     * marking which attempt is the canonical official attempt (Wave 05 — ISS-07A-2).
     */
    @Transactional(readOnly = true)
    public List<StudentAttemptReportDetailView> getStudentAttemptsForExam(UUID examId, UUID studentId) {
        Objects.requireNonNull(examId, "examId must not be null");
        Objects.requireNonNull(studentId, "studentId must not be null");
        UUID teacherId = teacherScope.requirePermission(StaffPermission.REPORTS_VIEW);
        tenantDatabaseSessionHelper.bindTransactionTenant(teacherId);

        if (!gradingRepository.isExamOwnedByTeacher(teacherId, examId)) {
            throw new BusinessException(ErrorCode.ASSESSMENT_NOT_FOUND);
        }

        return gradingRepository.findStudentAttemptsForExam(teacherId, examId, studentId).stream()
                .map(row -> {
                    BigDecimal totalMarks = row.totalMarks() != null ? row.totalMarks() : BigDecimal.ZERO;
                    BigDecimal finalScore = row.finalScore() != null
                            ? ScoreCalculationPolicy.normalizeScale(row.finalScore())
                            : null;
                    BigDecimal percentage = (finalScore != null && totalMarks.compareTo(BigDecimal.ZERO) > 0)
                            ? finalScore.multiply(BigDecimal.valueOf(100))
                                    .divide(totalMarks, 2, RoundingMode.HALF_UP)
                            : null;
                    return new StudentAttemptReportDetailView(
                            row.attemptId(),
                            row.attemptNo(),
                            row.status(),
                            row.submitReason(),
                            row.startedAt(),
                            row.submittedAt(),
                            row.autoScore() != null ? ScoreCalculationPolicy.normalizeScale(row.autoScore()) : null,
                            row.manualScore() != null ? ScoreCalculationPolicy.normalizeScale(row.manualScore()) : null,
                            finalScore,
                            ScoreCalculationPolicy.normalizeScale(totalMarks),
                            percentage,
                            row.official()
                    );
                })
                .toList();
    }

    // ==================== Helpers ====================

    private ScoreCalculationPolicy.FinalScoreSummary computeScoreSummary(
            AttemptHeaderRow attempt,
            List<AttemptQuestionAnswerRow> qaRows) {
        BigDecimal autoMax = BigDecimal.ZERO;
        BigDecimal autoScoreSumFromRows = BigDecimal.ZERO;
        boolean hasObjectiveAnswersWithScores = false;
        List<ScoreCalculationPolicy.EssayScoreSlot> essaySlots = new ArrayList<>();

        for (AttemptQuestionAnswerRow row : qaRows) {
            if (ScoreCalculationPolicy.QUESTION_TYPE_ESSAY.equals(row.type())) {
                essaySlots.add(new ScoreCalculationPolicy.EssayScoreSlot(
                        row.examQuestionId(),
                        row.marks(),
                        row.score()
                ));
            } else {
                autoMax = autoMax.add(row.marks());
                if (row.score() != null) {
                    autoScoreSumFromRows = autoScoreSumFromRows.add(row.score());
                    hasObjectiveAnswersWithScores = true;
                }
            }
        }

        BigDecimal effectiveAutoScore = attempt.autoScore() != null
                ? attempt.autoScore()
                : (hasObjectiveAnswersWithScores ? autoScoreSumFromRows : BigDecimal.ZERO);

        return ScoreCalculationPolicy.aggregateAttemptScores(effectiveAutoScore, autoMax, essaySlots);
    }

    private AuthenticatedUser requireAuthenticatedActor() {
        return teacherScope.currentAuthenticatedUser()
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
    }

    private void publishEssayGradedAudit(
            AttemptHeaderRow attempt,
            Long examQuestionId,
            BigDecimal awardedScore,
            BigDecimal questionMaxMarks,
            boolean hasFeedback,
            ScoreCalculationPolicy.FinalScoreSummary summary,
            long newVersion) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("teacherId", attempt.teacherId().toString());
        meta.put("examId", attempt.examId().toString());
        meta.put("courseId", attempt.courseId().toString());
        meta.put("studentId", attempt.studentId().toString());
        meta.put("examQuestionId", examQuestionId);
        meta.put("awardedScore", awardedScore);
        meta.put("questionMaxMarks", ScoreCalculationPolicy.normalizeScale(questionMaxMarks));
        meta.put("hasFeedback", hasFeedback);
        meta.put("attemptStatus", summary.targetStatus());
        meta.put("pendingEssayCount", summary.pendingEssayCount());
        meta.put("scoreVersion", newVersion);

        auditTrailPublisher.publish(
                "ESSAY_ANSWER_GRADED",
                "EXAM_ATTEMPT",
                attempt.attemptId().toString(),
                meta
        );
    }

    private void publishGradingCompletedAuditAndEvent(
            AttemptHeaderRow attempt,
            ScoreCalculationPolicy.FinalScoreSummary summary,
            long newVersion,
            UUID gradedBy,
            Instant completedAt) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("teacherId", attempt.teacherId().toString());
        meta.put("examId", attempt.examId().toString());
        meta.put("courseId", attempt.courseId().toString());
        meta.put("studentId", attempt.studentId().toString());
        meta.put("autoScore", summary.autoScore());
        meta.put("manualScore", summary.manualScore());
        meta.put("finalScore", summary.finalScore());
        meta.put("maxScore", summary.maxScore());
        meta.put("percentage", summary.percentage());
        meta.put("scoreVersion", newVersion);

        auditTrailPublisher.publish(
                "ATTEMPT_MANUAL_GRADING_COMPLETED",
                "EXAM_ATTEMPT",
                attempt.attemptId().toString(),
                meta
        );

        eventPublisher.publishEvent(new AttemptManualGradingCompletedEvent(
                attempt.attemptId(),
                attempt.examId(),
                attempt.courseId(),
                attempt.teacherId(),
                attempt.studentId(),
                summary.autoScore(),
                summary.manualScore(),
                summary.finalScore(),
                summary.maxScore(),
                summary.percentage(),
                newVersion,
                gradedBy,
                completedAt
        ));
    }

    private record ValidatedBatchItem(
            AttemptQuestionAnswerRow target,
            BigDecimal normalizedScore,
            String normalizedFeedback,
            boolean idempotentReplay
    ) {
    }
}
