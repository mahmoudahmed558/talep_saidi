package com.elsaidi.TalebSaidi.assessment.application;

import com.elsaidi.TalebSaidi.assessment.api.AutosaveAnswerItem;
import com.elsaidi.TalebSaidi.assessment.api.AutosaveAnswersRequest;
import com.elsaidi.TalebSaidi.assessment.api.AutosaveAnswersResponse;
import com.elsaidi.TalebSaidi.assessment.api.SubmitExamAttemptRequest;
import com.elsaidi.TalebSaidi.assessment.api.SubmitExamAttemptView;
import com.elsaidi.TalebSaidi.assessment.api.SubmittedAnswerView;
import com.elsaidi.TalebSaidi.assessment.domain.AttemptAnswer;
import com.elsaidi.TalebSaidi.assessment.domain.AttemptDraftCodec;
import com.elsaidi.TalebSaidi.assessment.domain.AutoGradingEngine;
import com.elsaidi.TalebSaidi.assessment.domain.Exam;
import com.elsaidi.TalebSaidi.assessment.domain.ExamAttemptStatus;
import com.elsaidi.TalebSaidi.assessment.domain.ExamAttemptSubmitReason;
import com.elsaidi.TalebSaidi.assessment.domain.ExamKind;
import com.elsaidi.TalebSaidi.assessment.domain.ExamQuestion;
import com.elsaidi.TalebSaidi.assessment.domain.ExamStatus;
import com.elsaidi.TalebSaidi.assessment.domain.ExamAttemptSubmittedEvent;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionType;
import com.elsaidi.TalebSaidi.assessment.infrastructure.AttemptAnswerRepository;
import com.elsaidi.TalebSaidi.assessment.infrastructure.ExamQuestionRepository;
import com.elsaidi.TalebSaidi.assessment.infrastructure.ExamRepository;
import com.elsaidi.TalebSaidi.catalog.application.CourseCatalogGateway;
import com.elsaidi.TalebSaidi.common.audit.AuditTrailPublisher;
import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.enrollment.application.EnrollmentAccessPolicy;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Array;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.sql.Types;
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
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Application service implementing:
 * <ul>
 *   <li><strong>ASM-010 (Conditional Atomic Autosave & Heartbeat):</strong> PostgreSQL JSONB patch merge
 *       ({@code answers_draft || CAST(? AS jsonb)}) guarded by {@code status = 'IN_PROGRESS'} and
 *       {@code serverNow <= deadline_at + 5s} (DB-010 Pattern 2), monotonic {@code clientSeq} out-of-order
 *       protection, and D-014 60-second disconnect auto-submission on scheduled exams.</li>
 *   <li><strong>ASM-012 (Atomic Submission & Auto-Submit Batch Processor):</strong> Conditional state update
 *       capturing the latest saved answers (including optional {@code finalAnswers}) into {@code attempt_answers}
 *       with {@code ON CONFLICT DO NOTHING}, idempotent repeat-submit semantics, and {@code FOR UPDATE OF a SKIP LOCKED}
 *       expired-attempt batch processing (DB-010 Pattern 3).</li>
 * </ul>
 */
@Slf4j
@Service
public class ExamAttemptSubmissionService {

    public static final String CANONICAL_TIMEZONE = "UTC";
    private static final int TRANSACTION_TIMEOUT_SECONDS = 10;
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final TypeReference<LinkedHashMap<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final ExamRepository examRepository;
    private final ExamQuestionRepository examQuestionRepository;
    private final AttemptAnswerRepository attemptAnswerRepository;
    private final CourseCatalogGateway courseCatalogGateway;
    private final EnrollmentAccessPolicy enrollmentAccessPolicy;
    private final AuditTrailPublisher auditTrailPublisher;
    private final ApplicationEventPublisher eventPublisher;
    private final AppProperties appProperties;
    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate requiresNewWriteTx;

    private volatile Clock clock = Clock.systemUTC();

    public ExamAttemptSubmissionService(
            ExamRepository examRepository,
            ExamQuestionRepository examQuestionRepository,
            AttemptAnswerRepository attemptAnswerRepository,
            CourseCatalogGateway courseCatalogGateway,
            EnrollmentAccessPolicy enrollmentAccessPolicy,
            AuditTrailPublisher auditTrailPublisher,
            ApplicationEventPublisher eventPublisher,
            AppProperties appProperties,
            JdbcTemplate jdbcTemplate,
            PlatformTransactionManager transactionManager) {
        this.examRepository = examRepository;
        this.examQuestionRepository = examQuestionRepository;
        this.attemptAnswerRepository = attemptAnswerRepository;
        this.courseCatalogGateway = courseCatalogGateway;
        this.enrollmentAccessPolicy = enrollmentAccessPolicy;
        this.auditTrailPublisher = auditTrailPublisher;
        this.eventPublisher = eventPublisher;
        this.appProperties = appProperties;
        this.jdbcTemplate = jdbcTemplate;

        this.requiresNewWriteTx = new TransactionTemplate(transactionManager);
        this.requiresNewWriteTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.requiresNewWriteTx.setTimeout(TRANSACTION_TIMEOUT_SECONDS);
    }

    public void setClock(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    public Clock getClock() {
        return this.clock;
    }

    // ==================== ASM-010: Conditional Atomic JSONB Autosave & Heartbeat ====================

    /**
     * Atomically merges answer patches into {@code exam_attempts.answers_draft} (JSONB) and updates {@code last_seen_at}.
     *
     * <p>Rejects writes if the attempt is already finalized ({@code 400 BIZ-006}), past {@code deadline_at + 5s}
     * ({@code 400 BIZ-007}), or exceeded the D-014 60-second disconnect window on a scheduled EXAM
     * (commits {@code DISCONNECT_TIMEOUT} auto-submit first, then rejects with {@code 400 BIZ-008}).</p>
     */
    public AutosaveAnswersResponse autosaveAnswers(
            UUID courseId,
            UUID assessmentId,
            UUID attemptId,
            AutosaveAnswersRequest request,
            AuthenticatedUser caller) {
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(assessmentId, "assessmentId must not be null");
        Objects.requireNonNull(attemptId, "attemptId must not be null");
        if (caller == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "Authentication required to autosave answers");
        }

        Instant serverNow = clock.instant().truncatedTo(ChronoUnit.MICROS);
        List<AttemptDraftCodec.IncomingAnswer> incoming = toIncomingAnswers(request != null ? request.answers() : null);

        AutosaveResult result = requiresNewWriteTx.execute(status ->
                executeAutosaveInTransaction(courseId, assessmentId, attemptId, caller.userId(), incoming, serverNow));

        if (result == null) {
            throw new BusinessException(ErrorCode.INTERNAL_SERVER_ERROR, "Unexpected null autosave result");
        }
        if (result.disconnectTimedOut()) {
            // Auto-submit was already committed cleanly inside requiresNewWriteTx; now block reconnection per D-014
            throw new BusinessException(
                    ErrorCode.EXAM_DISCONNECT_TIMEOUT,
                    "Reconnection window (" + configuredDisconnectTimeoutSeconds() + "s) expired; attempt auto-submitted");
        }
        return result.response();
    }

    private AutosaveResult executeAutosaveInTransaction(
            UUID courseId,
            UUID assessmentId,
            UUID attemptId,
            UUID studentId,
            List<AttemptDraftCodec.IncomingAnswer> incoming,
            Instant serverNow) {
        Exam exam = requireAuthorizedPublishedExam(courseId, assessmentId, studentId);
        List<ExamQuestion> frozenQuestions = examQuestionRepository.findAllByExamIdOrderBySortOrderAsc(assessmentId);
        Map<Long, ExamQuestion> questionMap = frozenQuestions.stream()
                .collect(Collectors.toMap(ExamQuestion::getId, Function.identity(), (a, b) -> a, LinkedHashMap::new));

        AttemptRow locked = lockAttemptForStudent(attemptId, assessmentId, studentId);
        if (locked == null) {
            throw new BusinessException(ErrorCode.ATTEMPT_NOT_FOUND, "Exam attempt not found");
        }

        if (locked.status() != ExamAttemptStatus.IN_PROGRESS) {
            throw new BusinessException(
                    ErrorCode.EXAM_ALREADY_SUBMITTED,
                    "Exam attempt is already submitted with status " + locked.status());
        }

        int graceSec = configuredGraceSeconds();
        Duration grace = Duration.ofSeconds(graceSec);
        Instant effectiveDeadline = locked.deadlineAt().plus(grace);

        // Enforce D-014 (60s disconnect reconnection timeout) on scheduled EXAMs BEFORE accepting new writes
        int disconnectSec = configuredDisconnectTimeoutSeconds();
        if (exam.getKind() == ExamKind.EXAM
                && serverNow.isAfter(locked.lastSeenAt().plusSeconds(disconnectSec))) {
            finalizeLockedAttempt(
                    locked,
                    exam,
                    frozenQuestions,
                    locked.answersDraft(),
                    ExamAttemptSubmitReason.DISCONNECT_TIMEOUT,
                    serverNow,
                    true);
            return new AutosaveResult(null, true);
        }

        if (serverNow.isAfter(effectiveDeadline)) {
            throw new BusinessException(
                    ErrorCode.EXAM_TIME_EXPIRED,
                    "Attempt deadline (including " + graceSec + "s grace) has expired");
        }

        AttemptDraftCodec.DraftMergeResult merge = AttemptDraftCodec.validateAndBuildPatch(
                questionMap,
                locked.answersDraft(),
                incoming,
                serverNow);

        String jsonPatch = writeJson(merge.jsonPatchToApply());
        Timestamp nowTs = Timestamp.from(serverNow);

        // DB-010 Pattern 2: conditional atomic PostgreSQL JSONB merge + deadline+grace guard
        String updateSql = """
                UPDATE exam_attempts
                SET answers_draft = answers_draft || CAST(? AS jsonb),
                    last_seen_at = ?,
                    version = version + 1
                WHERE id = ?
                  AND student_id = ?
                  AND status = 'IN_PROGRESS'
                  AND ? <= deadline_at + make_interval(secs => ?)
                RETURNING version
                """;

        List<Long> versions = jdbcTemplate.query(
                updateSql,
                (rs, rowNum) -> rs.getLong("version"),
                jsonPatch, nowTs, attemptId, studentId, nowTs, graceSec);

        if (versions.isEmpty()) {
            throw new BusinessException(
                    ErrorCode.EXAM_TIME_EXPIRED,
                    "Autosave rejected: attempt is no longer in progress or grace window has expired");
        }

        long newVersion = versions.get(0);
        long remainingSec = serverNow.isBefore(locked.deadlineAt())
                ? Duration.between(serverNow, locked.deadlineAt()).getSeconds()
                : 0L;
        boolean inGraceWindow = serverNow.isAfter(locked.deadlineAt()) && !serverNow.isAfter(effectiveDeadline);

        AutosaveAnswersResponse response = new AutosaveAnswersResponse(
                attemptId,
                assessmentId,
                ExamAttemptStatus.IN_PROGRESS,
                merge.savedQuestionIds(),
                merge.skippedOutOfOrderQuestionIds(),
                serverNow,
                serverNow,
                locked.deadlineAt(),
                effectiveDeadline,
                remainingSec,
                inGraceWindow,
                Math.max(500, appProperties.getAssessment().getRecommendedDebounceMs()),
                Math.max(10, appProperties.getAssessment().getRecommendedAutosaveIntervalSeconds()),
                CANONICAL_TIMEZONE,
                newVersion,
                Collections.unmodifiableMap(merge.mergedFullDraft())
        );
        return new AutosaveResult(response, false);
    }

    // ==================== ASM-012: Atomic Idempotent Attempt Submission ====================

    /**
     * Atomically submits a student's attempt, capturing the last saved answers (plus optional {@code finalAnswers}
     * if submitted within deadline + 5s grace) into structured {@code attempt_answers} rows.
     *
     * <p>Repeated submit calls (double-click, network retry, or submit after auto-submit) are strictly idempotent
     * and return the exact same finalized result without duplicating {@code attempt_answers} or re-auditing.</p>
     */
    public SubmitExamAttemptView submitAttempt(
            UUID courseId,
            UUID assessmentId,
            UUID attemptId,
            SubmitExamAttemptRequest request,
            AuthenticatedUser caller) {
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(assessmentId, "assessmentId must not be null");
        Objects.requireNonNull(attemptId, "attemptId must not be null");
        if (caller == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "Authentication required to submit an attempt");
        }

        Instant serverNow = clock.instant().truncatedTo(ChronoUnit.MICROS);
        List<AttemptDraftCodec.IncomingAnswer> finalAnswers = toIncomingAnswers(
                request != null ? request.finalAnswers() : null);

        SubmitExamAttemptView view = requiresNewWriteTx.execute(status ->
                executeSubmitInTransaction(courseId, assessmentId, attemptId, caller.userId(), finalAnswers, serverNow));
        if (view == null) {
            throw new BusinessException(ErrorCode.INTERNAL_SERVER_ERROR, "Unexpected null submission result");
        }
        return view;
    }

    private SubmitExamAttemptView executeSubmitInTransaction(
            UUID courseId,
            UUID assessmentId,
            UUID attemptId,
            UUID studentId,
            List<AttemptDraftCodec.IncomingAnswer> finalAnswers,
            Instant serverNow) {
        Exam exam = requireAuthorizedPublishedExam(courseId, assessmentId, studentId);
        List<ExamQuestion> frozenQuestions = examQuestionRepository.findAllByExamIdOrderBySortOrderAsc(assessmentId);

        AttemptRow locked = lockAttemptForStudent(attemptId, assessmentId, studentId);
        if (locked == null) {
            throw new BusinessException(ErrorCode.ATTEMPT_NOT_FOUND, "Exam attempt not found");
        }

        // Idempotent repeat submit: already finalized -> return exact same persisted submission view
        if (locked.status() != ExamAttemptStatus.IN_PROGRESS) {
            return buildAlreadySubmittedView(locked, exam, frozenQuestions.size(), serverNow);
        }

        int graceSec = configuredGraceSeconds();
        int disconnectSec = configuredDisconnectTimeoutSeconds();
        Instant effectiveDeadline = locked.deadlineAt().plusSeconds(graceSec);

        boolean disconnectTimedOut = exam.getKind() == ExamKind.EXAM
                && serverNow.isAfter(locked.lastSeenAt().plusSeconds(disconnectSec));
        boolean deadlineExpired = serverNow.isAfter(effectiveDeadline);

        ExamAttemptSubmitReason submitReason;
        if (disconnectTimedOut) {
            submitReason = ExamAttemptSubmitReason.DISCONNECT_TIMEOUT;
        } else if (deadlineExpired) {
            submitReason = ExamAttemptSubmitReason.TIMEOUT;
        } else {
            submitReason = ExamAttemptSubmitReason.STUDENT;
        }

        Map<String, Object> finalDraft = new LinkedHashMap<>(locked.answersDraft());
        // Capture last-second finalAnswers ONLY when the attempt is still within legal deadline+grace and connected
        if (submitReason == ExamAttemptSubmitReason.STUDENT && !finalAnswers.isEmpty()) {
            Map<Long, ExamQuestion> questionMap = frozenQuestions.stream()
                    .collect(Collectors.toMap(ExamQuestion::getId, Function.identity(), (a, b) -> a, LinkedHashMap::new));
            AttemptDraftCodec.DraftMergeResult merged = AttemptDraftCodec.validateAndBuildPatch(
                    questionMap, finalDraft, finalAnswers, serverNow);
            finalDraft = merged.mergedFullDraft();
        }

        FinalizedResult finalized = finalizeLockedAttempt(
                locked,
                exam,
                frozenQuestions,
                finalDraft,
                submitReason,
                serverNow,
                false);

        if (!finalized.transitioned()) {
            AttemptRow fresh = lockAttemptForStudent(attemptId, assessmentId, studentId);
            return buildAlreadySubmittedView(fresh, exam, frozenQuestions.size(), serverNow);
        }

        return new SubmitExamAttemptView(
                locked.id(),
                exam.getId(),
                exam.getCourseId(),
                locked.attemptNo(),
                finalized.targetStatus(),
                submitReason,
                false,
                locked.startedAt(),
                locked.deadlineAt(),
                serverNow,
                serverNow,
                CANONICAL_TIMEZONE,
                frozenQuestions.size(),
                finalized.answeredCount(),
                finalized.answerViews()
        );
    }

    // ==================== ASM-012: Clustered Auto-Submit Batch Processor (SKIP LOCKED) ====================

    /**
     * Claims up to {@code batchSize} expired or disconnect-timed-out {@code IN_PROGRESS} attempts using
     * PostgreSQL {@code FOR UPDATE OF a SKIP LOCKED} (DB-010 Pattern 3) and atomically finalizes them.
     *
     * @return number of attempts finalized in this batch
     */
    public int processExpiredAttemptsBatch(Instant serverNowUtc, int batchSize) {
        Instant effectiveNow = Objects.requireNonNull(serverNowUtc, "serverNowUtc must not be null")
                .truncatedTo(ChronoUnit.MICROS);
        int effectiveLimit = Math.max(1, Math.min(batchSize, 500));
        int graceSec = configuredGraceSeconds();
        int disconnectSec = configuredDisconnectTimeoutSeconds();

        Integer processed = requiresNewWriteTx.execute(status -> {
            Timestamp nowTs = Timestamp.from(effectiveNow);
            String claimSql = """
                    SELECT a.id,
                           a.exam_id,
                           a.student_id,
                           a.attempt_no,
                           a.status,
                           a.submit_reason,
                           a.started_at,
                           a.deadline_at,
                           a.last_seen_at,
                           a.submitted_at,
                           a.answers_draft::text AS answers_draft_json,
                           a.version,
                           CASE
                               WHEN a.deadline_at + make_interval(secs => ?) < ? THEN 'TIMEOUT'
                               ELSE 'DISCONNECT_TIMEOUT'
                           END AS resolved_reason
                    FROM exam_attempts a
                    JOIN exams e ON e.id = a.exam_id
                    WHERE a.status = 'IN_PROGRESS'
                      AND (
                          a.deadline_at + make_interval(secs => ?) < ?
                          OR (e.kind = 'EXAM' AND a.last_seen_at + make_interval(secs => ?) < ?)
                      )
                    ORDER BY a.deadline_at ASC
                    LIMIT ?
                    FOR UPDATE OF a SKIP LOCKED
                    """;

            List<ClaimedAttempt> claimed = jdbcTemplate.query(
                    claimSql,
                    (rs, rowNum) -> new ClaimedAttempt(
                            new AttemptRow(
                                    rs.getObject("id", UUID.class),
                                    rs.getObject("exam_id", UUID.class),
                                    rs.getObject("student_id", UUID.class),
                                    rs.getInt("attempt_no"),
                                    ExamAttemptStatus.valueOf(rs.getString("status")),
                                    rs.getString("submit_reason") != null
                                            ? ExamAttemptSubmitReason.valueOf(rs.getString("submit_reason"))
                                            : null,
                                    rs.getTimestamp("started_at").toInstant(),
                                    rs.getTimestamp("deadline_at").toInstant(),
                                    rs.getTimestamp("last_seen_at").toInstant(),
                                    rs.getTimestamp("submitted_at") != null
                                            ? rs.getTimestamp("submitted_at").toInstant()
                                            : null,
                                    parseJsonMap(rs.getString("answers_draft_json")),
                                    rs.getLong("version")
                            ),
                            ExamAttemptSubmitReason.valueOf(rs.getString("resolved_reason"))
                    ),
                    graceSec, nowTs,
                    graceSec, nowTs,
                    disconnectSec, nowTs,
                    effectiveLimit
            );

            if (claimed.isEmpty()) {
                return 0;
            }

            Map<UUID, Exam> examCache = new LinkedHashMap<>();
            Map<UUID, List<ExamQuestion>> questionsCache = new LinkedHashMap<>();
            int count = 0;

            for (ClaimedAttempt item : claimed) {
                AttemptRow row = item.row();
                Exam exam = examCache.computeIfAbsent(row.examId(), id -> examRepository.findById(id).orElse(null));
                if (exam == null) {
                    continue;
                }
                List<ExamQuestion> questions = questionsCache.computeIfAbsent(
                        row.examId(), examQuestionRepository::findAllByExamIdOrderBySortOrderAsc);

                FinalizedResult finalized = finalizeLockedAttempt(
                        row,
                        exam,
                        questions,
                        row.answersDraft(),
                        item.reason(),
                        effectiveNow,
                        true);
                if (finalized.transitioned()) {
                    count++;
                }
            }
            return count;
        });

        int result = processed != null ? processed : 0;
        if (result > 0) {
            log.info("ASSESSMENT_EVENT=AUTO_SUBMIT_BATCH_COMPLETED processedCount={} serverNow={}", result, effectiveNow);
        }
        return result;
    }

    // ==================== Shared Atomic Finalization Core ====================

    private FinalizedResult finalizeLockedAttempt(
            AttemptRow locked,
            Exam exam,
            List<ExamQuestion> frozenQuestions,
            Map<String, Object> finalDraft,
            ExamAttemptSubmitReason submitReason,
            Instant submittedAt,
            boolean preserveLastSeenAt) {
        AutoGradingEngine.AttemptGradeSummary gradeSummary = AutoGradingEngine.gradeAttempt(
                frozenQuestions, finalDraft, submittedAt);
        ExamAttemptStatus targetStatus = gradeSummary.targetStatus();
        Instant effectiveLastSeenAt = preserveLastSeenAt ? locked.lastSeenAt() : submittedAt;

        String finalDraftJson = writeJson(finalDraft);
        int updated = jdbcTemplate.update(
                """
                UPDATE exam_attempts
                SET status = ?,
                    submit_reason = ?,
                    submitted_at = ?,
                    last_seen_at = ?,
                    answers_draft = CAST(? AS jsonb),
                    auto_score = ?,
                    final_score = ?,
                    version = version + 1
                WHERE id = ?
                  AND status = 'IN_PROGRESS'
                """,
                targetStatus.name(),
                submitReason.name(),
                Timestamp.from(submittedAt),
                Timestamp.from(effectiveLastSeenAt),
                finalDraftJson,
                gradeSummary.autoScore(),
                gradeSummary.finalScore(),
                locked.id()
        );

        if (updated == 0) {
            return new FinalizedResult(false, locked.status(), 0, List.of());
        }

        // Materialize one structured attempt_answers row per frozen question with auto-grading results (idempotent via ux_answer)
        List<SubmittedAnswerView> answerViews = new ArrayList<>(frozenQuestions.size());
        int answeredCount = 0;

        String insertAnswerSql = """
                INSERT INTO attempt_answers (attempt_id, exam_question_id, selected_option_ids, answer_text, answer_image_key, is_correct, score, graded_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (attempt_id, exam_question_id) DO NOTHING
                """;

        for (ExamQuestion q : frozenQuestions) {
            AttemptDraftCodec.ExtractedAnswer extracted = AttemptDraftCodec.extractAnswer(q, finalDraft);
            if (extracted.hasResponse()) {
                answeredCount++;
            }
            AutoGradingEngine.QuestionGradeResult grade = gradeSummary.questionGrades().get(q.getId());

            jdbcTemplate.update((Connection conn) -> {
                PreparedStatement ps = conn.prepareStatement(insertAnswerSql);
                ps.setObject(1, locked.id());
                ps.setLong(2, q.getId());
                Array pgArray = conn.createArrayOf("bigint", extracted.selectedOptionIds());
                ps.setArray(3, pgArray);
                ps.setString(4, extracted.answerText());
                ps.setString(5, extracted.answerImageKey());
                if (grade != null && grade.isCorrect() != null) {
                    ps.setBoolean(6, grade.isCorrect());
                } else {
                    ps.setNull(6, Types.BOOLEAN);
                }
                if (grade != null && grade.score() != null) {
                    ps.setBigDecimal(7, grade.score());
                } else {
                    ps.setNull(7, Types.NUMERIC);
                }
                if (grade != null && grade.gradedAt() != null) {
                    ps.setTimestamp(8, Timestamp.from(grade.gradedAt()));
                } else {
                    ps.setNull(8, Types.TIMESTAMP_WITH_TIMEZONE);
                }
                return ps;
            });

            answerViews.add(new SubmittedAnswerView(
                    q.getId(),
                    List.of(extracted.selectedOptionIds()),
                    extracted.answerText(),
                    extracted.answerImageKey(),
                    extracted.hasResponse()
            ));
        }

        publishSubmissionAudit(exam, locked, targetStatus, submitReason, answeredCount, frozenQuestions.size(), submittedAt);
        eventPublisher.publishEvent(new ExamAttemptSubmittedEvent(
                locked.id(),
                exam.getId(),
                exam.getCourseId(),
                locked.studentId(),
                submitReason,
                targetStatus,
                answeredCount,
                frozenQuestions.size(),
                submittedAt
        ));

        log.info("ASSESSMENT_EVENT=EXAM_ATTEMPT_SUBMITTED attemptId={} examId={} studentId={} reason={} status={} answered={}/{}",
                locked.id(), exam.getId(), locked.studentId(), submitReason, targetStatus, answeredCount, frozenQuestions.size());

        return new FinalizedResult(true, targetStatus, answeredCount, answerViews);
    }

    private SubmitExamAttemptView buildAlreadySubmittedView(
            AttemptRow finalized,
            Exam exam,
            int totalQuestionCount,
            Instant serverNow) {
        List<AttemptAnswer> persistedAnswers = attemptAnswerRepository.findAllByAttemptIdOrderByIdAsc(finalized.id());
        List<SubmittedAnswerView> views = persistedAnswers.stream()
                .map(a -> new SubmittedAnswerView(
                        a.getExamQuestionId(),
                        a.getSelectedOptionIdList(),
                        a.getAnswerText(),
                        a.getAnswerImageKey(),
                        a.hasResponse()
                ))
                .toList();
        int answeredCount = (int) views.stream().filter(SubmittedAnswerView::answered).count();

        return new SubmitExamAttemptView(
                finalized.id(),
                exam.getId(),
                exam.getCourseId(),
                finalized.attemptNo(),
                finalized.status(),
                finalized.submitReason(),
                true,
                finalized.startedAt(),
                finalized.deadlineAt(),
                finalized.submittedAt(),
                serverNow,
                CANONICAL_TIMEZONE,
                Math.max(totalQuestionCount, views.size()),
                answeredCount,
                views
        );
    }

    private AttemptRow lockAttemptForStudent(UUID attemptId, UUID examId, UUID studentId) {
        String sql = """
                SELECT id, exam_id, student_id, attempt_no, status, submit_reason,
                       started_at, deadline_at, last_seen_at, submitted_at,
                       answers_draft::text AS answers_draft_json, version
                FROM exam_attempts
                WHERE id = ? AND exam_id = ? AND student_id = ?
                FOR UPDATE
                """;
        List<AttemptRow> rows = jdbcTemplate.query(
                sql,
                (rs, rowNum) -> new AttemptRow(
                        rs.getObject("id", UUID.class),
                        rs.getObject("exam_id", UUID.class),
                        rs.getObject("student_id", UUID.class),
                        rs.getInt("attempt_no"),
                        ExamAttemptStatus.valueOf(rs.getString("status")),
                        rs.getString("submit_reason") != null
                                ? ExamAttemptSubmitReason.valueOf(rs.getString("submit_reason"))
                                : null,
                        rs.getTimestamp("started_at").toInstant(),
                        rs.getTimestamp("deadline_at").toInstant(),
                        rs.getTimestamp("last_seen_at").toInstant(),
                        rs.getTimestamp("submitted_at") != null
                                ? rs.getTimestamp("submitted_at").toInstant()
                                : null,
                        parseJsonMap(rs.getString("answers_draft_json")),
                        rs.getLong("version")
                ),
                attemptId, examId, studentId
        );
        return rows.isEmpty() ? null : rows.get(0);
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

    private void publishSubmissionAudit(
            Exam exam,
            AttemptRow locked,
            ExamAttemptStatus targetStatus,
            ExamAttemptSubmitReason submitReason,
            int answeredCount,
            int totalQuestions,
            Instant submittedAt) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("teacherId", exam.getTeacherId().toString());
        meta.put("courseId", exam.getCourseId().toString());
        meta.put("examId", exam.getId().toString());
        meta.put("attemptId", locked.id().toString());
        meta.put("studentId", locked.studentId().toString());
        meta.put("attemptNo", locked.attemptNo());
        meta.put("status", targetStatus.name());
        meta.put("submitReason", submitReason.name());
        meta.put("answeredQuestionCount", answeredCount);
        meta.put("totalQuestionCount", totalQuestions);
        meta.put("submittedAt", submittedAt.toString());
        auditTrailPublisher.publish("EXAM_ATTEMPT_SUBMITTED", "EXAM_ATTEMPT", locked.id().toString(), meta);
    }

    private int configuredGraceSeconds() {
        return Math.max(0, appProperties.getAssessment().getDeadlineGraceSeconds());
    }

    private int configuredDisconnectTimeoutSeconds() {
        return Math.max(1, appProperties.getAssessment().getDisconnectTimeoutSeconds());
    }

    private static List<AttemptDraftCodec.IncomingAnswer> toIncomingAnswers(List<AutosaveAnswerItem> items) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        return items.stream()
                .map(i -> new AttemptDraftCodec.IncomingAnswer(
                        i.examQuestionId(),
                        i.selectedOptionIds(),
                        i.answerText(),
                        i.answerImageKey(),
                        i.clientSeq()))
                .toList();
    }

    private static Map<String, Object> parseJsonMap(String json) {
        if (json == null || json.isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            return OBJECT_MAPPER.readValue(json, MAP_TYPE);
        } catch (Exception ex) {
            log.warn("Failed to parse answers_draft JSONB payload; falling back to empty map", ex);
            return new LinkedHashMap<>();
        }
    }

    private static String writeJson(Map<String, Object> map) {
        try {
            return OBJECT_MAPPER.writeValueAsString(map != null ? map : Map.of());
        } catch (Exception ex) {
            throw new BusinessException(ErrorCode.INTERNAL_SERVER_ERROR, "Failed to serialize answers_draft JSON");
        }
    }

    private record AttemptRow(
            UUID id,
            UUID examId,
            UUID studentId,
            int attemptNo,
            ExamAttemptStatus status,
            ExamAttemptSubmitReason submitReason,
            Instant startedAt,
            Instant deadlineAt,
            Instant lastSeenAt,
            Instant submittedAt,
            Map<String, Object> answersDraft,
            long version
    ) {}

    private record ClaimedAttempt(AttemptRow row, ExamAttemptSubmitReason reason) {}

    private record AutosaveResult(AutosaveAnswersResponse response, boolean disconnectTimedOut) {}

    private record FinalizedResult(
            boolean transitioned,
            ExamAttemptStatus targetStatus,
            int answeredCount,
            List<SubmittedAnswerView> answerViews
    ) {}
}
