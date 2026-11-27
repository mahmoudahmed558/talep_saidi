package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.domain.QuestionType;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.util.List;

/**
 * Question result projection for student review (ASM-014).
 *
 * <p>Contains the student's submission, and — strictly when {@code solutionsAvailable} is {@code true} —
 * the awarded score, correct status, revealed options, and explanation permitted by
 * {@link com.elsaidi.TalebSaidi.assessment.domain.ExplanationPolicy}.</p>
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record StudentExamQuestionResultView(
        Long examQuestionId,
        QuestionType type,
        String text,
        String imageKey,
        BigDecimal marks,
        BigDecimal awardedScore,
        Boolean correct,
        List<Long> selectedOptionIds,
        String answerText,
        String answerImageKey,
        List<StudentExamResultOptionView> options,
        String explanation,
        String feedback
) {}
