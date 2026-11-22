package com.elsaidi.TalebSaidi.assessment.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Student attempt aggregate root mapped to {@code exam_attempts} (V004, V006, V015).
 *
 * <p><strong>Core invariants:</strong>
 * <ul>
 *   <li><strong>BR-08 (Single Active Attempt):</strong> Enforced both in application logic and via PostgreSQL
 *       partial unique index {@code ux_attempt_one_active (exam_id, student_id) WHERE status = 'IN_PROGRESS'}.</li>
 *   <li><strong>ASM-008 (Idempotent Start):</strong> Enforced via partial unique index
 *       {@code ux_attempt_idempotency_key (exam_id, student_id, idempotency_key) WHERE idempotency_key IS NOT NULL}.</li>
 *   <li><strong>ASM-009 (Server-Side UTC Timing):</strong> {@code startedAt} and {@code deadlineAt} are immutable,
 *       computed exclusively on the server UTC clock ({@code deadline_at = min(started_at + duration, ends_at)}).
 *       A configurable server-side network grace window (default 5s per DB-010) applies to deadline boundary checks.</li>
 * </ul>
 * </p>
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "exam_attempts")
public class ExamAttempt {

    public static final int MAX_IDEMPOTENCY_KEY_LENGTH = 128;
    public static final Duration DEFAULT_GRACE_PERIOD = Duration.ofSeconds(5);

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @Column(name = "exam_id", nullable = false, updatable = false)
    private UUID examId;

    @Column(name = "student_id", nullable = false, updatable = false)
    private UUID studentId;

    @Column(name = "attempt_no", nullable = false, updatable = false)
    private int attemptNo;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ExamAttemptStatus status = ExamAttemptStatus.IN_PROGRESS;

    @Enumerated(EnumType.STRING)
    @Column(name = "submit_reason", length = 20)
    private ExamAttemptSubmitReason submitReason;

    @Column(name = "started_at", nullable = false, updatable = false)
    private Instant startedAt;

    @Column(name = "deadline_at", nullable = false, updatable = false)
    private Instant deadlineAt;

    @Column(name = "last_seen_at", nullable = false)
    private Instant lastSeenAt;

    @Column(name = "submitted_at")
    private Instant submittedAt;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "answers_draft", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> answersDraft = new LinkedHashMap<>();

    @Column(name = "auto_score", precision = 7, scale = 2)
    private BigDecimal autoScore;

    @Column(name = "manual_score", precision = 7, scale = 2)
    private BigDecimal manualScore;

    @Column(name = "final_score", precision = 7, scale = 2)
    private BigDecimal finalScore;

    @Column(name = "idempotency_key", length = 128, updatable = false)
    private String idempotencyKey;

    @Version
    @Column(name = "version", nullable = false)
    private Long version = 0L;

    private ExamAttempt(
            UUID examId,
            UUID studentId,
            int attemptNo,
            Instant startedAt,
            Instant deadlineAt,
            String idempotencyKey) {
        this.examId = Objects.requireNonNull(examId, "examId must not be null");
        this.studentId = Objects.requireNonNull(studentId, "studentId must not be null");
        if (attemptNo < 1) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "attemptNo must be >= 1");
        }
        this.attemptNo = attemptNo;
        this.startedAt = Objects.requireNonNull(startedAt, "startedAt (UTC) must not be null").truncatedTo(ChronoUnit.MICROS);
        this.deadlineAt = Objects.requireNonNull(deadlineAt, "deadlineAt (UTC) must not be null").truncatedTo(ChronoUnit.MICROS);
        if (!this.deadlineAt.isAfter(this.startedAt)) {
            throw new BusinessException(
                    ErrorCode.ASSESSMENT_WINDOW_CLOSED,
                    "Attempt deadlineAt must be strictly after startedAt");
        }
        this.lastSeenAt = this.startedAt;
        this.status = ExamAttemptStatus.IN_PROGRESS;
        this.answersDraft = new LinkedHashMap<>();
        this.idempotencyKey = normalizeIdempotencyKey(idempotencyKey);
    }

    /**
     * Factory for starting a brand-new server-timed {@code IN_PROGRESS} attempt (ASM-008, ASM-009).
     */
    public static ExamAttempt startNew(
            UUID examId,
            UUID studentId,
            int attemptNo,
            Instant serverStartedAtUtc,
            Instant serverDeadlineAtUtc,
            String idempotencyKey) {
        return new ExamAttempt(examId, studentId, attemptNo, serverStartedAtUtc, serverDeadlineAtUtc, idempotencyKey);
    }

    /**
     * Normalizes and validates an optional client-supplied idempotency key.
     */
    public static String normalizeIdempotencyKey(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            return null;
        }
        String trimmed = rawKey.trim();
        if (trimmed.length() > MAX_IDEMPOTENCY_KEY_LENGTH) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "Idempotency-Key must not exceed " + MAX_IDEMPOTENCY_KEY_LENGTH + " characters");
        }
        return trimmed;
    }

    /**
     * Returns the effective submission cutoff including the server-side network grace period (ASM-009, DB-010).
     */
    public Instant effectiveDeadlineWithGrace(Duration gracePeriod) {
        Duration effectiveGrace = sanitizeGrace(gracePeriod);
        return this.deadlineAt.plus(effectiveGrace);
    }

    /**
     * Evaluates whether {@code serverNowUtc} is still within {@code deadline_at + gracePeriod} (inclusive,
     * matching DB-010 SQL condition {@code CURRENT_TIMESTAMP <= deadline_at + INTERVAL '5 seconds'}).
     */
    public boolean isWithinDeadline(Instant serverNowUtc, Duration gracePeriod) {
        Objects.requireNonNull(serverNowUtc, "serverNowUtc must not be null");
        return !serverNowUtc.isAfter(effectiveDeadlineWithGrace(gracePeriod));
    }

    /**
     * Returns {@code true} if {@code serverNowUtc} is strictly past the hard {@code deadline_at}
     * yet still inside the network grace window {@code (deadline_at, deadline_at + grace]}.
     */
    public boolean isInGraceWindow(Instant serverNowUtc, Duration gracePeriod) {
        Objects.requireNonNull(serverNowUtc, "serverNowUtc must not be null");
        return serverNowUtc.isAfter(this.deadlineAt) && isWithinDeadline(serverNowUtc, gracePeriod);
    }

    /**
     * Returns {@code true} if {@code serverNowUtc} has strictly exceeded {@code deadline_at + grace}.
     */
    public boolean isExpired(Instant serverNowUtc, Duration gracePeriod) {
        return !isWithinDeadline(serverNowUtc, gracePeriod);
    }

    /**
     * Authoritative remaining whole seconds until the hard {@code deadline_at} (never negative; excludes grace buffer).
     */
    public long remainingSeconds(Instant serverNowUtc) {
        Objects.requireNonNull(serverNowUtc, "serverNowUtc must not be null");
        if (!serverNowUtc.isBefore(this.deadlineAt)) {
            return 0L;
        }
        return Duration.between(serverNowUtc, this.deadlineAt).getSeconds();
    }

    /**
     * Guards autosave/submission operations against already-submitted or expired attempts (ASM-009, D-014).
     */
    public void assertAcceptingWrite(Instant serverNowUtc, Duration gracePeriod) {
        if (this.status != ExamAttemptStatus.IN_PROGRESS) {
            throw new BusinessException(
                    ErrorCode.EXAM_ALREADY_SUBMITTED,
                    "Attempt is already finalized with status " + this.status);
        }
        if (isExpired(serverNowUtc, gracePeriod)) {
            throw new BusinessException(
                    ErrorCode.EXAM_TIME_EXPIRED,
                    "Attempt deadline (including " + sanitizeGrace(gracePeriod).getSeconds() + "s grace) has expired");
        }
    }

    /**
     * Evaluates whether the student exceeded the D-014 disconnect reconnection window (60s).
     */
    public boolean isDisconnectTimedOut(Instant serverNowUtc, Duration disconnectTimeout) {
        Objects.requireNonNull(serverNowUtc, "serverNowUtc must not be null");
        Objects.requireNonNull(disconnectTimeout, "disconnectTimeout must not be null");
        return this.status == ExamAttemptStatus.IN_PROGRESS
                && serverNowUtc.isAfter(this.lastSeenAt.plus(disconnectTimeout));
    }

    public Map<String, Object> getAnswersDraftView() {
        return this.answersDraft == null ? Collections.emptyMap() : Collections.unmodifiableMap(this.answersDraft);
    }

    public void recordAutoGrading(BigDecimal autoScore, BigDecimal finalScore, ExamAttemptStatus status) {
        this.autoScore = autoScore != null ? autoScore.setScale(2, RoundingMode.HALF_UP) : null;
        this.finalScore = finalScore != null ? finalScore.setScale(2, RoundingMode.HALF_UP) : null;
        this.status = Objects.requireNonNull(status, "status must not be null");
    }

    private static Duration sanitizeGrace(Duration gracePeriod) {
        if (gracePeriod == null || gracePeriod.isNegative()) {
            return Duration.ZERO;
        }
        return gracePeriod;
    }

    @Override
    public String toString() {
        return "ExamAttempt{id=" + id
                + ", examId=" + examId
                + ", studentId=" + studentId
                + ", attemptNo=" + attemptNo
                + ", status=" + status
                + ", startedAt=" + startedAt
                + ", deadlineAt=" + deadlineAt
                + ", version=" + version
                + '}';
    }
}
