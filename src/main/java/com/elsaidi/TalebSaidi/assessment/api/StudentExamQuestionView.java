package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.domain.QuestionType;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Student-facing view of an assessment question during an active attempt or review (ASM-005, ASM-007).
 *
 * <p><strong>Security invariant:</strong> Explanation is omitted during exam taking,
 * and options do not include answer key markers.</p>
 */
public record StudentExamQuestionView(
        Long id,
        UUID examId,
        QuestionType type,
        String text,
        String imageKey,
        BigDecimal marks,
        int sortOrder,
        List<StudentExamQuestionOptionView> options
) {}
