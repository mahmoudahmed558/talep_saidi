package com.elsaidi.TalebSaidi.assessment.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pure domain unit tests for ASM-013 (Auto-Grading Engine) and ASM-014 (Result & Explanation Disclosure Policies).
 */
class AutoGradingAndResultDisclosureDomainTest {

    private static final Instant NOW = Instant.parse("2026-11-22T12:00:00Z");

    @Nested
    @DisplayName("ASM-013: Auto-Grading Engine Table-Driven Tests")
    class AutoGradingEngineTableDrivenTests {

        @ParameterizedTest(name = "{0}")
        @MethodSource("mcqSingleCases")
        @DisplayName("MCQ_SINGLE grading table")
        void mcqSingleGrading(
                String scenario,
                Long correctOptionId,
                Long[] studentSelection,
                BigDecimal maxMarks,
                boolean expectedCorrect,
                BigDecimal expectedScore) {
            ExamQuestion question = createQuestionWithMockOptions(
                    101L,
                    QuestionType.MCQ_SINGLE,
                    maxMarks,
                    List.of(new OptionStub(1L, 1L == correctOptionId), new OptionStub(2L, 2L == correctOptionId), new OptionStub(3L, 3L == correctOptionId))
            );

            AutoGradingEngine.QuestionGradeResult result = AutoGradingEngine.gradeQuestion(question, studentSelection, NOW);

            assertThat(result.autoGraded()).isTrue();
            assertThat(result.isCorrect()).isEqualTo(expectedCorrect);
            assertThat(result.score()).isEqualByComparingTo(expectedScore);
            assertThat(result.gradedAt()).isEqualTo(NOW);
        }

        static Stream<Arguments> mcqSingleCases() {
            BigDecimal m = new BigDecimal("2.50");
            BigDecimal z = BigDecimal.ZERO.setScale(2);
            return Stream.of(
                    Arguments.of("Exact single match awards full marks", 2L, new Long[]{2L}, m, true, m),
                    Arguments.of("Wrong option selected receives zero", 2L, new Long[]{1L}, m, false, z),
                    Arguments.of("Multiple options selected for single-choice receives zero", 2L, new Long[]{1L, 2L}, m, false, z),
                    Arguments.of("Empty selection receives zero", 2L, new Long[]{}, m, false, z),
                    Arguments.of("Null selection receives zero", 2L, null, m, false, z),
                    Arguments.of("Array containing null and wrong option receives zero", 2L, new Long[]{null, 1L}, m, false, z),
                    Arguments.of("Duplicate of correct option normalized to single match awards full marks", 2L, new Long[]{2L, 2L}, m, true, m),
                    Arguments.of("Foreign option ID not in question receives zero", 2L, new Long[]{999L}, m, false, z)
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("trueFalseCases")
        @DisplayName("TRUE_FALSE grading table")
        void trueFalseGrading(
                String scenario,
                Long correctOptionId,
                Long[] studentSelection,
                BigDecimal maxMarks,
                boolean expectedCorrect,
                BigDecimal expectedScore) {
            ExamQuestion question = createQuestionWithMockOptions(
                    102L,
                    QuestionType.TRUE_FALSE,
                    maxMarks,
                    List.of(new OptionStub(10L, 10L == correctOptionId), new OptionStub(20L, 20L == correctOptionId))
            );

            AutoGradingEngine.QuestionGradeResult result = AutoGradingEngine.gradeQuestion(question, studentSelection, NOW);

            assertThat(result.autoGraded()).isTrue();
            assertThat(result.isCorrect()).isEqualTo(expectedCorrect);
            assertThat(result.score()).isEqualByComparingTo(expectedScore);
        }

        static Stream<Arguments> trueFalseCases() {
            BigDecimal m = new BigDecimal("1.50");
            BigDecimal z = BigDecimal.ZERO.setScale(2);
            return Stream.of(
                    Arguments.of("True selected when True is correct", 10L, new Long[]{10L}, m, true, m),
                    Arguments.of("False selected when True is correct receives zero", 10L, new Long[]{20L}, m, false, z),
                    Arguments.of("False selected when False is correct awards full marks", 20L, new Long[]{20L}, m, true, m),
                    Arguments.of("Empty selection receives zero", 10L, new Long[]{}, m, false, z),
                    Arguments.of("Both selected receives zero", 10L, new Long[]{10L, 20L}, m, false, z)
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("mcqMultiCases")
        @DisplayName("MCQ_MULTI grading table (all-or-nothing exact set match)")
        void mcqMultiGrading(
                String scenario,
                List<Long> correctIds,
                Long[] studentSelection,
                BigDecimal maxMarks,
                boolean expectedCorrect,
                BigDecimal expectedScore) {
            List<OptionStub> options = List.of(
                    new OptionStub(1L, correctIds.contains(1L)),
                    new OptionStub(2L, correctIds.contains(2L)),
                    new OptionStub(3L, correctIds.contains(3L)),
                    new OptionStub(4L, correctIds.contains(4L))
            );
            ExamQuestion question = createQuestionWithMockOptions(103L, QuestionType.MCQ_MULTI, maxMarks, options);

            AutoGradingEngine.QuestionGradeResult result = AutoGradingEngine.gradeQuestion(question, studentSelection, NOW);

            assertThat(result.autoGraded()).isTrue();
            assertThat(result.isCorrect()).isEqualTo(expectedCorrect);
            assertThat(result.score()).isEqualByComparingTo(expectedScore);
        }

        static Stream<Arguments> mcqMultiCases() {
            BigDecimal m = new BigDecimal("4.00");
            BigDecimal z = BigDecimal.ZERO.setScale(2);
            List<Long> correct13 = List.of(1L, 3L);
            return Stream.of(
                    Arguments.of("Exact set match awards full marks", correct13, new Long[]{1L, 3L}, m, true, m),
                    Arguments.of("Reversed order match awards full marks", correct13, new Long[]{3L, 1L}, m, true, m),
                    Arguments.of("Duplicates in student array normalized to match awards full marks", correct13, new Long[]{1L, 1L, 3L, 3L}, m, true, m),
                    Arguments.of("Partial selection missing an answer receives zero", correct13, new Long[]{1L}, m, false, z),
                    Arguments.of("Partial selection with an extra wrong option receives zero", correct13, new Long[]{1L, 2L}, m, false, z),
                    Arguments.of("All correct plus one wrong receives zero", correct13, new Long[]{1L, 2L, 3L}, m, false, z),
                    Arguments.of("Completely wrong options receives zero", correct13, new Long[]{2L, 4L}, m, false, z),
                    Arguments.of("Empty selection receives zero", correct13, new Long[]{}, m, false, z),
                    Arguments.of("Null array receives zero", correct13, null, m, false, z)
            );
        }

        @Test
        @DisplayName("ESSAY question is excluded from auto-grading (isCorrect=null, score=null)")
        void essayQuestionExcludedFromAutoGrading() {
            ExamQuestion essay = createQuestionWithMockOptions(104L, QuestionType.ESSAY, new BigDecimal("5.00"), List.of());

            AutoGradingEngine.QuestionGradeResult resultWithAnswer = AutoGradingEngine.gradeQuestion(essay, new Long[]{1L}, NOW);
            assertThat(resultWithAnswer.autoGraded()).isFalse();
            assertThat(resultWithAnswer.isCorrect()).isNull();
            assertThat(resultWithAnswer.score()).isNull();
            assertThat(resultWithAnswer.gradedAt()).isNull();

            AutoGradingEngine.QuestionGradeResult resultWithoutAnswer = AutoGradingEngine.gradeQuestion(essay, null, NOW);
            assertThat(resultWithoutAnswer.autoGraded()).isFalse();
            assertThat(resultWithoutAnswer.isCorrect()).isNull();
            assertThat(resultWithoutAnswer.score()).isNull();
        }

        @Test
        @DisplayName("gradeAttempt on pure objective exam computes autoScore and finalScore with GRADED status")
        void gradeAttemptPureObjective() {
            ExamQuestion q1 = createQuestionWithMockOptions(1L, QuestionType.MCQ_SINGLE, new BigDecimal("2.50"), List.of(new OptionStub(11L, true), new OptionStub(12L, false)));
            ExamQuestion q2 = createQuestionWithMockOptions(2L, QuestionType.TRUE_FALSE, new BigDecimal("1.50"), List.of(new OptionStub(21L, true), new OptionStub(22L, false)));
            ExamQuestion q3 = createQuestionWithMockOptions(3L, QuestionType.MCQ_MULTI, new BigDecimal("4.00"), List.of(new OptionStub(31L, true), new OptionStub(32L, true), new OptionStub(33L, false)));

            List<ExamQuestion> questions = List.of(q1, q2, q3);

            // Student answered q1 correctly, q2 incorrectly, q3 correctly
            Map<String, Object> draft = Map.of(
                    "1", Map.of("o", List.of(11L)),
                    "2", Map.of("o", List.of(22L)),
                    "3", Map.of("o", List.of(31L, 32L))
            );

            AutoGradingEngine.AttemptGradeSummary summary = AutoGradingEngine.gradeAttempt(questions, draft, NOW);

            assertThat(summary.hasEssay()).isFalse();
            assertThat(summary.targetStatus()).isEqualTo(ExamAttemptStatus.GRADED);
            assertThat(summary.autoScore()).isEqualByComparingTo(new BigDecimal("6.50"));
            assertThat(summary.finalScore()).isEqualByComparingTo(new BigDecimal("6.50"));
            assertThat(summary.questionGrades()).hasSize(3);
            assertThat(summary.questionGrades().get(1L).isCorrect()).isTrue();
            assertThat(summary.questionGrades().get(1L).score()).isEqualByComparingTo(new BigDecimal("2.50"));
            assertThat(summary.questionGrades().get(2L).isCorrect()).isFalse();
            assertThat(summary.questionGrades().get(2L).score()).isEqualByComparingTo(BigDecimal.ZERO);
            assertThat(summary.questionGrades().get(3L).isCorrect()).isTrue();
            assertThat(summary.questionGrades().get(3L).score()).isEqualByComparingTo(new BigDecimal("4.00"));
        }

        @Test
        @DisplayName("gradeAttempt on mixed exam routes attempt to PENDING_MANUAL and leaves finalScore NULL")
        void gradeAttemptMixedExam() {
            ExamQuestion mcq = createQuestionWithMockOptions(1L, QuestionType.MCQ_SINGLE, new BigDecimal("3.00"), List.of(new OptionStub(11L, true), new OptionStub(12L, false)));
            ExamQuestion essay = createQuestionWithMockOptions(2L, QuestionType.ESSAY, new BigDecimal("7.00"), List.of());

            List<ExamQuestion> questions = List.of(mcq, essay);
            Map<String, Object> draft = Map.of(
                    "1", Map.of("o", List.of(11L)),
                    "2", Map.of("t", "Essay answer submitted by student")
            );

            AutoGradingEngine.AttemptGradeSummary summary = AutoGradingEngine.gradeAttempt(questions, draft, NOW);

            assertThat(summary.hasEssay()).isTrue();
            assertThat(summary.targetStatus()).isEqualTo(ExamAttemptStatus.PENDING_MANUAL);
            assertThat(summary.autoScore()).isEqualByComparingTo(new BigDecimal("3.00"));
            assertThat(summary.finalScore()).isNull(); // Pending manual grading
            assertThat(summary.questionGrades().get(1L).isCorrect()).isTrue();
            assertThat(summary.questionGrades().get(2L).autoGraded()).isFalse();
            assertThat(summary.questionGrades().get(2L).score()).isNull();
            assertThat(summary.questionGrades().get(2L).isCorrect()).isNull();
        }
    }

    @Nested
    @DisplayName("ASM-014: ExamResultPolicy and ExplanationPolicy Verification")
    class ResultAndExplanationPolicyTests {

        private final Instant startsAt = Instant.parse("2026-11-22T10:00:00Z");
        private final Instant endsAt = Instant.parse("2026-11-22T12:00:00Z");
        private final Instant beforeClose = Instant.parse("2026-11-22T11:30:00Z");
        private final Instant atClose = Instant.parse("2026-11-22T12:00:00Z");
        private final Instant afterClose = Instant.parse("2026-11-22T12:05:00Z");
        private final Instant manualReleaseTime = Instant.parse("2026-11-22T11:45:00Z");

        @Test
        @DisplayName("IMMEDIATE policy shows results immediately upon submission, but never before")
        void immediatePolicy() {
            ExamResultPolicy policy = ExamResultPolicy.IMMEDIATE;

            // Before submit -> hidden
            assertThat(policy.canShowAnswersAndResultToStudent(false, endsAt, null, beforeClose)).isFalse();

            // After submit -> visible at all times
            assertThat(policy.canShowAnswersAndResultToStudent(true, endsAt, null, beforeClose)).isTrue();
            assertThat(policy.canShowAnswersAndResultToStudent(true, endsAt, null, afterClose)).isTrue();
        }

        @Test
        @DisplayName("AFTER_CLOSE policy hides results before window closes, unless manual release is published")
        void afterClosePolicy() {
            ExamResultPolicy policy = ExamResultPolicy.AFTER_CLOSE;

            // Before submit -> hidden
            assertThat(policy.canShowAnswersAndResultToStudent(false, endsAt, null, afterClose)).isFalse();

            // Submitted but window still open -> hidden
            assertThat(policy.canShowAnswersAndResultToStudent(true, endsAt, null, beforeClose)).isFalse();

            // Submitted and window closed -> visible
            assertThat(policy.canShowAnswersAndResultToStudent(true, endsAt, null, atClose)).isTrue();
            assertThat(policy.canShowAnswersAndResultToStudent(true, endsAt, null, afterClose)).isTrue();

            // Submitted, window still open, but teacher explicitly released results -> visible early!
            assertThat(policy.canShowAnswersAndResultToStudent(true, endsAt, manualReleaseTime, beforeClose)).isTrue();
        }

        @Test
        @DisplayName("MANUAL policy hides results indefinitely until teacher explicitly releases them")
        void manualPolicy() {
            ExamResultPolicy policy = ExamResultPolicy.MANUAL;

            // Before submit -> hidden
            assertThat(policy.canShowAnswersAndResultToStudent(false, endsAt, manualReleaseTime, afterClose)).isFalse();

            // Submitted, window closed, but teacher hasn't released -> still hidden!
            assertThat(policy.canShowAnswersAndResultToStudent(true, endsAt, null, afterClose)).isFalse();

            // Submitted and teacher released -> visible
            assertThat(policy.canShowAnswersAndResultToStudent(true, endsAt, manualReleaseTime, beforeClose)).isTrue();
            assertThat(policy.canShowAnswersAndResultToStudent(true, endsAt, manualReleaseTime, afterClose)).isTrue();
        }

        @Test
        @DisplayName("ExplanationPolicy enforces correct visibility matrix")
        void explanationPolicyMatrix() {
            // AFTER_SUBMISSION
            assertThat(ExplanationPolicy.AFTER_SUBMISSION.isVisibleToStudent(false, false)).isFalse();
            assertThat(ExplanationPolicy.AFTER_SUBMISSION.isVisibleToStudent(false, true)).isFalse();
            assertThat(ExplanationPolicy.AFTER_SUBMISSION.isVisibleToStudent(true, false)).isTrue();
            assertThat(ExplanationPolicy.AFTER_SUBMISSION.isVisibleToStudent(true, true)).isTrue();

            // AFTER_RESULTS_RELEASE
            assertThat(ExplanationPolicy.AFTER_RESULTS_RELEASE.isVisibleToStudent(false, true)).isFalse();
            assertThat(ExplanationPolicy.AFTER_RESULTS_RELEASE.isVisibleToStudent(true, false)).isFalse();
            assertThat(ExplanationPolicy.AFTER_RESULTS_RELEASE.isVisibleToStudent(true, true)).isTrue();

            // NEVER
            assertThat(ExplanationPolicy.NEVER.isVisibleToStudent(false, false)).isFalse();
            assertThat(ExplanationPolicy.NEVER.isVisibleToStudent(true, false)).isFalse();
            assertThat(ExplanationPolicy.NEVER.isVisibleToStudent(true, true)).isFalse();
        }

        @Test
        @DisplayName("Exam.releaseResults allows PUBLISHED or ARCHIVED exams and is idempotent")
        void examReleaseResultsLifecycle() {
            UUID teacherId = UUID.randomUUID();
            UUID courseId = UUID.randomUUID();
            Instant testNow = Instant.now();
            Instant testStartsAt = testNow.minusSeconds(3600);
            Instant testEndsAt = testNow.plusSeconds(7200);

            Exam exam = Exam.createHomework(
                    teacherId, courseId, UUID.randomUUID(), teacherId, "Homework", "Do HW",
                    testStartsAt, testEndsAt, 60, 3, ExamResultPolicy.MANUAL, false, new BigDecimal("10.00"), testNow
            );

            // In DRAFT -> releaseResults rejected
            assertThatThrownBy(() -> exam.releaseResults(teacherId, testNow))
                    .isInstanceOf(BusinessException.class)
                    .matches(e -> ((BusinessException) e).getErrorCode() == ErrorCode.ASSESSMENT_STATE_INVALID);

            // Publish exam
            exam.approveAndPublish(teacherId, testNow, 5);
            assertThat(exam.getResultsReleasedAt()).isNull();

            // Release results
            exam.releaseResults(teacherId, testNow);
            assertThat(exam.getResultsReleasedAt()).isEqualTo(testNow.truncatedTo(java.time.temporal.ChronoUnit.MICROS));

            // Repeat call is idempotent and preserves original timestamp
            Instant later = testNow.plusSeconds(300);
            exam.releaseResults(teacherId, later);
            assertThat(exam.getResultsReleasedAt()).isEqualTo(testNow.truncatedTo(java.time.temporal.ChronoUnit.MICROS));
        }
    }

    // ==================== Test Helpers ====================

    private record OptionStub(Long id, boolean correct) {}

    private static ExamQuestion createQuestionWithMockOptions(
            Long id,
            QuestionType type,
            BigDecimal marks,
            List<OptionStub> optionStubs) {
        try {
            Question questionBank = Question.create(
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    type,
                    "Question " + id,
                    null,
                    marks,
                    "Model Explanation " + id,
                    ExplanationPolicy.AFTER_RESULTS_RELEASE,
                    "General",
                    "Subject",
                    QuestionDifficulty.MEDIUM,
                    List.of(),
                    optionStubs.stream()
                            .map(s -> new QuestionOptionDraft("Option " + s.id(), s.correct(), (int) (long) s.id()))
                            .toList()
            );

            ExamQuestion eq = ExamQuestion.fromQuestion(UUID.randomUUID(), questionBank, marks, 1);

            // Reflection to assign specific IDs to question and options for deterministic tests
            Field qIdField = ExamQuestion.class.getDeclaredField("id");
            qIdField.setAccessible(true);
            qIdField.set(eq, id);

            if (eq.getOptions() != null && optionStubs != null) {
                for (int i = 0; i < Math.min(eq.getOptions().size(), optionStubs.size()); i++) {
                    ExamQuestionOption opt = eq.getOptions().get(i);
                    Field optIdField = ExamQuestionOption.class.getDeclaredField("id");
                    optIdField.setAccessible(true);
                    optIdField.set(opt, optionStubs.get(i).id());
                }
            }
            return eq;
        } catch (Exception e) {
            throw new RuntimeException("Failed to construct mock ExamQuestion", e);
        }
    }
}
