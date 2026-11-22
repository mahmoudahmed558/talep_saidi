package com.elsaidi.TalebSaidi.assessment.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Domain unit tests for question assembly (ASM-005), Copy-on-Add snapshot freeze (ASM-006, BR-07),
 * and review workflow/schedule enforcement state machine (ASM-007, BR-02, BR-06).
 */
class ExamLifecycleAndAssemblyDomainTest {

    private final UUID teacherId = UUID.randomUUID();
    private final UUID courseId = UUID.randomUUID();
    private final UUID lessonId = UUID.randomUUID();
    private final UUID createdBy = UUID.randomUUID();

    @Test
    @DisplayName("ASM-005: Copy-on-Add snapshot copies question data and answer choices faithfully")
    void copyOnAddCreatesFaithfulSnapshot() {
        Question source = Question.create(
                teacherId,
                createdBy,
                QuestionType.MCQ_SINGLE,
                "What is the capital of Egypt?",
                "img/cairo.png",
                new BigDecimal("5.00"),
                "Cairo is the capital",
                ExplanationPolicy.AFTER_RESULTS_RELEASE,
                "Geography",
                "General",
                QuestionDifficulty.EASY,
                List.of("egypt", "geography"),
                List.of(
                        new QuestionOptionDraft("Cairo", true, 0),
                        new QuestionOptionDraft("Alexandria", false, 1)
                )
        );

        UUID examId = UUID.randomUUID();
        ExamQuestion snapshot = ExamQuestion.fromQuestion(examId, source, new BigDecimal("10.00"), 1);

        assertThat(snapshot.getExamId()).isEqualTo(examId);
        assertThat(snapshot.getSourceQuestionId()).isEqualTo(source.getId());
        assertThat(snapshot.getText()).isEqualTo("What is the capital of Egypt?");
        assertThat(snapshot.getImageKey()).isEqualTo("img/cairo.png");
        assertThat(snapshot.getMarks()).isEqualByComparingTo("10.00"); // overridden marks
        assertThat(snapshot.getExplanation()).isEqualTo("Cairo is the capital");
        assertThat(snapshot.getSortOrder()).isEqualTo(1);
        assertThat(snapshot.getOptions()).hasSize(2);
        assertThat(snapshot.getOptions().get(0).getText()).isEqualTo("Cairo");
        assertThat(snapshot.getOptions().get(0).isCorrect()).isTrue();
        assertThat(snapshot.getOptions().get(1).getText()).isEqualTo("Alexandria");
        assertThat(snapshot.getOptions().get(1).isCorrect()).isFalse();

        // Option toString() must redact isCorrect
        assertThat(snapshot.getOptions().get(0).toString()).contains("correct=[REDACTED]");
    }

    @Test
    @DisplayName("ASM-005: Total marks recalculation updates marks on editable assessments and rejects invalid totals")
    void totalMarksRecalculationWorksOnEditableAssessments() {
        Exam homework = Exam.createHomework(
                teacherId, courseId, lessonId, createdBy,
                "Test HW", null, null, null, null, 3,
                ExamResultPolicy.IMMEDIATE, false, BigDecimal.ZERO, Instant.now()
        );

        homework.recalculateTotalMarks(new BigDecimal("25.50"), Instant.now());
        assertThat(homework.getTotalMarks()).isEqualByComparingTo("25.50");

        assertThatThrownBy(() -> homework.recalculateTotalMarks(new BigDecimal("-1.00"), Instant.now()))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ASSESSMENT_CONFIG_INVALID);
    }

    @Test
    @DisplayName("ASM-007 & BR-02: Review workflow transitions enforce PR-review rules and question prerequisites")
    void reviewWorkflowTransitionsEnforcePrReviewRules() {
        Instant now = Instant.now();
        Instant startsAt = now.plus(1, ChronoUnit.HOURS);
        Instant endsAt = now.plus(3, ChronoUnit.HOURS);

        Exam exam = Exam.createExam(
                teacherId, courseId, null, createdBy,
                "Final Exam", null, startsAt, endsAt, 60, 1,
                ExamResultPolicy.AFTER_CLOSE, true, new BigDecimal("100.00"), now
        );

        // 1. Submit for review fails if questionCount is 0
        assertThatThrownBy(() -> exam.submitForReview(createdBy, "Please review", now, 0))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ASSESSMENT_CONFIG_INVALID);

        // 2. Submit for review succeeds with >= 1 question
        exam.submitForReview(createdBy, "Please review", now, 5);
        assertThat(exam.getStatus()).isEqualTo(ExamStatus.PENDING_REVIEW);
        assertThat(exam.getReviewNote()).isEqualTo("Please review");

        // 3. Reject requires a non-blank note
        assertThatThrownBy(() -> exam.rejectReview(teacherId, "  ", now))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.REVIEW_NOTE_REQUIRED);

        exam.rejectReview(teacherId, "Question 3 needs revision", now);
        assertThat(exam.getStatus()).isEqualTo(ExamStatus.REJECTED);
        assertThat(exam.getReviewNote()).isEqualTo("Question 3 needs revision");

        // 4. Re-submit and approve/publish
        exam.submitForReview(createdBy, "Fixed question 3", now, 5);
        assertThat(exam.getStatus()).isEqualTo(ExamStatus.PENDING_REVIEW);

        exam.approveAndPublish(teacherId, now, 5);
        assertThat(exam.getStatus()).isEqualTo(ExamStatus.PUBLISHED);
        assertThat(exam.getApprovedBy()).isEqualTo(teacherId);

        // 5. Frozen assessment cannot be submitted or published again
        assertThatThrownBy(() -> exam.submitForReview(createdBy, "Try again", now, 5))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ASSESSMENT_STATE_INVALID);

        assertThatThrownBy(() -> exam.recalculateTotalMarks(new BigDecimal("50.00"), now))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ASSESSMENT_STATE_INVALID);
    }

    @Test
    @DisplayName("ASM-007 & BR-06: Schedule window boundaries strictly reject entry before startsAt and after endsAt")
    void scheduleWindowBoundariesStrictlyRejectEntry() {
        Instant now = Instant.parse("2027-01-01T12:00:00Z");
        Instant startsAt = Instant.parse("2027-01-01T10:00:00Z");
        Instant endsAt = Instant.parse("2027-01-01T14:00:00Z");

        Exam exam = Exam.createExam(
                teacherId, courseId, null, createdBy,
                "Midterm", null, startsAt, endsAt, 90, 1,
                ExamResultPolicy.IMMEDIATE, false, new BigDecimal("50.00"), now.minus(1, ChronoUnit.DAYS)
        );
        exam.approveAndPublish(teacherId, now.minus(1, ChronoUnit.DAYS), 5);

        // Exact timing checks
        // 1. Before startsAt (UPCOMING) -> entry rejected
        Instant beforeWindow = startsAt.minus(1, ChronoUnit.SECONDS);
        assertThat(exam.resolveWindowState(beforeWindow)).isEqualTo(ExamWindowState.UPCOMING);
        assertThatThrownBy(() -> exam.assertCanEnterAssessment(beforeWindow))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ASSESSMENT_WINDOW_CLOSED);

        // 2. Exactly at startsAt -> entry allowed
        assertThat(exam.resolveWindowState(startsAt)).isEqualTo(ExamWindowState.OPEN);
        exam.assertCanEnterAssessment(startsAt); // does not throw

        // 3. Inside window -> entry allowed
        assertThat(exam.resolveWindowState(now)).isEqualTo(ExamWindowState.OPEN);
        exam.assertCanEnterAssessment(now); // does not throw

        // 4. Exactly at endsAt -> CLOSED -> entry rejected
        assertThat(exam.resolveWindowState(endsAt)).isEqualTo(ExamWindowState.CLOSED);
        assertThatThrownBy(() -> exam.assertCanEnterAssessment(endsAt))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ASSESSMENT_WINDOW_CLOSED);

        // 5. After endsAt -> CLOSED -> entry rejected
        Instant afterWindow = endsAt.plus(1, ChronoUnit.SECONDS);
        assertThat(exam.resolveWindowState(afterWindow)).isEqualTo(ExamWindowState.CLOSED);
        assertThatThrownBy(() -> exam.assertCanEnterAssessment(afterWindow))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ASSESSMENT_WINDOW_CLOSED);
    }
}
