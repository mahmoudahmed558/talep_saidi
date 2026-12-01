package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.domain.QuestionDifficulty;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionStatus;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Authoring view of a Question Group in the teacher's Question Bank (Wave 06 — ISS-06).
 */
public record QuestionGroupView(
        UUID id,
        UUID teacherId,
        String name,
        String tag,
        String topic,
        QuestionType defaultType,
        QuestionDifficulty defaultDifficulty,
        BigDecimal defaultMarks,
        QuestionStatus status,
        long activeQuestionCount,
        Long version,
        UUID createdBy,
        Instant createdAt,
        Instant updatedAt
) {
}
