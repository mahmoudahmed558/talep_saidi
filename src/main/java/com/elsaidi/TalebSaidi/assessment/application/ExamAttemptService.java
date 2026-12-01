package com.elsaidi.TalebSaidi.assessment.application;

import com.elsaidi.TalebSaidi.assessment.api.StartExamAttemptRequest;
import com.elsaidi.TalebSaidi.assessment.api.StudentExamAttemptSummaryView;
import com.elsaidi.TalebSaidi.assessment.api.StudentExamAttemptView;
import com.elsaidi.TalebSaidi.assessment.api.StudentExamQuestionOptionView;
import com.elsaidi.TalebSaidi.assessment.api.StudentExamQuestionResultView;
import com.elsaidi.TalebSaidi.assessment.api.StudentExamQuestionView;
import com.elsaidi.TalebSaidi.assessment.api.StudentExamResultOptionView;
import com.elsaidi.TalebSaidi.assessment.api.StudentExamResultView;
import com.elsaidi.TalebSaidi.assessment.domain.AttemptAnswer;
import com.elsaidi.TalebSaidi.assessment.domain.Exam;
import com.elsaidi.TalebSaidi.assessment.domain.ExamAttempt;
import com.elsaidi.TalebSaidi.assessment.domain.ExamAttemptStatus;
import com.elsaidi.TalebSaidi.assessment.domain.ExamQuestion;
import com.elsaidi.TalebSaidi.assessment.domain.ExamResultPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.ExamStatus;
import com.elsaidi.TalebSaidi.assessment.domain.ExplanationPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.Question;
import com.elsaidi.TalebSaidi.assessment.infrastructure.AttemptAnswerRepository;
import com.elsaidi.TalebSaidi.assessment.infrastructure.ExamAttemptRepository;
import com.elsaidi.TalebSaidi.assessment.infrastructure.ExamQuestionRepository;
import com.elsaidi.TalebSaidi.assessment.infrastructure.ExamRepository;
import com.elsaidi.TalebSaidi.assessment.infrastructure.QuestionRepository;
import com.elsaidi.TalebSaidi.catalog.application.CourseCatalogGateway;
import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.enrollment.application.EnrollmentAccessPolicy;
import jakarta.persistence.PersistenceException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Application service governing student assessment attempts:
 * <ul>
 *   <li><strong>ASM-008:</strong> Idempotent attempt start with single-active-attempt concurrency guard (BR-08, DB-010)
 *       backed by PostgreSQL partial unique indexes ({@code ux_attempt_one_active}, {@code ux_attempt_idempotency_key})
 *       and clean {@code REQUIRES_NEW} race recovery.</li>
 *   <li><strong>ASM-009:</strong> Strictly server-side UTC timing ({@code deadline_at = min(started_at + duration, ends_at)}),
 *       complete immunity to client-supplied clocks, and a configurable 5-second network grace policy (DB-010).</li>
 * </ul>
 */
@Slf4j
@Service
public class ExamAttemptService {

    public static final String CANONICAL_TIMEZONE = "UTC";
    private static final int TRANSACTION_TIMEOUT_SECONDS = 10;
    private static final String POSTGRES_UNIQUE_VIOLATION_SQLSTATE = "23505";

    private final ExamRepository examRepository;
    private final ExamQuestionRepository examQuestionRepository;
    private final ExamAttemptRepository examAttemptRepository;
    private final AttemptAnswerRepository attemptAnswerRepository;
    private final QuestionRepository questionRepository;
    private final CourseCatalogGateway courseCatalogGateway;
    private final EnrollmentAccessPolicy enrollmentAccessPolicy;
    private final AuditTrailPublisher auditTrailPublisher;
    private final AppProperties appProperties;
    private final com.elsaidi.TalebSaidi.media.application.MediaImageStorageService mediaImageStorageService;
    private final TransactionTemplate requiresNewWriteTx;
    private final TransactionTemplate requiresNewReadTx;

    private volatile Clock clock = Clock.systemUTC();

    @org.springframework.beans.factory.annotation.Autowired
    public ExamAttemptService(
            ExamRepository examRepository,
            ExamQuestionRepository examQuestionRepository,
            ExamAttemptRepository examAttemptRepository,
            AttemptAnswerRepository attemptAnswerRepository,
            QuestionRepository questionRepository,
            CourseCatalogGateway courseCatalogGateway,
            EnrollmentAccessPolicy enrollmentAccessPolicy,
            AuditTrailPublisher auditTrailPublisher,
            AppProperties appProperties,
            com.elsaidi.TalebSaidi.media.application.MediaImageStorageService mediaImageStorageService,
            PlatformTransactionManager transactionManager) {
        this.examRepository = examRepository;
        this.examQuestionRepository = examQuestionRepository;
        this.examAttemptRepository = examAttemptRepository;
        this.attemptAnswerRepository = attemptAnswerRepository;
        this.questionRepository = questionRepository;
        this.courseCatalogGateway = courseCatalogGateway;
        this.enrollmentAccessPolicy = enrollmentAccessPolicy;
        this.auditTrailPublisher = auditTrailPublisher;
        this.appProperties = appProperties;
        this.mediaImageStorageService = mediaImageStorageService;

        this.requiresNewWriteTx = new TransactionTemplate(transactionManager);
        this.requiresNewWriteTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.requiresNewWriteTx.setTimeout(TRANSACTION_TIMEOUT_SECONDS);

        this.requiresNewReadTx = new TransactionTemplate(transactionManager);
        this.requiresNewReadTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.requiresNewReadTx.setReadOnly(true);
        this.requiresNewReadTx.setTimeout(TRANSACTION_TIMEOUT_SECONDS);
    }

    public ExamAttemptService(
            ExamRepository examRepository,
            ExamQuestionRepository examQuestionRepository,
            ExamAttemptRepository examAttemptRepository,
            AttemptAnswerRepository attemptAnswerRepository,
            QuestionRepository questionRepository,
            CourseCatalogGateway courseCatalogGateway,
            EnrollmentAccessPolicy enrollmentAccessPolicy,
            AuditTrailPublisher auditTrailPublisher,
            AppProperties appProperties,
            PlatformTransactionManager transactionManager) {
        this(examRepository, examQuestionRepository, examAttemptRepository, attemptAnswerRepository,
                questionRepository, courseCatalogGateway, enrollmentAccessPolicy, auditTrailPublisher,
                appProperties, new com.elsaidi.TalebSaidi.media.application.MediaImageStorageService() {
                    @Override public StoredImageInfo storePublicImage(PublicImageCategory c, UUID o, byte[] b, String ct) { throw new UnsupportedOperationException(); }
                    @Override public StoredImageInfo storeRestrictedQuestionImage(UUID t, byte[] b, String ct) { throw new UnsupportedOperationException(); }
                    @Override public LoadedImageBinary loadPublicImage(String c, UUID o, String f) { throw new UnsupportedOperationException(); }
                    @Override public LoadedImageBinary loadRestrictedQuestionImage(UUID t, String f, long e, String s, Instant n) { throw new UnsupportedOperationException(); }
                    @Override public String resolveImageUrl(String storageKey) { return storageKey; }
                    @Override public void deleteByKeyIfExists(String storageKey) {}
                }, transactionManager);
    }

    /**
     * Overrides the UTC clock for deterministic unit/integration timing tests (ASM-009).
     */
    public void setClock(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    public Clock getClock() {
        return this.clock;
    }

    /**
     * Starts a student attempt idempotently and safely under high concurrency (ASM-008, ASM-009, BR-06, BR-08, DB-010).
     *
     * <p>Intentionally NOT annotated with {@code @Transactional} at the outer boundary so that any
     * PostgreSQL {@code 23505} unique-constraint race rolls back cleanly inside {@code requiresNewWriteTx}
     * and can be deterministically resolved in a fresh {@code requiresNewReadTx}.</p>
     */
    public StudentExamAttemptView startAttempt(
            UUID courseId,
            UUID assessmentId,
            String headerIdempotencyKey,
            StartExamAttemptRequest request,
            AuthenticatedUser caller) {
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(assessmentId, "assessmentId must not be null");
        if (caller == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "Authentication required to start an assessment attempt");
        }

        String normalizedKey = resolveIdempotencyKey(headerIdempotencyKey, request);
        Instant serverNow = clock.instant().truncatedTo(ChronoUnit.MICROS);

        StartOutcome outcome;
        try {
            outcome = requiresNewWriteTx.execute(status ->
                    createOrReplayInTransaction(courseId, assessmentId, caller.userId(), normalizedKey, serverNow));
        } catch (DataIntegrityViolationException ex) {
            log.warn("ASSESSMENT_EVENT=ATTEMPT_START_RACE_RECOVERING examId={} studentId={} hasIdempotencyKey={}",
                    assessmentId, caller.userId(), normalizedKey != null);
            outcome = resolveStartRaceInFreshReadTx(courseId, assessmentId, caller.userId(), normalizedKey);
        } catch (PersistenceException ex) {
            if (isUniqueConstraintViolation(ex)) {
                log.warn("ASSESSMENT_EVENT=ATTEMPT_START_RACE_RECOVERING examId={} studentId={} hasIdempotencyKey={}",
                        assessmentId, caller.userId(), normalizedKey != null);
                outcome = resolveStartRaceInFreshReadTx(courseId, assessmentId, caller.userId(), normalizedKey);
            } else {
                throw ex;
            }
        }

        if (outcome == null) {
            throw new BusinessException(ErrorCode.INTERNAL_SERVER_ERROR, "Unexpected null attempt start outcome");
        }

        return toStudentAttemptView(outcome.attempt(), outcome.exam(), outcome.questions(), outcome.idempotentReplay(), serverNow);
    }

    /**
     * Retrieves a student's own attempt with live server-computed UTC remaining time and frozen questions.
     * Enforces active course enrollment (fail-closed if revoked mid-exam) and strict attempt ownership.
     */
    @Transactional(readOnly = true)
    public StudentExamAttemptView getAttempt(
            UUID courseId,
            UUID assessmentId,
            UUID attemptId,
            AuthenticatedUser caller) {
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(assessmentId, "assessmentId must not be null");
        Objects.requireNonNull(attemptId, "attemptId must not be null");
        if (caller == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "Authentication required");
        }

        Exam exam = requireAuthorizedPublishedExam(courseId, assessmentId, caller.userId());
        ExamAttempt attempt = examAttemptRepository.findByIdAndExamIdAndStudentId(attemptId, assessmentId, caller.userId())
                .orElseThrow(() -> new BusinessException(ErrorCode.ATTEMPT_NOT_FOUND, "Exam attempt not found"));

        List<ExamQuestion> questions = examQuestionRepository.findAllByExamIdOrderBySortOrderAsc(assessmentId);
        return toStudentAttemptView(attempt, exam, questions, false, clock.instant());
    }

    /**
     * Lists all attempts belonging to the authenticated student for a published assessment.
     */
    @Transactional(readOnly = true)
    public List<StudentExamAttemptSummaryView> listStudentAttempts(
            UUID courseId,
            UUID assessmentId,
            AuthenticatedUser caller) {
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(assessmentId, "assessmentId must not be null");
        if (caller == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "Authentication required");
        }

        Exam exam = requireAuthorizedPublishedExam(courseId, assessmentId, caller.userId());
        Instant serverNow = clock.instant();
        Duration grace = configuredGracePeriod();
        int graceSec = (int) grace.getSeconds();

        return examAttemptRepository.findAllByExamIdAndStudentIdOrderByAttemptNoDesc(assessmentId, caller.userId())
                .stream()
                .map(attempt -> {
                    boolean submitted = !attempt.getStatus().isActive();
                    BigDecimal visibleScore = exam.canShowScoreToStudent(submitted, serverNow)
                            ? attempt.getFinalScore()
                            : null;
                    return new StudentExamAttemptSummaryView(
                            attempt.getId(),
                            attempt.getExamId(),
                            attempt.getAttemptNo(),
                            attempt.getStatus(),
                            attempt.getSubmitReason(),
                            attempt.getStartedAt(),
                            attempt.getDeadlineAt(),
                            attempt.effectiveDeadlineWithGrace(grace),
                            graceSec,
                            attempt.getLastSeenAt(),
                            attempt.getSubmittedAt(),
                            serverNow,
                            attempt.remainingSeconds(serverNow),
                            attempt.isInGraceWindow(serverNow, grace),
                            attempt.isExpired(serverNow, grace),
                            CANONICAL_TIMEZONE,
                            visibleScore
                    );
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public StudentExamResultView getStudentAttemptResult(
            UUID courseId,
            UUID assessmentId,
            UUID attemptId,
            AuthenticatedUser caller) {
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(assessmentId, "assessmentId must not be null");
        Objects.requireNonNull(attemptId, "attemptId must not be null");
        Objects.requireNonNull(caller, "caller must not be null");

        UUID studentId = caller.userId();
        enrollmentAccessPolicy.assertCanAccessCourse(studentId, courseId);

        Exam exam = examRepository.findById(assessmentId)
                .filter(e -> e.getCourseId().equals(courseId))
                .filter(e -> e.getStatus() == ExamStatus.PUBLISHED || e.getStatus() == ExamStatus.ARCHIVED)
                .orElseThrow(() -> new BusinessException(ErrorCode.ASSESSMENT_NOT_FOUND, "Assessment not found"));

        ExamAttempt attempt = examAttemptRepository.findByIdAndExamIdAndStudentId(attemptId, assessmentId, studentId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ATTEMPT_NOT_FOUND, "Attempt not found"));

        if (attempt.getStatus().isActive()) {
            throw new BusinessException(
                    ErrorCode.ASSESSMENT_STATE_INVALID,
                    "Attempt is still in progress and has not been submitted yet");
        }

        Instant serverNow = clock.instant().truncatedTo(ChronoUnit.MICROS);
        boolean attemptSubmitted = true;
        boolean canShowScore = exam.canShowScoreToStudent(attemptSubmitted, serverNow);
        boolean resultsReleased = exam.getResultsReleasedAt() != null;

        if (!canShowScore) {
            String waitingMessage = buildResultWaitingMessage(exam);
            return new StudentExamResultView(
                    attempt.getId(),
                    exam.getId(),
                    exam.getCourseId(),
                    studentId,
                    exam.getKind(),
                    exam.getTitle(),
                    attempt.getAttemptNo(),
                    attempt.getStatus(),
                    attempt.getSubmitReason(),
                    attempt.getStartedAt(),
                    attempt.getSubmittedAt(),
                    serverNow,
                    CANONICAL_TIMEZONE,
                    exam.getResultPolicy(),
                    exam.getAnswerRevealPolicy(),
                    exam.getScoreAggregationPolicy(),
                    resultsReleased,
                    false,
                    false,
                    null,
                    null,
                    null,
                    exam.getTotalMarks(),
                    waitingMessage,
                    List.of()
            );
        }

        int finalizedAttemptsCount = examAttemptRepository.countByExamIdAndStudentIdAndStatusIn(
                assessmentId,
                studentId,
                List.of(ExamAttemptStatus.PENDING_MANUAL, ExamAttemptStatus.GRADED));
        boolean canShowSolutions = exam.canShowSolutionsToStudent(attemptSubmitted, finalizedAttemptsCount, serverNow);

        List<ExamQuestion> frozenQuestions = examQuestionRepository.findAllByExamIdOrderBySortOrderAsc(assessmentId);
        List<AttemptAnswer> answers = attemptAnswerRepository.findAllByAttemptIdOrderByIdAsc(attemptId);
        Map<Long, AttemptAnswer> answerMap = answers.stream()
                .collect(Collectors.toMap(AttemptAnswer::getExamQuestionId, Function.identity(), (a, b) -> a, LinkedHashMap::new));

        List<UUID> sourceQIds = frozenQuestions.stream()
                .map(ExamQuestion::getSourceQuestionId)
                .filter(Objects::nonNull)
                .toList();
        Map<UUID, Question> sourceQuestions = sourceQIds.isEmpty() ? Map.of()
                : questionRepository.findAllById(sourceQIds).stream()
                        .collect(Collectors.toMap(Question::getId, Function.identity(), (a, b) -> a));

        List<StudentExamQuestionResultView> questionViews = new ArrayList<>(frozenQuestions.size());
        for (ExamQuestion q : frozenQuestions) {
            AttemptAnswer ans = answerMap.get(q.getId());
            List<StudentExamResultOptionView> optionViews = q.getOptions().stream()
                    .map(o -> new StudentExamResultOptionView(
                            o.getId(),
                            o.getText(),
                            canShowSolutions ? o.isCorrect() : null,
                            o.getSortOrder()))
                    .toList();

            List<Long> selectedIds = ans != null ? ans.getSelectedOptionIdList() : List.of();
            String ansText = ans != null ? ans.getAnswerText() : null;
            String ansImage = ans != null ? ans.getAnswerImageKey() : null;
            Boolean isCorrect = canShowSolutions && ans != null ? ans.getCorrect() : null;
            BigDecimal awardedScore = canShowSolutions && ans != null ? ans.getScore() : null;
            String feedback = ans != null ? ans.getFeedback() : null;

            String visibleExplanation = null;
            if (canShowSolutions) {
                Question sourceQ = q.getSourceQuestionId() != null ? sourceQuestions.get(q.getSourceQuestionId()) : null;
                ExplanationPolicy explPolicy = sourceQ != null ? sourceQ.getExplanationPolicy() : ExplanationPolicy.AFTER_RESULTS_RELEASE;
                boolean showExplanation = explPolicy.isVisibleToStudent(
                        true,
                        resultsReleased || exam.getResultPolicy() == ExamResultPolicy.IMMEDIATE || (exam.getEndsAt() != null && !serverNow.isBefore(exam.getEndsAt())));
                visibleExplanation = showExplanation ? q.getExplanation() : null;
            }

            questionViews.add(new StudentExamQuestionResultView(
                    q.getId(),
                    q.getType(),
                    q.getText(),
                    mediaImageStorageService.resolveImageUrl(q.getImageKey()),
                    q.getMarks(),
                    awardedScore,
                    isCorrect,
                    selectedIds,
                    ansText,
                    ansImage,
                    optionViews,
                    visibleExplanation,
                    feedback
            ));
        }

        String resultMessage;
        if (attempt.getStatus() == ExamAttemptStatus.PENDING_MANUAL) {
            resultMessage = "Objective questions auto-graded; manual grading of essay questions is pending";
        } else if (!canShowSolutions) {
            resultMessage = buildSolutionsHiddenMessage(exam);
        } else {
            resultMessage = "Assessment results and solution keys are available";
        }

        return new StudentExamResultView(
                attempt.getId(),
                exam.getId(),
                exam.getCourseId(),
                studentId,
                exam.getKind(),
                exam.getTitle(),
                attempt.getAttemptNo(),
                attempt.getStatus(),
                attempt.getSubmitReason(),
                attempt.getStartedAt(),
                attempt.getSubmittedAt(),
                serverNow,
                CANONICAL_TIMEZONE,
                exam.getResultPolicy(),
                exam.getAnswerRevealPolicy(),
                exam.getScoreAggregationPolicy(),
                resultsReleased,
                true,
                canShowSolutions,
                attempt.getAutoScore(),
                attempt.getManualScore(),
                attempt.getFinalScore(),
                exam.getTotalMarks(),
                resultMessage,
                questionViews
        );
    }

    private String buildSolutionsHiddenMessage(Exam exam) {
        if (exam.getAnswerRevealPolicy() == null) {
            return "Score recorded; solution keys and explanations unlock after all allowed attempts are completed or the assessment window closes";
        }
        return switch (exam.getAnswerRevealPolicy()) {
            case NEVER -> "Score recorded; solution keys and explanations are not disclosed for this assessment";
            case AFTER_RELEASE -> "Score recorded; solution keys and explanations will unlock after the instructor releases results";
            case AFTER_CLOSE -> "Score recorded; solution keys and explanations will unlock after the assessment window closes";
            case AFTER_ALL_ATTEMPTS -> "Score recorded; solution keys and explanations unlock after all allowed attempts are completed or the assessment window closes";
            case AFTER_EACH_ATTEMPT -> "Assessment results and solution keys are available";
        };
    }

    private String buildResultWaitingMessage(Exam exam) {
        if (exam.getResultPolicy() == ExamResultPolicy.AFTER_CLOSE) {
            return "Assessment results and solution keys will be available after the assessment window closes at " + exam.getEndsAt();
        } else if (exam.getResultPolicy() == ExamResultPolicy.MANUAL) {
            return "Assessment results are under review and have not been released by the instructor yet";
        }
        return "Assessment results are not currently available";
    }

    // ==================== Internal Transactional Helpers ====================

    private StartOutcome createOrReplayInTransaction(
            UUID courseId,
            UUID assessmentId,
            UUID studentId,
            String idempotencyKey,
            Instant serverNow) {
        Exam exam = requireAuthorizedPublishedExam(courseId, assessmentId, studentId);

        // 1. True idempotency-key replay: same (examId, studentId, idempotencyKey) always returns the exact same attempt
        if (idempotencyKey != null) {
            Optional<ExamAttempt> existingByKey = examAttemptRepository
                    .findByExamIdAndStudentIdAndIdempotencyKey(assessmentId, studentId, idempotencyKey);
            if (existingByKey.isPresent()) {
                List<ExamQuestion> questions = examQuestionRepository.findAllByExamIdOrderBySortOrderAsc(assessmentId);
                return new StartOutcome(existingByKey.get(), exam, questions, true);
            }
        }

        // 2. Single active IN_PROGRESS attempt guard (BR-08)
        Optional<ExamAttempt> activeAttemptOpt = examAttemptRepository
                .findByExamIdAndStudentIdAndStatus(assessmentId, studentId, ExamAttemptStatus.IN_PROGRESS);
        if (activeAttemptOpt.isPresent()) {
            ExamAttempt active = activeAttemptOpt.get();
            if (idempotencyKey == null) {
                // Double-click / network retry without an explicit key safely returns the single active attempt
                List<ExamQuestion> questions = examQuestionRepository.findAllByExamIdOrderBySortOrderAsc(assessmentId);
                return new StartOutcome(active, exam, questions, true);
            }
            // Different explicit idempotency key while an attempt is already IN_PROGRESS -> reject (BR-08)
            throw new BusinessException(
                    ErrorCode.ATTEMPT_ALREADY_IN_PROGRESS,
                    "An active IN_PROGRESS attempt already exists for this assessment (attempt #" + active.getAttemptNo() + ")");
        }

        // 3. Enforce server-side window (ASM-007, BR-06) and compute deadline_at = min(started_at + duration, ends_at) (ASM-009)
        Instant deadlineAt = exam.calculateAttemptDeadline(serverNow, configuredUntimedHomeworkDuration());

        // 4. Enforce maxAttempts limit (with READ COMMITTED race re-check against concurrent commit of same key / active attempt)
        int existingCount = examAttemptRepository.countByExamIdAndStudentId(assessmentId, studentId);
        if (existingCount >= exam.getMaxAttempts()) {
            if (idempotencyKey != null) {
                Optional<ExamAttempt> racedByKey = examAttemptRepository
                        .findByExamIdAndStudentIdAndIdempotencyKey(assessmentId, studentId, idempotencyKey);
                if (racedByKey.isPresent()) {
                    List<ExamQuestion> questions = examQuestionRepository.findAllByExamIdOrderBySortOrderAsc(assessmentId);
                    return new StartOutcome(racedByKey.get(), exam, questions, true);
                }
            }
            Optional<ExamAttempt> racedActive = examAttemptRepository
                    .findByExamIdAndStudentIdAndStatus(assessmentId, studentId, ExamAttemptStatus.IN_PROGRESS);
            if (racedActive.isPresent()) {
                ExamAttempt active = racedActive.get();
                if (idempotencyKey == null) {
                    List<ExamQuestion> questions = examQuestionRepository.findAllByExamIdOrderBySortOrderAsc(assessmentId);
                    return new StartOutcome(active, exam, questions, true);
                }
                throw new BusinessException(
                        ErrorCode.ATTEMPT_ALREADY_IN_PROGRESS,
                        "An active IN_PROGRESS attempt already exists for this assessment (attempt #" + active.getAttemptNo() + ")");
            }
            throw new BusinessException(
                    ErrorCode.MAX_ATTEMPTS_EXCEEDED,
                    "Maximum allowed attempts (" + exam.getMaxAttempts() + ") reached for this assessment");
        }

        // 5. Load frozen snapshot questions (ASM-006)
        List<ExamQuestion> questions = examQuestionRepository.findAllByExamIdOrderBySortOrderAsc(assessmentId);
        if (questions.isEmpty()) {
            throw new BusinessException(
                    ErrorCode.ASSESSMENT_CONFIG_INVALID,
                    "Published assessment has no questions");
        }

        // 6. Insert atomically — protected by ux_attempt_one_active, ux_attempt_idempotency_key, and ux_attempt_no
        int nextAttemptNo = examAttemptRepository.findMaxAttemptNo(assessmentId, studentId) + 1;
        ExamAttempt newAttempt = ExamAttempt.startNew(
                assessmentId,
                studentId,
                nextAttemptNo,
                serverNow,
                deadlineAt,
                idempotencyKey);
        ExamAttempt saved = examAttemptRepository.saveAndFlush(newAttempt);

        publishAttemptStartedAudit(exam, saved);
        log.info("ASSESSMENT_EVENT=EXAM_ATTEMPT_STARTED attemptId={} examId={} studentId={} attemptNo={} startedAt={} deadlineAt={} graceSec={}",
                saved.getId(), exam.getId(), studentId, saved.getAttemptNo(),
                saved.getStartedAt(), saved.getDeadlineAt(), configuredGracePeriod().getSeconds());

        return new StartOutcome(saved, exam, questions, false);
    }

    private StartOutcome resolveStartRaceInFreshReadTx(
            UUID courseId,
            UUID assessmentId,
            UUID studentId,
            String idempotencyKey) {
        return requiresNewReadTx.execute(status -> {
            Exam exam = requireAuthorizedPublishedExam(courseId, assessmentId, studentId);
            List<ExamQuestion> questions = examQuestionRepository.findAllByExamIdOrderBySortOrderAsc(assessmentId);

            if (idempotencyKey != null) {
                Optional<ExamAttempt> byKey = examAttemptRepository
                        .findByExamIdAndStudentIdAndIdempotencyKey(assessmentId, studentId, idempotencyKey);
                if (byKey.isPresent()) {
                    return new StartOutcome(byKey.get(), exam, questions, true);
                }
            }

            Optional<ExamAttempt> activeOpt = examAttemptRepository
                    .findByExamIdAndStudentIdAndStatus(assessmentId, studentId, ExamAttemptStatus.IN_PROGRESS);
            if (activeOpt.isPresent()) {
                ExamAttempt active = activeOpt.get();
                if (idempotencyKey == null || Objects.equals(idempotencyKey, active.getIdempotencyKey())) {
                    return new StartOutcome(active, exam, questions, true);
                }
                throw new BusinessException(
                        ErrorCode.ATTEMPT_ALREADY_IN_PROGRESS,
                        "An active IN_PROGRESS attempt already exists for this assessment (attempt #" + active.getAttemptNo() + ")");
            }

            int count = examAttemptRepository.countByExamIdAndStudentId(assessmentId, studentId);
            if (count >= exam.getMaxAttempts()) {
                throw new BusinessException(
                        ErrorCode.MAX_ATTEMPTS_EXCEEDED,
                        "Maximum allowed attempts (" + exam.getMaxAttempts() + ") reached for this assessment");
            }
            throw new BusinessException(
                    ErrorCode.CONCURRENCY_CONFLICT,
                    "Concurrent attempt start conflict detected. Please retry");
        });
    }

    private Exam requireAuthorizedPublishedExam(UUID courseId, UUID assessmentId, UUID studentId) {
        if (!courseCatalogGateway.isCoursePubliclyPublished(courseId)) {
            throw new BusinessException(ErrorCode.COURSE_NOT_FOUND, "Course not found");
        }
        enrollmentAccessPolicy.assertCanAccessCourse(studentId, courseId);

        Exam exam = examRepository.findByIdAndCourseIdAndStatus(assessmentId, courseId, ExamStatus.PUBLISHED)
                .orElseThrow(() -> new BusinessException(ErrorCode.ASSESSMENT_NOT_FOUND, "Assessment not found"));

        if (exam.getLessonId() != null
                && courseCatalogGateway.findPublishedLessonSummary(courseId, exam.getLessonId()).isEmpty()) {
            throw new BusinessException(ErrorCode.ASSESSMENT_NOT_FOUND, "Assessment not found");
        }
        return exam;
    }

    private static String resolveIdempotencyKey(String headerKey, StartExamAttemptRequest request) {
        String normalizedHeader = ExamAttempt.normalizeIdempotencyKey(headerKey);
        String normalizedBody = request != null ? ExamAttempt.normalizeIdempotencyKey(request.idempotencyKey()) : null;
        if (normalizedHeader != null && normalizedBody != null && !normalizedHeader.equals(normalizedBody)) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "Conflicting Idempotency-Key values between header and request body");
        }
        return normalizedHeader != null ? normalizedHeader : normalizedBody;
    }

    private Duration configuredGracePeriod() {
        int seconds = Math.max(0, appProperties.getAssessment().getDeadlineGraceSeconds());
        return Duration.ofSeconds(seconds);
    }

    private Duration configuredUntimedHomeworkDuration() {
        int hours = Math.max(1, appProperties.getAssessment().getDefaultUntimedHomeworkHours());
        return Duration.ofHours(hours);
    }

    private StudentExamAttemptView toStudentAttemptView(
            ExamAttempt attempt,
            Exam exam,
            List<ExamQuestion> snapshotQuestions,
            boolean idempotentReplay,
            Instant serverNow) {
        Duration grace = configuredGracePeriod();
        int graceSec = (int) grace.getSeconds();
        int disconnectTimeoutSec = Math.max(1, appProperties.getAssessment().getDisconnectTimeoutSeconds());

        List<ExamQuestion> orderedQuestions = new ArrayList<>(snapshotQuestions);
        if (exam.isShuffleQuestions() && orderedQuestions.size() > 1) {
            long seed = attempt.getId().getMostSignificantBits() ^ attempt.getId().getLeastSignificantBits();
            Collections.shuffle(orderedQuestions, new Random(seed));
        }

        List<StudentExamQuestionView> studentQuestions = orderedQuestions.stream()
                .map(q -> {
                    List<StudentExamQuestionOptionView> opts = q.getOptions() != null
                            ? new ArrayList<>(q.getOptions().stream()
                                    .map(opt -> new StudentExamQuestionOptionView(opt.getId(), opt.getText(), opt.getSortOrder()))
                                    .toList())
                            : List.of();
                    if (exam.isShuffleOptions() && opts.size() > 1) {
                        long optSeed = attempt.getId().getMostSignificantBits() ^ attempt.getId().getLeastSignificantBits() ^ q.getId();
                        Collections.shuffle(opts, new Random(optSeed));
                    }
                    return new StudentExamQuestionView(
                            q.getId(),
                            q.getExamId(),
                            q.getType(),
                            q.getText(),
                            mediaImageStorageService.resolveImageUrl(q.getImageKey()),
                            q.getMarks(),
                            q.getSortOrder(),
                            opts
                    );
                })
                .toList();

        return new StudentExamAttemptView(
                attempt.getId(),
                attempt.getExamId(),
                exam.getCourseId(),
                attempt.getStudentId(),
                exam.getKind(),
                exam.getTitle(),
                attempt.getAttemptNo(),
                exam.getMaxAttempts(),
                attempt.getStatus(),
                idempotentReplay,
                attempt.getStartedAt(),
                attempt.getDeadlineAt(),
                attempt.effectiveDeadlineWithGrace(grace),
                graceSec,
                disconnectTimeoutSec,
                attempt.getLastSeenAt(),
                attempt.getSubmittedAt(),
                serverNow,
                attempt.remainingSeconds(serverNow),
                attempt.isInGraceWindow(serverNow, grace),
                attempt.isExpired(serverNow, grace),
                CANONICAL_TIMEZONE,
                exam.getTotalMarks(),
                attempt.getAnswersDraftView(),
                studentQuestions
        );
    }

    private void publishAttemptStartedAudit(Exam exam, ExamAttempt attempt) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("teacherId", exam.getTeacherId().toString());
        meta.put("courseId", exam.getCourseId().toString());
        meta.put("examId", exam.getId().toString());
        meta.put("attemptId", attempt.getId().toString());
        meta.put("attemptNo", attempt.getAttemptNo());
        meta.put("startedAt", attempt.getStartedAt().toString());
        meta.put("deadlineAt", attempt.getDeadlineAt().toString());
        meta.put("graceSeconds", configuredGracePeriod().getSeconds());
        meta.put("timezone", CANONICAL_TIMEZONE);
        auditTrailPublisher.publish("EXAM_ATTEMPT_STARTED", "EXAM_ATTEMPT", attempt.getId().toString(), meta);
    }

    private static boolean isUniqueConstraintViolation(Throwable throwable) {
        Throwable cursor = throwable;
        while (cursor != null) {
            if (cursor instanceof SQLException sqlEx
                    && POSTGRES_UNIQUE_VIOLATION_SQLSTATE.equals(sqlEx.getSQLState())) {
                return true;
            }
            cursor = cursor.getCause();
        }
        return false;
    }

    private record StartOutcome(
            ExamAttempt attempt,
            Exam exam,
            List<ExamQuestion> questions,
            boolean idempotentReplay
    ) {}
}
