package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.domain.ExplanationPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionDifficulty;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionScoringMetadata;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionStatus;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Teacher/moderator authoring view of a Question Bank item (ASM-001, ASM-002).
 * Strictly restricted to authorized teacher-space staff holding {@code QUESTION_WRITE}.
 */
public record QuestionView(
        UUID id,
        UUID teacherId,
        QuestionType type,
        String prompt,
        String imageKey,
        BigDecimal marks,
        String explanation,
        ExplanationPolicy explanationPolicy,
        String topic,
        String subject,
        QuestionDifficulty difficulty,
        List<String> tags,
        QuestionStatus status,
        Long version,
        UUID createdBy,
        Instant createdAt,
        Instant updatedAt,
        List<QuestionOptionView> options,
        QuestionScoringMetadata scoringMetadata
) {
}
