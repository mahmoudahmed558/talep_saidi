package com.elsaidi.TalebSaidi.assessment.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("ASM-010 & ASM-012: AttemptDraftCodec Validation, Out-of-Order Protection & Extraction Unit Tests")
class ExamAttemptSubmissionDomainTest {

    @Test
    @DisplayName("ASM-010: Validates and builds JSONB patch for MCQ_SINGLE, MCQ_MULTI, and ESSAY")
    void validatesAndBuildsPatch() throws Exception {
        ExamQuestion qSingle = makeQuestion(10L, QuestionType.MCQ_SINGLE, List.of(101L, 102L));
        ExamQuestion qMulti = makeQuestion(20L, QuestionType.MCQ_MULTI, List.of(201L, 202L, 203L));
        ExamQuestion qEssay = makeQuestion(30L, QuestionType.ESSAY, List.of());

        Map<Long, ExamQuestion> frozen = Map.of(10L, qSingle, 20L, qMulti, 30L, qEssay);
        Instant now = Instant.parse("2026-12-01T10:15:00Z");

        AttemptDraftCodec.DraftMergeResult res = AttemptDraftCodec.validateAndBuildPatch(
                frozen,
                Map.of(),
                List.of(
                        new AttemptDraftCodec.IncomingAnswer(10L, List.of(101L), null, null, 1L),
                        new AttemptDraftCodec.IncomingAnswer(20L, List.of(201L, 203L, 201L), null, null, 1L),
                        new AttemptDraftCodec.IncomingAnswer(30L, List.of(), "  إجابة مقالية دقيقة  ", "uploads/e1.jpg", 1L)
                ),
                now
        );

        assertThat(res.savedQuestionIds()).containsExactly(10L, 20L, 30L);
        assertThat(res.skippedOutOfOrderQuestionIds()).isEmpty();
        assertThat(res.jsonPatchToApply()).containsKeys("10", "20", "30");

        // Verify structured extraction deduplicated MCQ_MULTI options and trimmed essay text
        AttemptDraftCodec.ExtractedAnswer exSingle = AttemptDraftCodec.extractAnswer(qSingle, res.mergedFullDraft());
        assertThat(exSingle.selectedOptionIds()).containsExactly(101L);
        assertThat(exSingle.hasResponse()).isTrue();

        AttemptDraftCodec.ExtractedAnswer exMulti = AttemptDraftCodec.extractAnswer(qMulti, res.mergedFullDraft());
        assertThat(exMulti.selectedOptionIds()).containsExactly(201L, 203L);

        AttemptDraftCodec.ExtractedAnswer exEssay = AttemptDraftCodec.extractAnswer(qEssay, res.mergedFullDraft());
        assertThat(exEssay.selectedOptionIds()).isEmpty();
        assertThat(exEssay.answerText()).isEqualTo("إجابة مقالية دقيقة");
        assertThat(exEssay.answerImageKey()).isEqualTo("uploads/e1.jpg");
        assertThat(exEssay.hasResponse()).isTrue();
    }

    @Test
    @DisplayName("ASM-010: Out-of-order delayed packet (lower clientSeq) does NOT overwrite newer saved answer")
    void outOfOrderClientSeqDoesNotOverwriteNewerAnswer() throws Exception {
        ExamQuestion q1 = makeQuestion(10L, QuestionType.MCQ_SINGLE, List.of(101L, 102L));
        Map<Long, ExamQuestion> frozen = Map.of(10L, q1);

        // Newer seq=5 arrives FIRST with option 102
        AttemptDraftCodec.DraftMergeResult first = AttemptDraftCodec.validateAndBuildPatch(
                frozen,
                new LinkedHashMap<>(),
                List.of(new AttemptDraftCodec.IncomingAnswer(10L, List.of(102L), null, null, 5L)),
                Instant.parse("2026-12-01T10:15:05Z")
        );
        assertThat(first.savedQuestionIds()).containsExactly(10L);

        // Stale delayed seq=3 arrives LATER with option 101 -> MUST be skipped!
        AttemptDraftCodec.DraftMergeResult stale = AttemptDraftCodec.validateAndBuildPatch(
                frozen,
                first.mergedFullDraft(),
                List.of(new AttemptDraftCodec.IncomingAnswer(10L, List.of(101L), null, null, 3L)),
                Instant.parse("2026-12-01T10:15:06Z")
        );
        assertThat(stale.savedQuestionIds()).isEmpty();
        assertThat(stale.skippedOutOfOrderQuestionIds()).containsExactly(10L);
        assertThat(stale.jsonPatchToApply()).isEmpty();

        AttemptDraftCodec.ExtractedAnswer extracted = AttemptDraftCodec.extractAnswer(q1, stale.mergedFullDraft());
        assertThat(extracted.selectedOptionIds()).containsExactly(102L); // Newer answer preserved!

        // Duplicate seq=5 retry -> accepted idempotently
        AttemptDraftCodec.DraftMergeResult dup = AttemptDraftCodec.validateAndBuildPatch(
                frozen,
                stale.mergedFullDraft(),
                List.of(new AttemptDraftCodec.IncomingAnswer(10L, List.of(102L), null, null, 5L)),
                Instant.parse("2026-12-01T10:15:07Z")
        );
        assertThat(dup.savedQuestionIds()).containsExactly(10L);
        assertThat(dup.skippedOutOfOrderQuestionIds()).isEmpty();
    }

    @Test
    @DisplayName("ASM-010: Rejects foreign question IDs, foreign option IDs, multiple options on MCQ_SINGLE, and options on ESSAY")
    void rejectsInvalidQuestionsAndOptions() throws Exception {
        ExamQuestion qSingle = makeQuestion(10L, QuestionType.MCQ_SINGLE, List.of(101L, 102L));
        ExamQuestion qEssay = makeQuestion(30L, QuestionType.ESSAY, List.of());
        Map<Long, ExamQuestion> frozen = Map.of(10L, qSingle, 30L, qEssay);
        Instant now = Instant.parse("2026-12-01T10:15:00Z");

        // Foreign question ID
        assertThatThrownBy(() -> AttemptDraftCodec.validateAndBuildPatch(
                frozen, Map.of(), List.of(new AttemptDraftCodec.IncomingAnswer(999L, List.of(101L), null, null, 1L)), now))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        // Foreign option ID
        assertThatThrownBy(() -> AttemptDraftCodec.validateAndBuildPatch(
                frozen, Map.of(), List.of(new AttemptDraftCodec.IncomingAnswer(10L, List.of(9999L), null, null, 1L)), now))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        // 2 options on MCQ_SINGLE
        assertThatThrownBy(() -> AttemptDraftCodec.validateAndBuildPatch(
                frozen, Map.of(), List.of(new AttemptDraftCodec.IncomingAnswer(10L, List.of(101L, 102L), null, null, 1L)), now))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        // Option on ESSAY
        assertThatThrownBy(() -> AttemptDraftCodec.validateAndBuildPatch(
                frozen, Map.of(), List.of(new AttemptDraftCodec.IncomingAnswer(30L, List.of(101L), "text", null, 1L)), now))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    private ExamQuestion makeQuestion(Long qId, QuestionType type, List<Long> optIds) throws Exception {
        List<QuestionOptionDraft> drafts = new java.util.ArrayList<>();
        for (int i = 0; i < optIds.size(); i++) {
            drafts.add(new QuestionOptionDraft("Option " + i, i == 0, i));
        }
        Question source = Question.create(
                UUID.randomUUID(), UUID.randomUUID(), type, "سؤال اختباري " + qId, null,
                new BigDecimal("5.00"), null, ExplanationPolicy.AFTER_SUBMISSION,
                "عام", "فيزياء", QuestionDifficulty.MEDIUM, List.of(), drafts);
        ExamQuestion eq = ExamQuestion.fromQuestion(UUID.randomUUID(), source, new BigDecimal("5.00"), 0);
        setField(eq, "id", qId);
        for (int i = 0; i < optIds.size(); i++) {
            setField(eq.getOptions().get(i), "id", optIds.get(i));
        }
        return eq;
    }

    private static void setField(Object target, String fieldName, Object value) throws Exception {
        Field f = target.getClass().getDeclaredField(fieldName);
        f.setAccessible(true);
        f.set(target, value);
    }
}
