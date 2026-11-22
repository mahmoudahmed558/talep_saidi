package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.domain.QuestionType;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Teacher-facing view of a frozen assessment question snapshot with answers and explanations (ASM-005).
 */
public record TeacherExamQuestionView(
        Long id,
        UUID examId,
        UUID sourceQuestionId,
        QuestionType type,
        String text,
        String imageKey,
        BigDecimal marks,
        String explanation,
        int sortOrder,
        List<TeacherExamQuestionOptionView> options
) {}
