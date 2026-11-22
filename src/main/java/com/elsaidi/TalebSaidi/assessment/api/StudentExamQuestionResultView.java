package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.domain.QuestionType;

import java.math.BigDecimal;
import java.util.List;

/**
 * Question result projection for student review (ASM-014).
 *
 * <p>Contains the student's submission, awarded score, correct status, revealed options,
 * and explanation when permitted by {@link com.elsaidi.TalebSaidi.assessment.domain.ExplanationPolicy}.</p>
 */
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
