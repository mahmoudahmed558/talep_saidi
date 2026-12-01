package com.elsaidi.TalebSaidi.assessment.domain;

import com.elsaidi.TalebSaidi.common.domain.BaseEntity;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

/**
 * Aggregate root representing either a lesson-linked practice {@link ExamKind#HOMEWORK} (ASM-003)
 * or a scheduled timed {@link ExamKind#EXAM} (ASM-004), mapped to {@code exams} (V004 + V006).
 *
 * <p><strong>Domain invariants:</strong>
 * <ul>
 *   <li>{@code HOMEWORK}: requires {@code lessonId}; {@code startsAt}/{@code endsAt} (due date) and {@code durationMin} are optional;
 *       if {@code resultPolicy == AFTER_CLOSE}, an {@code endsAt} due date is required.</li>
 *   <li>{@code EXAM} (BR-06): requires {@code startsAt}, {@code endsAt} ({@code endsAt > startsAt} and not already ended in the past),
 *       and {@code durationMin > 0} fitting inside the {@code startsAt..endsAt} window.</li>
 *   <li>{@code maxAttempts}: strictly {@code 1..20}.</li>
 *   <li>{@code totalMarks}: {@code NUMERIC(7,2) >= 0}.</li>
 *   <li>{@code PUBLISHED}/{@code ARCHIVED} assessments are frozen (BR-07) and reject configuration edits.</li>
 * </ul>
 * </p>
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "exams")
public class Exam extends BaseEntity {

    public static final int MIN_ATTEMPTS = 1;
    public static final int MAX_ATTEMPTS = 20;
    public static final int DEFAULT_HOMEWORK_ATTEMPTS = 3;
    public static final int DEFAULT_EXAM_ATTEMPTS = 1;
    public static final int MAX_DURATION_MINUTES = 600;
    public static final int MAX_TITLE_LENGTH = 200;
    public static final int MAX_INSTRUCTIONS_LENGTH = 5_000;
    public static final BigDecimal MAX_TOTAL_MARKS = new BigDecimal("99999.99");

    @Column(name = "teacher_id", nullable = false, updatable = false)
    private UUID teacherId;

    @Column(name = "course_id", nullable = false, updatable = false)
    private UUID courseId;

    @Column(name = "lesson_id")
    private UUID lessonId;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, updatable = false, length = 10)
    private ExamKind kind;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "instructions", columnDefinition = "TEXT")
    private String instructions;

    @Column(name = "starts_at")
    private Instant startsAt;

    @Column(name = "ends_at")
    private Instant endsAt;

    @Column(name = "duration_min")
    private Integer durationMin;

    @Column(name = "max_attempts", nullable = false)
    private int maxAttempts = 1;

    @Enumerated(EnumType.STRING)
    @Column(name = "result_policy", nullable = false, length = 15)
    private ExamResultPolicy resultPolicy = ExamResultPolicy.IMMEDIATE;

    @Enumerated(EnumType.STRING)
    @Column(name = "answer_reveal_policy", nullable = false, length = 30)
    private AnswerRevealPolicy answerRevealPolicy = AnswerRevealPolicy.AFTER_ALL_ATTEMPTS;

    @Enumerated(EnumType.STRING)
    @Column(name = "score_aggregation_policy", nullable = false, length = 20)
    private ScoreAggregationPolicy scoreAggregationPolicy = ScoreAggregationPolicy.HIGHEST_SCORE;

    @Column(name = "shuffle_questions", nullable = false)
    private boolean shuffleQuestions = false;

    @Column(name = "shuffle_options", nullable = false)
    private boolean shuffleOptions = false;

    @Column(name = "total_marks", nullable = false, precision = 7, scale = 2)
    private BigDecimal totalMarks = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ExamStatus status = ExamStatus.DRAFT;

    @Column(name = "results_released_at")
    private Instant resultsReleasedAt;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    @Column(name = "approved_by")
    private UUID approvedBy;

    @Column(name = "review_note", columnDefinition = "TEXT")
    private String reviewNote;

    private Exam(
            UUID teacherId,
            UUID courseId,
            UUID lessonId,
            UUID createdBy,
            ExamKind kind,
            String title,
            String instructions,
            Instant startsAt,
            Instant endsAt,
            Integer durationMin,
            Integer maxAttempts,
            ExamResultPolicy resultPolicy,
            AnswerRevealPolicy answerRevealPolicy,
            ScoreAggregationPolicy scoreAggregationPolicy,
            Boolean shuffleQuestions,
            Boolean shuffleOptions,
            BigDecimal totalMarks,
            Instant now) {
        this.teacherId = Objects.requireNonNull(teacherId, "teacherId must not be null");
        this.courseId = Objects.requireNonNull(courseId, "courseId must not be null");
        this.createdBy = Objects.requireNonNull(createdBy, "createdBy must not be null");
        this.kind = Objects.requireNonNull(kind, "kind must not be null");
        this.status = ExamStatus.DRAFT;

        applyConfiguration(
                lessonId,
                title,
                instructions,
                startsAt,
                endsAt,
                durationMin,
                maxAttempts,
                resultPolicy,
                answerRevealPolicy,
                scoreAggregationPolicy,
                shuffleQuestions,
                shuffleOptions,
                totalMarks,
                now);
    }

    /**
     * Creates a new DRAFT practice {@link ExamKind#HOMEWORK} linked to a specific lesson (ASM-003).
     */
    public static Exam createHomework(
            UUID teacherId,
            UUID courseId,
            UUID lessonId,
            UUID createdBy,
            String title,
            String instructions,
            Instant startsAt,
            Instant dueAt,
            Integer durationMin,
            Integer maxAttempts,
            ExamResultPolicy resultPolicy,
            Boolean shuffleQuestions,
            BigDecimal totalMarks,
            Instant now) {
        return createHomework(
                teacherId,
                courseId,
                lessonId,
                createdBy,
                title,
                instructions,
                startsAt,
                dueAt,
                durationMin,
                maxAttempts,
                resultPolicy,
                null,
                null,
                shuffleQuestions,
                false,
                totalMarks,
                now
        );
    }

    /**
     * Creates a new DRAFT practice {@link ExamKind#HOMEWORK} with explicit separated policies (Wave 05 — ISS-07A-2).
     */
    public static Exam createHomework(
            UUID teacherId,
            UUID courseId,
            UUID lessonId,
            UUID createdBy,
            String title,
            String instructions,
            Instant startsAt,
            Instant dueAt,
            Integer durationMin,
            Integer maxAttempts,
            ExamResultPolicy resultPolicy,
            AnswerRevealPolicy answerRevealPolicy,
            ScoreAggregationPolicy scoreAggregationPolicy,
            Boolean shuffleQuestions,
            Boolean shuffleOptions,
            BigDecimal totalMarks,
            Instant now) {
        return new Exam(
                teacherId,
                courseId,
                lessonId,
                createdBy,
                ExamKind.HOMEWORK,
                title,
                instructions,
                startsAt,
                dueAt,
                durationMin,
                maxAttempts != null ? maxAttempts : DEFAULT_HOMEWORK_ATTEMPTS,
                resultPolicy,
                answerRevealPolicy,
                scoreAggregationPolicy,
                shuffleQuestions,
                shuffleOptions,
                totalMarks,
                now
        );
    }

    /**
     * Creates a new DRAFT scheduled {@link ExamKind#EXAM} enforcing BR-06 timing window & duration rules (ASM-004).
     */
    public static Exam createExam(
            UUID teacherId,
            UUID courseId,
            UUID optionalLessonId,
            UUID createdBy,
            String title,
            String instructions,
            Instant startsAt,
            Instant endsAt,
            Integer durationMin,
            Integer maxAttempts,
            ExamResultPolicy resultPolicy,
            Boolean shuffleQuestions,
            BigDecimal totalMarks,
            Instant now) {
        return createExam(
                teacherId,
                courseId,
                optionalLessonId,
                createdBy,
                title,
                instructions,
                startsAt,
                endsAt,
                durationMin,
                maxAttempts,
                resultPolicy,
                null,
                null,
                shuffleQuestions,
                false,
                totalMarks,
                now
        );
    }

    /**
     * Creates a new DRAFT scheduled {@link ExamKind#EXAM} with explicit separated policies (Wave 05 — ISS-07A-2).
     */
    public static Exam createExam(
            UUID teacherId,
            UUID courseId,
            UUID optionalLessonId,
            UUID createdBy,
            String title,
            String instructions,
            Instant startsAt,
            Instant endsAt,
            Integer durationMin,
            Integer maxAttempts,
            ExamResultPolicy resultPolicy,
            AnswerRevealPolicy answerRevealPolicy,
            ScoreAggregationPolicy scoreAggregationPolicy,
            Boolean shuffleQuestions,
            Boolean shuffleOptions,
            BigDecimal totalMarks,
            Instant now) {
        return new Exam(
                teacherId,
                courseId,
                optionalLessonId,
                createdBy,
                ExamKind.EXAM,
                title,
                instructions,
                startsAt,
                endsAt,
                durationMin,
                maxAttempts != null ? maxAttempts : DEFAULT_EXAM_ATTEMPTS,
                resultPolicy,
                answerRevealPolicy,
                scoreAggregationPolicy,
                shuffleQuestions,
                shuffleOptions,
                totalMarks,
                now
        );
    }

    /**
     * Updates configuration of an editable ({@code DRAFT} or {@code REJECTED}) homework or exam.
     * Frozen ({@code PUBLISHED} or {@code ARCHIVED}) assessments reject all configuration mutations (BR-07).
     */
    public void updateConfiguration(
            UUID lessonId,
            String title,
            String instructions,
            Instant startsAt,
            Instant endsAt,
            Integer durationMin,
            Integer maxAttempts,
            ExamResultPolicy resultPolicy,
            Boolean shuffleQuestions,
            BigDecimal totalMarks,
            Instant now) {
        updateConfiguration(
                lessonId,
                title,
                instructions,
                startsAt,
                endsAt,
                durationMin,
                maxAttempts,
                resultPolicy,
                null,
                null,
                shuffleQuestions,
                null,
                totalMarks,
                now
        );
    }

    /**
     * Updates configuration including separated policies on an editable ({@code DRAFT} or {@code REJECTED}) assessment.
     */
    public void updateConfiguration(
            UUID lessonId,
            String title,
            String instructions,
            Instant startsAt,
            Instant endsAt,
            Integer durationMin,
            Integer maxAttempts,
            ExamResultPolicy resultPolicy,
            AnswerRevealPolicy answerRevealPolicy,
            ScoreAggregationPolicy scoreAggregationPolicy,
            Boolean shuffleQuestions,
            Boolean shuffleOptions,
            BigDecimal totalMarks,
            Instant now) {
        if (!this.status.isEditable()) {
            throw new BusinessException(
                    ErrorCode.ASSESSMENT_STATE_INVALID,
                    "Only DRAFT or REJECTED assessments can be updated; current status is " + this.status);
        }
        applyConfiguration(
                lessonId,
                title,
                instructions,
                startsAt,
                endsAt,
                durationMin,
                maxAttempts != null ? maxAttempts : this.maxAttempts,
                resultPolicy != null ? resultPolicy : this.resultPolicy,
                answerRevealPolicy != null ? answerRevealPolicy : this.answerRevealPolicy,
                scoreAggregationPolicy != null ? scoreAggregationPolicy : this.scoreAggregationPolicy,
                shuffleQuestions != null ? shuffleQuestions : this.shuffleQuestions,
                shuffleOptions != null ? shuffleOptions : this.shuffleOptions,
                totalMarks != null ? totalMarks : this.totalMarks,
                now);
    }

    /**
     * Asserts that the assessment is in an editable draft state (DRAFT or REJECTED).
     * Frozen states (PUBLISHED or ARCHIVED) reject modifications (BR-07).
     */
    public void assertIsEditable() {
        if (!this.status.isEditable()) {
            throw new BusinessException(
                    ErrorCode.ASSESSMENT_STATE_INVALID,
                    "Assessment cannot be modified in status " + this.status + " (BR-07)");
        }
    }

    /**
     * Recalculates total marks from assembled questions on an editable assessment (ASM-005).
     */
    public void recalculateTotalMarks(BigDecimal newTotalMarks, Instant now) {
        assertIsEditable();
        BigDecimal validTotal = newTotalMarks != null ? newTotalMarks.setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO.setScale(2);
        if (validTotal.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException(ErrorCode.ASSESSMENT_CONFIG_INVALID, "totalMarks must be >= 0");
        }
        this.totalMarks = validTotal;
        setUpdatedAt(now != null ? now : Instant.now());
    }

    /**
     * Submits assessment for teacher review (PR-review workflow, BR-02, ASM-007).
     */
    public void submitForReview(UUID actorId, String note, Instant now, long questionCount) {
        assertIsEditable();
        if (questionCount <= 0) {
            throw new BusinessException(
                    ErrorCode.ASSESSMENT_CONFIG_INVALID,
                    "Assessment must have at least one question before submission for review");
        }
        if (this.totalMarks == null || this.totalMarks.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(
                    ErrorCode.ASSESSMENT_CONFIG_INVALID,
                    "Assessment totalMarks must be greater than zero");
        }
        if (this.kind == ExamKind.EXAM) {
            if (this.endsAt == null || !this.endsAt.isAfter(now != null ? now : Instant.now())) {
                throw new BusinessException(
                        ErrorCode.ASSESSMENT_CONFIG_INVALID,
                        "Exam endsAt must be in the future to submit for review");
            }
        }
        this.status = ExamStatus.PENDING_REVIEW;
        this.reviewNote = note != null ? note.trim() : null;
        setUpdatedAt(now != null ? now : Instant.now());
    }

    /**
     * Approves and publishes the assessment, freezing question snapshot (BR-02, BR-07, ASM-006, ASM-007).
     * Strictly requires the owning teacher's identity for approvedBy.
     */
    public void approveAndPublish(UUID teacherId, Instant now, long questionCount) {
        if (this.status != ExamStatus.PENDING_REVIEW
                && this.status != ExamStatus.DRAFT
                && this.status != ExamStatus.REJECTED) {
            throw new BusinessException(
                    ErrorCode.ASSESSMENT_STATE_INVALID,
                    "Assessment cannot be published from status " + this.status);
        }
        if (questionCount <= 0) {
            throw new BusinessException(
                    ErrorCode.ASSESSMENT_CONFIG_INVALID,
                    "Assessment must have at least one question to be published");
        }
        if (this.totalMarks == null || this.totalMarks.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(
                    ErrorCode.ASSESSMENT_CONFIG_INVALID,
                    "Assessment totalMarks must be greater than zero");
        }
        if (this.kind == ExamKind.EXAM) {
            if (this.endsAt == null || !this.endsAt.isAfter(now != null ? now : Instant.now())) {
                throw new BusinessException(
                        ErrorCode.ASSESSMENT_CONFIG_INVALID,
                        "Exam endsAt must be in the future to be published");
            }
        }
        this.status = ExamStatus.PUBLISHED;
        this.approvedBy = Objects.requireNonNull(teacherId, "approvedBy teacherId is mandatory (BR-02)");
        setUpdatedAt(now != null ? now : Instant.now());
    }

    /**
     * Rejects a PENDING_REVIEW assessment with a mandatory review note (BR-02, ASM-007).
     */
    public void rejectReview(UUID teacherId, String reviewNote, Instant now) {
        if (this.status != ExamStatus.PENDING_REVIEW) {
            throw new BusinessException(
                    ErrorCode.ASSESSMENT_STATE_INVALID,
                    "Only PENDING_REVIEW assessments can be rejected (current: " + this.status + ")");
        }
        if (reviewNote == null || reviewNote.trim().isEmpty()) {
            throw new BusinessException(
                    ErrorCode.REVIEW_NOTE_REQUIRED,
                    "A non-blank reviewNote is mandatory when rejecting assessment");
        }
        this.status = ExamStatus.REJECTED;
        this.reviewNote = reviewNote.trim();
        setUpdatedAt(now != null ? now : Instant.now());
    }

    /**
     * Validates that a student can enter this assessment at server timestamp {@code now} (ASM-007).
     * Server time is strictly enforced; browser/client time is ignored.
     */
    public void assertCanEnterAssessment(Instant now) {
        Objects.requireNonNull(now, "server time (now) must not be null");
        if (this.status != ExamStatus.PUBLISHED) {
            throw new BusinessException(
                    ErrorCode.ASSESSMENT_NOT_FOUND,
                    "Assessment is not published");
        }
        ExamWindowState windowState = resolveWindowState(now);
        if (windowState == ExamWindowState.UPCOMING) {
            throw new BusinessException(
                    ErrorCode.ASSESSMENT_WINDOW_CLOSED,
                    "Assessment window has not opened yet (starts at " + this.startsAt + ")");
        }
        if (windowState == ExamWindowState.CLOSED) {
            throw new BusinessException(
                    ErrorCode.ASSESSMENT_WINDOW_CLOSED,
                    "Assessment window is closed (ended at " + this.endsAt + ")");
        }
    }

    /**
     * Computes the authoritative server-side attempt deadline in UTC (ASM-009, BR-06):
     * {@code deadline_at = min(started_at + duration, ends_at)}.
     *
     * <p>Client-supplied clocks are never accepted. For untimed practice homeworks without a due date,
     * falls back to {@code startedAt + untimedHomeworkFallback}.</p>
     */
    public Instant calculateAttemptDeadline(Instant startedAtUtc, Duration untimedHomeworkFallback) {
        Objects.requireNonNull(startedAtUtc, "startedAtUtc (server UTC time) must not be null");
        assertCanEnterAssessment(startedAtUtc);

        Instant durationCandidate = this.durationMin != null
                ? startedAtUtc.plus(Duration.ofMinutes(this.durationMin))
                : null;
        Instant windowEndCandidate = this.endsAt;

        Instant deadline;
        if (durationCandidate != null && windowEndCandidate != null) {
            deadline = durationCandidate.isBefore(windowEndCandidate) ? durationCandidate : windowEndCandidate;
        } else if (durationCandidate != null) {
            deadline = durationCandidate;
        } else if (windowEndCandidate != null) {
            deadline = windowEndCandidate;
        } else {
            Duration fallback = (untimedHomeworkFallback != null
                    && !untimedHomeworkFallback.isNegative()
                    && !untimedHomeworkFallback.isZero())
                    ? untimedHomeworkFallback
                    : Duration.ofHours(168);
            deadline = startedAtUtc.plus(fallback);
        }

        if (!deadline.isAfter(startedAtUtc)) {
            throw new BusinessException(
                    ErrorCode.ASSESSMENT_WINDOW_CLOSED,
                    "No remaining time left in assessment window");
        }
        return deadline;
    }

    /**
     * Archives the assessment (cannot be reverted back to DRAFT once published/archived per V006 trigger).
     */
    public void archive() {
        if (this.status == ExamStatus.ARCHIVED) {
            throw new BusinessException(ErrorCode.ASSESSMENT_STATE_INVALID, "Assessment is already archived");
        }
        this.status = ExamStatus.ARCHIVED;
    }

    /**
     * Evaluates server-side whether this assessment is currently UPCOMING, OPEN, or CLOSED at {@code now}.
     */
    public ExamWindowState resolveWindowState(Instant now) {
        Objects.requireNonNull(now, "now must not be null");
        if (this.startsAt != null && now.isBefore(this.startsAt)) {
            return ExamWindowState.UPCOMING;
        }
        if (this.endsAt != null && !now.isBefore(this.endsAt)) {
            return ExamWindowState.CLOSED;
        }
        return ExamWindowState.OPEN;
    }

    /**
     * Evaluates whether a student can currently view their aggregate score based on {@link #resultPolicy}.
     */
    public boolean canShowScoreToStudent(boolean attemptSubmitted, Instant now) {
        return this.resultPolicy.canShowAnswersAndResultToStudent(
                attemptSubmitted,
                this.endsAt,
                this.resultsReleasedAt,
                now);
    }

    /**
     * Evaluates whether a student can currently view solution keys, per-question correctness, and explanations.
     *
     * <p><strong>Separated Policy Invariant (ISS-10A / Wave 05 ISS-07A-2):</strong>
     * First enforces {@link #resultPolicy} (score timing), then independently enforces {@link #answerRevealPolicy}
     * ({@code AFTER_EACH_ATTEMPT}, {@code AFTER_ALL_ATTEMPTS}, {@code AFTER_CLOSE}, {@code AFTER_RELEASE}, {@code NEVER}).
     * Even when {@link #resultPolicy} is {@code IMMEDIATE}, answer keys and explanations remain strictly hidden
     * until {@link #answerRevealPolicy} is satisfied.</p>
     */
    public boolean canShowSolutionsToStudent(boolean attemptSubmitted, int finalizedAttemptsCount, Instant now) {
        boolean scoreVisible = canShowScoreToStudent(attemptSubmitted, now);
        AnswerRevealPolicy effectiveReveal = this.answerRevealPolicy != null
                ? this.answerRevealPolicy
                : AnswerRevealPolicy.defaultFor(this.resultPolicy);
        return effectiveReveal.canRevealSolutions(
                scoreVisible,
                finalizedAttemptsCount,
                this.maxAttempts,
                this.endsAt,
                this.resultsReleasedAt,
                now);
    }

    /**
     * Evaluates whether a student can currently view answers/results based on {@link #resultPolicy}.
     */
    public boolean canShowAnswersToStudent(boolean attemptSubmitted, Instant now) {
        return canShowScoreToStudent(attemptSubmitted, now);
    }

    /**
     * Explicitly releases assessment results for enrolled students (ASM-014, D-008, D-015).
     * Allowed only on PUBLISHED or ARCHIVED assessments. Idempotent on repeated calls.
     */
    public void releaseResults(UUID teacherId, Instant now) {
        if (this.status != ExamStatus.PUBLISHED && this.status != ExamStatus.ARCHIVED) {
            throw new BusinessException(
                    ErrorCode.ASSESSMENT_STATE_INVALID,
                    "Results can only be released for PUBLISHED or ARCHIVED assessments; current status is " + this.status);
        }
        if (this.resultsReleasedAt == null) {
            this.resultsReleasedAt = Objects.requireNonNull(now, "now must not be null").truncatedTo(ChronoUnit.MICROS);
            setUpdatedAt(this.resultsReleasedAt);
        }
    }

    public boolean isPublished() {
        return this.status == ExamStatus.PUBLISHED;
    }

    private void applyConfiguration(
            UUID lessonId,
            String title,
            String instructions,
            Instant startsAt,
            Instant endsAt,
            Integer durationMin,
            Integer maxAttempts,
            ExamResultPolicy resultPolicy,
            AnswerRevealPolicy answerRevealPolicy,
            ScoreAggregationPolicy scoreAggregationPolicy,
            Boolean shuffleQuestions,
            Boolean shuffleOptions,
            BigDecimal totalMarks,
            Instant now) {
        Instant effectiveNow = now != null ? now : Instant.now();

        String cleanTitle = validateRequiredText(title, "Assessment title", MAX_TITLE_LENGTH);
        String cleanInstructions = validateOptionalText(instructions, "Assessment instructions", MAX_INSTRUCTIONS_LENGTH);
        int cleanMaxAttempts = validateMaxAttempts(maxAttempts);
        ExamResultPolicy cleanPolicy = resultPolicy != null
                ? resultPolicy
                : (this.kind == ExamKind.EXAM ? ExamResultPolicy.AFTER_CLOSE : ExamResultPolicy.IMMEDIATE);
        AnswerRevealPolicy cleanRevealPolicy = answerRevealPolicy != null
                ? answerRevealPolicy
                : AnswerRevealPolicy.defaultFor(cleanPolicy);
        ScoreAggregationPolicy cleanScorePolicy = scoreAggregationPolicy != null
                ? scoreAggregationPolicy
                : ScoreAggregationPolicy.defaultFor(this.kind);
        boolean cleanShuffle = Boolean.TRUE.equals(shuffleQuestions);
        boolean cleanShuffleOptions = Boolean.TRUE.equals(shuffleOptions);
        BigDecimal cleanTotalMarks = validateTotalMarks(totalMarks);

        // Kind-specific invariants (ASM-003 vs ASM-004 / BR-06)
        if (this.kind == ExamKind.HOMEWORK) {
            if (lessonId == null) {
                throw new BusinessException(
                        ErrorCode.ASSESSMENT_CONFIG_INVALID,
                        "HOMEWORK must be linked to a lessonId");
            }
            validateTimingWindow(startsAt, endsAt, durationMin, false, effectiveNow);
            if ((cleanPolicy == ExamResultPolicy.AFTER_CLOSE || cleanRevealPolicy == AnswerRevealPolicy.AFTER_CLOSE)
                    && endsAt == null) {
                throw new BusinessException(
                        ErrorCode.ASSESSMENT_CONFIG_INVALID,
                        "AFTER_CLOSE policy on HOMEWORK requires a due date (endsAt)");
            }
        } else {
            // ExamKind.EXAM (BR-06)
            validateTimingWindow(startsAt, endsAt, durationMin, true, effectiveNow);
        }

        this.lessonId = lessonId;
        this.title = cleanTitle;
        this.instructions = cleanInstructions;
        this.startsAt = startsAt;
        this.endsAt = endsAt;
        this.durationMin = durationMin;
        this.maxAttempts = cleanMaxAttempts;
        this.resultPolicy = cleanPolicy;
        this.answerRevealPolicy = cleanRevealPolicy;
        this.scoreAggregationPolicy = cleanScorePolicy;
        this.shuffleQuestions = cleanShuffle;
        this.shuffleOptions = cleanShuffleOptions;
        this.totalMarks = cleanTotalMarks;
    }

    private static void validateTimingWindow(
            Instant startsAt,
            Instant endsAt,
            Integer durationMin,
            boolean requiredForExam,
            Instant now) {
        if (requiredForExam) {
            if (startsAt == null || endsAt == null || durationMin == null) {
                throw new BusinessException(
                        ErrorCode.ASSESSMENT_CONFIG_INVALID,
                        "Scheduled EXAM requires startsAt, endsAt, and durationMin (BR-06)");
            }
        }

        if (durationMin != null) {
            if (durationMin <= 0 || durationMin > MAX_DURATION_MINUTES) {
                throw new BusinessException(
                        ErrorCode.ASSESSMENT_CONFIG_INVALID,
                        "durationMin must be between 1 and " + MAX_DURATION_MINUTES + " minutes");
            }
        }

        if (startsAt != null && endsAt != null) {
            if (!endsAt.isAfter(startsAt)) {
                throw new BusinessException(
                        ErrorCode.ASSESSMENT_CONFIG_INVALID,
                        "endsAt must be strictly after startsAt");
            }
            if (durationMin != null) {
                Duration window = Duration.between(startsAt, endsAt);
                if (Duration.ofMinutes(durationMin).compareTo(window) > 0) {
                    throw new BusinessException(
                            ErrorCode.ASSESSMENT_CONFIG_INVALID,
                            "durationMin (" + durationMin + "m) cannot exceed the assessment window (" + window.toMinutes() + "m)");
                }
            }
        }

        if (endsAt != null && !endsAt.isAfter(now)) {
            throw new BusinessException(
                    ErrorCode.ASSESSMENT_CONFIG_INVALID,
                    "endsAt (due date / closing time) must be in the future");
        }
    }

    private static int validateMaxAttempts(Integer maxAttempts) {
        if (maxAttempts == null || maxAttempts < MIN_ATTEMPTS || maxAttempts > MAX_ATTEMPTS) {
            throw new BusinessException(
                    ErrorCode.ASSESSMENT_CONFIG_INVALID,
                    "maxAttempts must be between " + MIN_ATTEMPTS + " and " + MAX_ATTEMPTS);
        }
        return maxAttempts;
    }

    private static BigDecimal validateTotalMarks(BigDecimal totalMarks) {
        if (totalMarks == null) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        BigDecimal scaled = totalMarks.setScale(2, RoundingMode.HALF_UP);
        if (scaled.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException(ErrorCode.ASSESSMENT_CONFIG_INVALID, "totalMarks cannot be negative");
        }
        if (scaled.compareTo(MAX_TOTAL_MARKS) > 0) {
            throw new BusinessException(ErrorCode.ASSESSMENT_CONFIG_INVALID, "totalMarks must not exceed " + MAX_TOTAL_MARKS);
        }
        return scaled;
    }

    private static String validateRequiredText(String raw, String fieldName, int maxLength) {
        if (raw == null || raw.isBlank()) {
            throw new BusinessException(ErrorCode.ASSESSMENT_CONFIG_INVALID, fieldName + " must not be blank");
        }
        String trimmed = raw.trim();
        if (trimmed.length() > maxLength) {
            throw new BusinessException(
                    ErrorCode.ASSESSMENT_CONFIG_INVALID,
                    fieldName + " must not exceed " + maxLength + " characters");
        }
        return trimmed;
    }

    private static String validateOptionalText(String raw, String fieldName, int maxLength) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.length() > maxLength) {
            throw new BusinessException(
                    ErrorCode.ASSESSMENT_CONFIG_INVALID,
                    fieldName + " must not exceed " + maxLength + " characters");
        }
        return trimmed;
    }

    @Override
    public String toString() {
        return "Exam{id=" + getId()
                + ", teacherId=" + teacherId
                + ", courseId=" + courseId
                + ", lessonId=" + lessonId
                + ", kind=" + kind
                + ", status=" + status
                + ", maxAttempts=" + maxAttempts
                + ", totalMarks=" + totalMarks
                + ", version=" + getVersion()
                + '}';
    }
}
