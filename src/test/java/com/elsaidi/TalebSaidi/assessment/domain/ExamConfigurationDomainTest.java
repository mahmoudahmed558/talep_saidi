package com.elsaidi.TalebSaidi.assessment.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("ASM-003 & ASM-004: Homework & Exam Configuration Domain Validation, Edge Dates & Answer Policy Tests")
class ExamConfigurationDomainTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-11-22T12:00:00Z");
    private final UUID teacherId = UUID.randomUUID();
    private final UUID courseId = UUID.randomUUID();
    private final UUID lessonId = UUID.randomUUID();
    private final UUID authorId = UUID.randomUUID();

    @Nested
    @DisplayName("1. Homework Configuration (ASM-003)")
    class HomeworkTests {

        @Test
        @DisplayName("Creates open-ended Homework with optional due date, default 3 attempts, and IMMEDIATE policy")
        void createsOpenEndedHomework() {
            Exam hw = Exam.createHomework(
                    teacherId, courseId, lessonId, authorId,
                    "واجب الدرس الأول - قانون أوم", "أجب عن جميع الأسئلة بدقة",
                    null, null, null, null, null, true, new BigDecimal("10.00"), FIXED_NOW);

            assertThat(hw.getKind()).isEqualTo(ExamKind.HOMEWORK);
            assertThat(hw.getLessonId()).isEqualTo(lessonId);
            assertThat(hw.getStatus()).isEqualTo(ExamStatus.DRAFT);
            assertThat(hw.getMaxAttempts()).isEqualTo(3);
            assertThat(hw.getResultPolicy()).isEqualTo(ExamResultPolicy.IMMEDIATE);
            assertThat(hw.isShuffleQuestions()).isTrue();
            assertThat(hw.getTotalMarks()).isEqualByComparingTo("10.00");
            assertThat(hw.resolveWindowState(FIXED_NOW)).isEqualTo(ExamWindowState.OPEN);
        }

        @Test
        @DisplayName("Rejects Homework without lessonId or AFTER_CLOSE without due date")
        void rejectsInvalidHomeworkConfig() {
            assertThatThrownBy(() -> Exam.createHomework(
                    teacherId, courseId, null, authorId,
                    "واجب بدون درس", null, null, null, null, 2, ExamResultPolicy.IMMEDIATE, false, BigDecimal.TEN, FIXED_NOW))
                    .isInstanceOf(BusinessException.class)
                    .extracting(ex -> ((BusinessException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.ASSESSMENT_CONFIG_INVALID);

            assertThatThrownBy(() -> Exam.createHomework(
                    teacherId, courseId, lessonId, authorId,
                    "واجب بدون موعد إغلاق", null, null, null, null, 2, ExamResultPolicy.AFTER_CLOSE, false, BigDecimal.TEN, FIXED_NOW))
                    .isInstanceOf(BusinessException.class)
                    .extracting(ex -> ((BusinessException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.ASSESSMENT_CONFIG_INVALID);
        }
    }

    @Nested
    @DisplayName("2. Scheduled Exam Configuration & Edge Dates (ASM-004, BR-06)")
    class ScheduledExamEdgeDateTests {

        @Test
        @DisplayName("Accepts valid Exam when durationMin equals exact window length (edge boundary)")
        void acceptsExactDurationMatchingWindow() {
            Instant startsAt = FIXED_NOW.plus(1, ChronoUnit.HOURS);
            Instant endsAt = startsAt.plus(60, ChronoUnit.MINUTES);

            Exam exam = Exam.createExam(
                    teacherId, courseId, null, authorId,
                    "امتحان نصف الترم", "ممنوع الغش",
                    startsAt, endsAt, 60, 1, ExamResultPolicy.AFTER_CLOSE, true, new BigDecimal("50.00"), FIXED_NOW);

            assertThat(exam.getKind()).isEqualTo(ExamKind.EXAM);
            assertThat(exam.getDurationMin()).isEqualTo(60);
            assertThat(exam.getMaxAttempts()).isEqualTo(1);
            assertThat(exam.getTotalMarks()).isEqualByComparingTo("50.00");

            // Exact boundary window states
            assertThat(exam.resolveWindowState(startsAt.minusSeconds(1))).isEqualTo(ExamWindowState.UPCOMING);
            assertThat(exam.resolveWindowState(startsAt)).isEqualTo(ExamWindowState.OPEN);
            assertThat(exam.resolveWindowState(endsAt.minusSeconds(1))).isEqualTo(ExamWindowState.OPEN);
            assertThat(exam.resolveWindowState(endsAt)).isEqualTo(ExamWindowState.CLOSED);
        }

        @Test
        @DisplayName("Rejects edge date violations: duration > window, endsAt == startsAt, endsAt < startsAt, endsAt in past, missing BR-06 fields")
        void rejectsEdgeDateViolations() {
            Instant startsAt = FIXED_NOW.plus(1, ChronoUnit.HOURS);
            Instant endsAt = startsAt.plus(60, ChronoUnit.MINUTES);

            // duration 61m > 60m window
            assertThatThrownBy(() -> Exam.createExam(
                    teacherId, courseId, null, authorId, "Exam", null,
                    startsAt, endsAt, 61, 1, ExamResultPolicy.IMMEDIATE, false, BigDecimal.TEN, FIXED_NOW))
                    .isInstanceOf(BusinessException.class)
                    .extracting(ex -> ((BusinessException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.ASSESSMENT_CONFIG_INVALID);

            // endsAt == startsAt
            assertThatThrownBy(() -> Exam.createExam(
                    teacherId, courseId, null, authorId, "Exam", null,
                    startsAt, startsAt, 10, 1, ExamResultPolicy.IMMEDIATE, false, BigDecimal.TEN, FIXED_NOW))
                    .isInstanceOf(BusinessException.class)
                    .extracting(ex -> ((BusinessException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.ASSESSMENT_CONFIG_INVALID);

            // endsAt < startsAt
            assertThatThrownBy(() -> Exam.createExam(
                    teacherId, courseId, null, authorId, "Exam", null,
                    endsAt, startsAt, 10, 1, ExamResultPolicy.IMMEDIATE, false, BigDecimal.TEN, FIXED_NOW))
                    .isInstanceOf(BusinessException.class)
                    .extracting(ex -> ((BusinessException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.ASSESSMENT_CONFIG_INVALID);

            // endsAt already in the past (or equal to now)
            assertThatThrownBy(() -> Exam.createExam(
                    teacherId, courseId, null, authorId, "Exam", null,
                    FIXED_NOW.minus(2, ChronoUnit.HOURS), FIXED_NOW, 30, 1, ExamResultPolicy.IMMEDIATE, false, BigDecimal.TEN, FIXED_NOW))
                    .isInstanceOf(BusinessException.class)
                    .extracting(ex -> ((BusinessException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.ASSESSMENT_CONFIG_INVALID);

            // Missing durationMin on EXAM (BR-06)
            assertThatThrownBy(() -> Exam.createExam(
                    teacherId, courseId, null, authorId, "Exam", null,
                    startsAt, endsAt, null, 1, ExamResultPolicy.IMMEDIATE, false, BigDecimal.TEN, FIXED_NOW))
                    .isInstanceOf(BusinessException.class)
                    .extracting(ex -> ((BusinessException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.ASSESSMENT_CONFIG_INVALID);

            // Negative marks or maxAttempts > 20
            assertThatThrownBy(() -> Exam.createExam(
                    teacherId, courseId, null, authorId, "Exam", null,
                    startsAt, endsAt, 30, 1, ExamResultPolicy.IMMEDIATE, false, new BigDecimal("-1.00"), FIXED_NOW))
                    .isInstanceOf(BusinessException.class)
                    .extracting(ex -> ((BusinessException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.ASSESSMENT_CONFIG_INVALID);

            assertThatThrownBy(() -> Exam.createExam(
                    teacherId, courseId, null, authorId, "Exam", null,
                    startsAt, endsAt, 30, 21, ExamResultPolicy.IMMEDIATE, false, BigDecimal.TEN, FIXED_NOW))
                    .isInstanceOf(BusinessException.class)
                    .extracting(ex -> ((BusinessException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.ASSESSMENT_CONFIG_INVALID);
        }
    }

    @Nested
    @DisplayName("3. Answer Visibility Policy & Frozen State Guards")
    class AnswerPolicyAndFrozenTests {

        @Test
        @DisplayName("Evaluates IMMEDIATE, AFTER_CLOSE, and MANUAL answer policies strictly against submission, close time, and release")
        void answerVisibilityPoliciesWorkStrictly() {
            Instant closeTime = FIXED_NOW.plus(2, ChronoUnit.HOURS);

            // Never visible before submission under any policy
            assertThat(ExamResultPolicy.IMMEDIATE.canShowAnswersAndResultToStudent(false, closeTime, FIXED_NOW, FIXED_NOW)).isFalse();
            assertThat(ExamResultPolicy.AFTER_CLOSE.canShowAnswersAndResultToStudent(false, closeTime, FIXED_NOW, closeTime.plusSeconds(10))).isFalse();
            assertThat(ExamResultPolicy.MANUAL.canShowAnswersAndResultToStudent(false, closeTime, FIXED_NOW, closeTime.plusSeconds(10))).isFalse();

            // IMMEDIATE: visible right after submit
            assertThat(ExamResultPolicy.IMMEDIATE.canShowAnswersAndResultToStudent(true, closeTime, null, FIXED_NOW)).isTrue();

            // AFTER_CLOSE: hidden before closeTime, visible at/after closeTime
            assertThat(ExamResultPolicy.AFTER_CLOSE.canShowAnswersAndResultToStudent(true, closeTime, null, closeTime.minusSeconds(1))).isFalse();
            assertThat(ExamResultPolicy.AFTER_CLOSE.canShowAnswersAndResultToStudent(true, closeTime, null, closeTime)).isTrue();

            // MANUAL: hidden even after closeTime until resultsReleasedAt != null
            assertThat(ExamResultPolicy.MANUAL.canShowAnswersAndResultToStudent(true, closeTime, null, closeTime.plus(1, ChronoUnit.DAYS))).isFalse();
            assertThat(ExamResultPolicy.MANUAL.canShowAnswersAndResultToStudent(true, closeTime, FIXED_NOW, FIXED_NOW)).isTrue();
        }

        @Test
        @DisplayName("Archived assessment rejects further configuration updates (BR-07)")
        void archivedAssessmentRejectsUpdates() {
            Exam hw = Exam.createHomework(
                    teacherId, courseId, lessonId, authorId,
                    "واجب", null, null, null, null, 3, ExamResultPolicy.IMMEDIATE, false, BigDecimal.TEN, FIXED_NOW);
            hw.archive();

            assertThatThrownBy(() -> hw.updateConfiguration(
                    lessonId, "تعديل بعد الأرشفة", null, null, null, null, 3, ExamResultPolicy.IMMEDIATE, false, BigDecimal.TEN, FIXED_NOW))
                    .isInstanceOf(BusinessException.class)
                    .extracting(ex -> ((BusinessException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.ASSESSMENT_STATE_INVALID);
        }
    }
}
