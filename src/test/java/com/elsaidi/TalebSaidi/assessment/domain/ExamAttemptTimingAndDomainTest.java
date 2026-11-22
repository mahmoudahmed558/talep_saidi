package com.elsaidi.TalebSaidi.assessment.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("ASM-008 & ASM-009: ExamAttempt Domain, Server-Side UTC Deadline & 5s Grace Policy Unit Tests")
class ExamAttemptTimingAndDomainTest {

    private static final UUID TEACHER_ID = UUID.randomUUID();
    private static final UUID COURSE_ID = UUID.randomUUID();
    private static final UUID LESSON_ID = UUID.randomUUID();
    private static final UUID STUDENT_ID = UUID.randomUUID();

    @Test
    @DisplayName("ASM-009: Scheduled EXAM deadline equals started_at + duration when well inside window")
    void scheduledExamDeadlineUsesDurationWhenBeforeEndsAt() {
        Instant base = Instant.parse("2026-12-01T10:00:00Z");
        Instant startsAt = base;
        Instant endsAt = base.plus(Duration.ofHours(2)); // 12:00Z

        Exam exam = createPublishedExam(startsAt, endsAt, 30, base.minus(Duration.ofHours(1)));
        Instant startedAt = Instant.parse("2026-12-01T10:15:00Z");

        Instant deadline = exam.calculateAttemptDeadline(startedAt, Duration.ofHours(168));

        assertThat(deadline).isEqualTo(Instant.parse("2026-12-01T10:45:00Z"));
    }

    @Test
    @DisplayName("ASM-009: Scheduled EXAM deadline is strictly capped at ends_at when starting late (min(started+dur, ends))")
    void scheduledExamDeadlineCappedByEndsAtOnLateStart() {
        Instant base = Instant.parse("2026-12-01T10:00:00Z");
        Instant startsAt = base;
        Instant endsAt = base.plus(Duration.ofHours(2)); // 12:00Z

        Exam exam = createPublishedExam(startsAt, endsAt, 30, base.minus(Duration.ofHours(1)));
        Instant lateStart = Instant.parse("2026-12-01T11:45:00Z"); // only 15m left

        Instant deadline = exam.calculateAttemptDeadline(lateStart, Duration.ofHours(168));

        assertThat(deadline).isEqualTo(endsAt);
        assertThat(Duration.between(lateStart, deadline)).isEqualTo(Duration.ofMinutes(15));
    }

    @Test
    @DisplayName("ASM-009: Homework deadline supports duration+dueAt, duration-only, dueAt-only, and untimed fallback")
    void homeworkDeadlineCombinations() {
        Instant now = Instant.parse("2026-12-01T10:00:00Z");
        Instant dueAt = Instant.parse("2026-12-01T10:20:00Z");

        // 1. Both duration (45m) and dueAt (20m away) -> capped by dueAt
        Exam hwBoth = createPublishedHomework(null, dueAt, 45, now.minus(Duration.ofHours(1)));
        assertThat(hwBoth.calculateAttemptDeadline(now, Duration.ofHours(24))).isEqualTo(dueAt);

        // 2. Duration only (45m) -> startedAt + 45m
        Exam hwDurationOnly = createPublishedHomework(null, null, 45, now.minus(Duration.ofHours(1)));
        assertThat(hwDurationOnly.calculateAttemptDeadline(now, Duration.ofHours(24)))
                .isEqualTo(now.plus(Duration.ofMinutes(45)));

        // 3. Due date only -> dueAt
        Exam hwDueOnly = createPublishedHomework(null, dueAt, null, now.minus(Duration.ofHours(1)));
        assertThat(hwDueOnly.calculateAttemptDeadline(now, Duration.ofHours(24))).isEqualTo(dueAt);

        // 4. Untimed open homework -> server fallback duration
        Exam hwUntimed = createPublishedHomework(null, null, null, now.minus(Duration.ofHours(1)));
        assertThat(hwUntimed.calculateAttemptDeadline(now, Duration.ofHours(72)))
                .isEqualTo(now.plus(Duration.ofHours(72)));
    }

    @Test
    @DisplayName("ASM-009: 5-second grace policy boundaries (exact deadline, +3s, +5s inclusive, +5.001s expired)")
    void gracePolicyExactBoundaries() {
        Instant startedAt = Instant.parse("2026-12-01T10:00:00Z");
        Instant deadlineAt = Instant.parse("2026-12-01T10:30:00Z");
        Duration grace = Duration.ofSeconds(5);

        ExamAttempt attempt = ExamAttempt.startNew(UUID.randomUUID(), STUDENT_ID, 1, startedAt, deadlineAt, "key-grace-1");

        // 10s before deadline
        Instant before = deadlineAt.minusSeconds(10);
        assertThat(attempt.remainingSeconds(before)).isEqualTo(10L);
        assertThat(attempt.isWithinDeadline(before, grace)).isTrue();
        assertThat(attempt.isInGraceWindow(before, grace)).isFalse();
        assertThat(attempt.isExpired(before, grace)).isFalse();

        // Exact deadline
        assertThat(attempt.remainingSeconds(deadlineAt)).isZero();
        assertThat(attempt.isWithinDeadline(deadlineAt, grace)).isTrue();
        assertThat(attempt.isInGraceWindow(deadlineAt, grace)).isFalse();
        assertThat(attempt.isExpired(deadlineAt, grace)).isFalse();
        attempt.assertAcceptingWrite(deadlineAt, grace);

        // Inside grace window (+3s)
        Instant plus3s = deadlineAt.plusSeconds(3);
        assertThat(attempt.remainingSeconds(plus3s)).isZero(); // never exposes grace buffer in countdown
        assertThat(attempt.isWithinDeadline(plus3s, grace)).isTrue();
        assertThat(attempt.isInGraceWindow(plus3s, grace)).isTrue();
        assertThat(attempt.isExpired(plus3s, grace)).isFalse();
        attempt.assertAcceptingWrite(plus3s, grace);

        // Exact end of 5s grace window (+5s inclusive, matching DB-010 SQL <= deadline_at + 5s)
        Instant plus5s = deadlineAt.plusSeconds(5);
        assertThat(attempt.effectiveDeadlineWithGrace(grace)).isEqualTo(plus5s);
        assertThat(attempt.isWithinDeadline(plus5s, grace)).isTrue();
        assertThat(attempt.isInGraceWindow(plus5s, grace)).isTrue();
        assertThat(attempt.isExpired(plus5s, grace)).isFalse();
        attempt.assertAcceptingWrite(plus5s, grace);

        // 1 millisecond past grace window -> strictly expired
        Instant pastGrace = plus5s.plusMillis(1);
        assertThat(attempt.isWithinDeadline(pastGrace, grace)).isFalse();
        assertThat(attempt.isInGraceWindow(pastGrace, grace)).isFalse();
        assertThat(attempt.isExpired(pastGrace, grace)).isTrue();
        assertThatThrownBy(() -> attempt.assertAcceptingWrite(pastGrace, grace))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EXAM_TIME_EXPIRED);
    }

    @Test
    @DisplayName("ASM-008 & ASM-009: Rejects starting before window opens or at/after window close")
    void windowClosedRejectsDeadlineCalculation() {
        Instant startsAt = Instant.parse("2026-12-01T10:00:00Z");
        Instant endsAt = Instant.parse("2026-12-01T12:00:00Z");
        Exam exam = createPublishedExam(startsAt, endsAt, 30, startsAt.minus(Duration.ofHours(2)));

        // 1s before open
        assertThatThrownBy(() -> exam.calculateAttemptDeadline(startsAt.minusSeconds(1), Duration.ofHours(24)))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ASSESSMENT_WINDOW_CLOSED);

        // Exact close timestamp (half-open [startsAt, endsAt))
        assertThatThrownBy(() -> exam.calculateAttemptDeadline(endsAt, Duration.ofHours(24)))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ASSESSMENT_WINDOW_CLOSED);
    }

    @Test
    @DisplayName("ASM-008: Attempt domain invariants & idempotency key validation")
    void attemptInvariantsAndIdempotencyKeyValidation() {
        Instant startedAt = Instant.parse("2026-12-01T10:00:00Z");
        Instant deadlineAt = Instant.parse("2026-12-01T10:30:00Z");

        assertThat(ExamAttempt.normalizeIdempotencyKey("   ")).isNull();
        assertThat(ExamAttempt.normalizeIdempotencyKey("  key-123  ")).isEqualTo("key-123");

        String tooLong = "x".repeat(129);
        assertThatThrownBy(() -> ExamAttempt.normalizeIdempotencyKey(tooLong))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> ExamAttempt.startNew(UUID.randomUUID(), STUDENT_ID, 0, startedAt, deadlineAt, null))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> ExamAttempt.startNew(UUID.randomUUID(), STUDENT_ID, 1, startedAt, startedAt, null))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ASSESSMENT_WINDOW_CLOSED);

        ExamAttempt valid = ExamAttempt.startNew(UUID.randomUUID(), STUDENT_ID, 1, startedAt, deadlineAt, "idem-1");
        assertThat(valid.getStatus()).isEqualTo(ExamAttemptStatus.IN_PROGRESS);
        assertThat(valid.getLastSeenAt()).isEqualTo(startedAt);
        assertThat(valid.toString()).doesNotContain("answersDraft");
    }

    private Exam createPublishedExam(Instant startsAt, Instant endsAt, int durationMin, Instant creationNow) {
        Exam exam = Exam.createExam(
                TEACHER_ID, COURSE_ID, null, TEACHER_ID,
                "امتحان الفيزياء الشهري", "تعليمات",
                startsAt, endsAt, durationMin, 1,
                ExamResultPolicy.IMMEDIATE, false, new BigDecimal("20.00"), creationNow);
        exam.approveAndPublish(TEACHER_ID, creationNow, 2);
        return exam;
    }

    private Exam createPublishedHomework(Instant startsAt, Instant dueAt, Integer durationMin, Instant creationNow) {
        Exam hw = Exam.createHomework(
                TEACHER_ID, COURSE_ID, LESSON_ID, TEACHER_ID,
                "واجب الدرس الأول", "حل الواجب",
                startsAt, dueAt, durationMin, 3,
                ExamResultPolicy.IMMEDIATE, false, new BigDecimal("10.00"), creationNow);
        hw.approveAndPublish(TEACHER_ID, creationNow, 1);
        return hw;
    }
}
