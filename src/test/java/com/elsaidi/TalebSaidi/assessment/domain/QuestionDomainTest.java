package com.elsaidi.TalebSaidi.assessment.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("ASM-001: Question Domain Model, Validation, Scoring Metadata & Explanation Policy Unit Tests")
class QuestionDomainTest {

    private final UUID teacherId = UUID.randomUUID();
    private final UUID authorId = UUID.randomUUID();

    @Nested
    @DisplayName("1. Valid Question Creation & Scoring Metadata Across All 4 Types")
    class CreationAndScoringTests {

        @Test
        @DisplayName("MCQ_SINGLE: creates valid question with 2..6 options, exact 1 correct, and EXACT_SINGLE_MATCH metadata")
        void createsValidMcqSingle() {
            Question q = Question.create(
                    teacherId,
                    authorId,
                    QuestionType.MCQ_SINGLE,
                    "ما هي وحدة قياس شدة التيار الكهربائي؟",
                    "questions/physics/current.png",
                    new BigDecimal("2.5"),
                    "شدة التيار تقاس بالأمبير طبقاً للنظام الدولي.",
                    ExplanationPolicy.AFTER_RESULTS_RELEASE,
                    "الكهربية التيارية",
                    "فيزياء",
                    QuestionDifficulty.EASY,
                    List.of("  Physics ", "ELECTRICITY", "physics", "  "),
                    List.of(
                            new QuestionOptionDraft("الفولت", false, 2),
                            new QuestionOptionDraft("الأمبير", true, 0),
                            new QuestionOptionDraft("الأوم", false, 1)
                    )
            );

            assertThat(q.getMarks()).isEqualByComparingTo("2.50");
            assertThat(q.getStatus()).isEqualTo(QuestionStatus.ACTIVE);
            assertThat(q.getTags()).containsExactly("physics", "electricity");
            // Options normalized to contiguous sortOrder 0..N-1 after sorting by draft sortOrder
            assertThat(q.getOptions()).hasSize(3);
            assertThat(q.getOptions().get(0).getText()).isEqualTo("الأمبير");
            assertThat(q.getOptions().get(0).getSortOrder()).isEqualTo(0);
            assertThat(q.getOptions().get(0).isCorrect()).isTrue();

            QuestionScoringMetadata meta = q.getScoringMetadata();
            assertThat(meta.questionType()).isEqualTo(QuestionType.MCQ_SINGLE);
            assertThat(meta.scoringMode()).isEqualTo(ScoringMode.EXACT_SINGLE_MATCH);
            assertThat(meta.autoGradable()).isTrue();
            assertThat(meta.requiresManualGrading()).isFalse();
            assertThat(meta.optionCount()).isEqualTo(3);
            assertThat(meta.correctOptionCount()).isEqualTo(1);
            assertThat(meta.maxMarks()).isEqualByComparingTo("2.50");
        }

        @Test
        @DisplayName("MCQ_MULTI: supports multiple correct answers and computes EXACT_MULTI_MATCH metadata")
        void createsValidMcqMulti() {
            Question q = Question.create(
                    teacherId, authorId, QuestionType.MCQ_MULTI,
                    "اختر جميع العناصر الانتقالية من الآتي:", null, new BigDecimal("4.00"),
                    "الحديد والنحاس من السلسلة الانتقالية الأولى.", ExplanationPolicy.AFTER_SUBMISSION,
                    "العناصر الانتقالية", "كيمياء", QuestionDifficulty.MEDIUM,
                    List.of("chemistry"),
                    List.of(
                            new QuestionOptionDraft("الحديد (Fe)", true),
                            new QuestionOptionDraft("الصوديوم (Na)", false),
                            new QuestionOptionDraft("النحاس (Cu)", true),
                            new QuestionOptionDraft("الكالسيوم (Ca)", false)
                    )
            );

            QuestionScoringMetadata meta = q.getScoringMetadata();
            assertThat(meta.scoringMode()).isEqualTo(ScoringMode.EXACT_MULTI_MATCH);
            assertThat(meta.autoGradable()).isTrue();
            assertThat(meta.correctOptionCount()).isEqualTo(2);
            assertThat(meta.optionCount()).isEqualTo(4);
        }

        @Test
        @DisplayName("TRUE_FALSE: accepts exactly 2 options with 1 correct and EXACT_SINGLE_MATCH metadata")
        void createsValidTrueFalse() {
            Question q = Question.create(
                    teacherId, authorId, QuestionType.TRUE_FALSE,
                    "تزداد المقاومة الكهربائية لسلك معدني بزيادة درجة حرارته.", null, new BigDecimal("1.00"),
                    "بزيادة درجة الحرارة تزداد سعة اهتزاز الجزيئات.", ExplanationPolicy.AFTER_RESULTS_RELEASE,
                    "المقاومة", "فيزياء", QuestionDifficulty.EASY,
                    null,
                    List.of(
                            new QuestionOptionDraft("صح", true),
                            new QuestionOptionDraft("خطأ", false)
                    )
            );

            assertThat(q.getScoringMetadata().scoringMode()).isEqualTo(ScoringMode.EXACT_SINGLE_MATCH);
            assertThat(q.getScoringMetadata().optionCount()).isEqualTo(2);
            assertThat(q.getScoringMetadata().correctOptionCount()).isEqualTo(1);
        }

        @Test
        @DisplayName("ESSAY: accepts 0 options, requires manual grading, and computes MANUAL_RUBRIC metadata")
        void createsValidEssay() {
            Question q = Question.create(
                    teacherId, authorId, QuestionType.ESSAY,
                    "اشرح تجربة رذرفورد وما النتائج التي توصل إليها.", null, new BigDecimal("5.00"),
                    "نموذج إجابة المصحح: معظم الذرة فراغ وتتركز الكتلة في النواة.", ExplanationPolicy.NEVER,
                    "بنية الذرة", "كيمياء", QuestionDifficulty.HARD,
                    List.of("atomic-structure"),
                    List.of()
            );

            QuestionScoringMetadata meta = q.getScoringMetadata();
            assertThat(meta.scoringMode()).isEqualTo(ScoringMode.MANUAL_RUBRIC);
            assertThat(meta.autoGradable()).isFalse();
            assertThat(meta.requiresManualGrading()).isTrue();
            assertThat(meta.optionCount()).isZero();
            assertThat(meta.correctOptionCount()).isZero();
        }
    }

    @Nested
    @DisplayName("2. Validation Negative Boundaries")
    class ValidationNegativeTests {

        @Test
        @DisplayName("Rejects invalid option counts, missing/multiple correct keys, and duplicate options")
        void rejectsInvalidOptionConfigurations() {
            // MCQ_SINGLE with 0 correct options
            assertThatThrownBy(() -> Question.create(
                    teacherId, authorId, QuestionType.MCQ_SINGLE, "Prompt", null, BigDecimal.ONE,
                    null, null, null, null, null, null,
                    List.of(new QuestionOptionDraft("A", false), new QuestionOptionDraft("B", false))))
                    .isInstanceOf(BusinessException.class)
                    .extracting(ex -> ((BusinessException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.QUESTION_VALIDATION_FAILED);

            // MCQ_SINGLE with 2 correct options
            assertThatThrownBy(() -> Question.create(
                    teacherId, authorId, QuestionType.MCQ_SINGLE, "Prompt", null, BigDecimal.ONE,
                    null, null, null, null, null, null,
                    List.of(new QuestionOptionDraft("A", true), new QuestionOptionDraft("B", true))))
                    .isInstanceOf(BusinessException.class)
                    .extracting(ex -> ((BusinessException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.QUESTION_VALIDATION_FAILED);

            // TRUE_FALSE with 3 options
            assertThatThrownBy(() -> Question.create(
                    teacherId, authorId, QuestionType.TRUE_FALSE, "Prompt", null, BigDecimal.ONE,
                    null, null, null, null, null, null,
                    List.of(
                            new QuestionOptionDraft("صح", true),
                            new QuestionOptionDraft("خطأ", false),
                            new QuestionOptionDraft("ربما", false))))
                    .isInstanceOf(BusinessException.class)
                    .extracting(ex -> ((BusinessException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.QUESTION_VALIDATION_FAILED);

            // ESSAY with options
            assertThatThrownBy(() -> Question.create(
                    teacherId, authorId, QuestionType.ESSAY, "Essay prompt", null, BigDecimal.TEN,
                    null, null, null, null, null, null,
                    List.of(new QuestionOptionDraft("Unexpected", true))))
                    .isInstanceOf(BusinessException.class)
                    .extracting(ex -> ((BusinessException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.QUESTION_VALIDATION_FAILED);

            // Duplicate option text (case-insensitive)
            assertThatThrownBy(() -> Question.create(
                    teacherId, authorId, QuestionType.MCQ_SINGLE, "Prompt", null, BigDecimal.ONE,
                    null, null, null, null, null, null,
                    List.of(new QuestionOptionDraft("Option A", true), new QuestionOptionDraft("option a", false))))
                    .isInstanceOf(BusinessException.class)
                    .extracting(ex -> ((BusinessException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.QUESTION_VALIDATION_FAILED);
        }

        @Test
        @DisplayName("Rejects invalid marks, blank prompt, unsafe imageKey, and > 10 tags")
        void rejectsInvalidMarksImageAndTags() {
            // Marks <= 0
            assertThatThrownBy(() -> Question.create(
                    teacherId, authorId, QuestionType.ESSAY, "Prompt", null, BigDecimal.ZERO,
                    null, null, null, null, null, null, List.of()))
                    .isInstanceOf(BusinessException.class)
                    .extracting(ex -> ((BusinessException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.QUESTION_VALIDATION_FAILED);

            // Path traversal in imageKey
            assertThatThrownBy(() -> Question.create(
                    teacherId, authorId, QuestionType.ESSAY, "Prompt", "../etc/passwd", BigDecimal.ONE,
                    null, null, null, null, null, null, List.of()))
                    .isInstanceOf(BusinessException.class)
                    .extracting(ex -> ((BusinessException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.QUESTION_VALIDATION_FAILED);

            // More than 10 unique tags
            assertThatThrownBy(() -> Question.create(
                    teacherId, authorId, QuestionType.ESSAY, "Prompt", null, BigDecimal.ONE,
                    null, null, null, null, null,
                    List.of("t1", "t2", "t3", "t4", "t5", "t6", "t7", "t8", "t9", "t10", "t11"),
                    List.of()))
                    .isInstanceOf(BusinessException.class)
                    .extracting(ex -> ((BusinessException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.QUESTION_VALIDATION_FAILED);
        }
    }

    @Nested
    @DisplayName("3. Server-Side Answer Isolation, Explanation Policy & Lifecycle")
    class SecurityAndLifecycleTests {

        @Test
        @DisplayName("Student projection NEVER leaks isCorrect flags and strictly obeys ExplanationPolicy")
        void studentProjectionStripsAnswersAndEnforcesExplanationPolicy() {
            Question afterRelease = Question.create(
                    teacherId, authorId, QuestionType.TRUE_FALSE, "سؤال", null, BigDecimal.ONE,
                    "شرح الإجابة الصحيحة", ExplanationPolicy.AFTER_RESULTS_RELEASE,
                    null, null, QuestionDifficulty.MEDIUM, null,
                    List.of(new QuestionOptionDraft("صح", true), new QuestionOptionDraft("خطأ", false)));

            // Active attempt: explanation MUST be null
            StudentQuestionProjection duringAttempt = afterRelease.toStudentProjection();
            assertThat(duringAttempt.explanation()).isNull();
            assertThat(duringAttempt.options()).hasSize(2);
            // Submitted but results not released yet: explanation STILL null
            assertThat(afterRelease.toStudentReviewProjection(true, false).explanation()).isNull();
            // Submitted AND results released: explanation visible
            assertThat(afterRelease.toStudentReviewProjection(true, true).explanation()).isEqualTo("شرح الإجابة الصحيحة");

            // AFTER_SUBMISSION reveals upon submit even before release
            assertThat(ExplanationPolicy.AFTER_SUBMISSION.isVisibleToStudent(false, true)).isFalse();
            assertThat(ExplanationPolicy.AFTER_SUBMISSION.isVisibleToStudent(true, false)).isTrue();

            // NEVER hides explanation permanently from students
            assertThat(ExplanationPolicy.NEVER.isVisibleToStudent(true, true)).isFalse();

            // toString() redacts answer correctness
            assertThat(afterRelease.getOptions().get(0).toString()).contains("[REDACTED]");
        }

        @Test
        @DisplayName("Archive blocks updates until explicitly restored")
        void archiveAndRestoreLifecycle() {
            Question q = Question.create(
                    teacherId, authorId, QuestionType.ESSAY, "سؤال مقالي", null, new BigDecimal("5.00"),
                    null, ExplanationPolicy.NEVER, "الوحدة 1", "عربي", QuestionDifficulty.MEDIUM, null, List.of());

            q.archive();
            assertThat(q.isArchived()).isTrue();

            assertThatThrownBy(() -> q.update(
                    QuestionType.ESSAY, "تعديل غير مسموح", null, new BigDecimal("5.00"),
                    null, ExplanationPolicy.NEVER, null, null, QuestionDifficulty.MEDIUM, null, List.of()))
                    .isInstanceOf(BusinessException.class)
                    .extracting(ex -> ((BusinessException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.QUESTION_STATE_INVALID);

            q.restore();
            assertThat(q.isActive()).isTrue();
            q.update(QuestionType.ESSAY, "تعديل بعد الاستعادة", null, new BigDecimal("7.50"),
                    "نموذج إجابة", ExplanationPolicy.AFTER_RESULTS_RELEASE, "الوحدة 2", "عربي",
                    QuestionDifficulty.HARD, List.of("essay"), List.of());
            assertThat(q.getText()).isEqualTo("تعديل بعد الاستعادة");
            assertThat(q.getMarks()).isEqualByComparingTo("7.50");
        }
    }
}
