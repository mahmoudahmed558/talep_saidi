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
 * Teacher/moderator authoring view of a Question Bank item (ASM-001, ASM-002, Wave 04 ISS-08, Wave 06 ISS-06).
 */
public record QuestionView(
        UUID id,
        UUID teacherId,
        QuestionType type,
        String prompt,
        String imageKey,
        String imageUrl,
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
        QuestionScoringMetadata scoringMetadata,
        UUID groupId,
        String groupName
) {
    public QuestionView(
            UUID id,
            UUID teacherId,
            QuestionType type,
            String prompt,
            String imageKey,
            String imageUrl,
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
        this(id, teacherId, type, prompt, imageKey, imageUrl, marks, explanation, explanationPolicy, topic, subject,
                difficulty, tags, status, version, createdBy, createdAt, updatedAt, options, scoringMetadata, null, null);
    }

    public QuestionView(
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
        this(id, teacherId, type, prompt, imageKey, null, marks, explanation, explanationPolicy, topic, subject,
                difficulty, tags, status, version, createdBy, createdAt, updatedAt, options, scoringMetadata, null, null);
    }
}
