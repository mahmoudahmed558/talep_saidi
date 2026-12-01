package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.domain.AnswerRevealPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.ExamResultPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.ScoreAggregationPolicy;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Request payload for creating a scheduled timed EXAM enforcing BR-06 timing window & duration (ASM-004, Wave 05).
 */
public record CreateExamRequest(
        @NotNull(message = "courseId is required")
        UUID courseId,

        UUID lessonId,

        @NotBlank(message = "Exam title must not be blank")
        @Size(max = 200, message = "Exam title must not exceed 200 characters")
        String title,

        @Size(max = 5000, message = "Instructions must not exceed 5000 characters")
        String instructions,

        @NotNull(message = "startsAt is required for scheduled EXAM (BR-06)")
        Instant startsAt,

        @NotNull(message = "endsAt is required for scheduled EXAM (BR-06)")
        Instant endsAt,

        @NotNull(message = "durationMin is required for scheduled EXAM (BR-06)")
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
        BigDecimal totalMarks
) {
    /** Backward-compatible 11-arg constructor for pre-Wave-05 callers and tests. */
    public CreateExamRequest(
            UUID courseId,
            UUID lessonId,
            String title,
            String instructions,
            Instant startsAt,
            Instant endsAt,
            Integer durationMin,
            Integer maxAttempts,
            ExamResultPolicy resultPolicy,
            Boolean shuffleQuestions,
            BigDecimal totalMarks) {
        this(courseId, lessonId, title, instructions, startsAt, endsAt, durationMin, maxAttempts,
                resultPolicy, null, null, shuffleQuestions, false, totalMarks);
    }
}
