package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.domain.AnswerRevealPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.ExamResultPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.ScoreAggregationPolicy;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Request payload for updating configuration of a DRAFT/REJECTED homework or exam (ASM-003, ASM-004, Wave 05).
 */
public record UpdateAssessmentRequest(
        UUID lessonId,

        @NotBlank(message = "Assessment title must not be blank")
        @Size(max = 200, message = "Assessment title must not exceed 200 characters")
        String title,

        @Size(max = 5000, message = "Instructions must not exceed 5000 characters")
        String instructions,

        Instant startsAt,

        Instant endsAt,

        @Min(value = 1, message = "durationMin must be at least 1 minute")
        @Max(value = 600, message = "durationMin must not exceed 600 minutes")
        Integer durationMin,

        @Min(value = 1, message = "maxAttempts must be at least 1")
        @Max(value = 20, message = "maxAttempts must not exceed 20")
        Integer maxAttempts,

        ExamResultPolicy resultPolicy,

        AnswerRevealPolicy answerRevealPolicy,

        ScoreAggregationPolicy scoreAggregationPolicy,

        Boolean shuffleQuestions,

        Boolean shuffleOptions,

        @DecimalMin(value = "0.00", message = "totalMarks cannot be negative")
        @DecimalMax(value = "99999.99", message = "totalMarks must not exceed 99999.99")
        BigDecimal totalMarks,

        @Min(value = 0, message = "expectedVersion cannot be negative")
        Long expectedVersion
) {
    /** Backward-compatible 11-arg constructor for pre-Wave-05 callers and tests. */
    public UpdateAssessmentRequest(
            UUID lessonId,
            String title,
            String instructions,
            Instant startsAt,
            Instant endsAt,
            Integer durationMin,
            Integer maxAttempts,
            ExamResultPolicy resultPolicy,
            Boolean shuffleQuestions,
            BigDecimal totalMarks,
            Long expectedVersion) {
        this(lessonId, title, instructions, startsAt, endsAt, durationMin, maxAttempts,
                resultPolicy, null, null, shuffleQuestions, null, totalMarks, expectedVersion);
    }
}
