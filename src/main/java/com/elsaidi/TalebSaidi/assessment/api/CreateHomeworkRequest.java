package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.domain.ExamResultPolicy;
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
 * Request payload for creating a lesson-linked practice HOMEWORK (ASM-003).
 */
public record CreateHomeworkRequest(
        @NotNull(message = "courseId is required")
        UUID courseId,

        @NotNull(message = "lessonId is required for HOMEWORK")
        UUID lessonId,

        @NotBlank(message = "Homework title must not be blank")
        @Size(max = 200, message = "Homework title must not exceed 200 characters")
        String title,

        @Size(max = 5000, message = "Instructions must not exceed 5000 characters")
        String instructions,

        Instant startsAt,

        Instant dueAt,

        @Min(value = 1, message = "durationMin must be at least 1 minute")
        @Max(value = 600, message = "durationMin must not exceed 600 minutes")
        Integer durationMin,

        @Min(value = 1, message = "maxAttempts must be at least 1")
        @Max(value = 20, message = "maxAttempts must not exceed 20")
        Integer maxAttempts,

        ExamResultPolicy resultPolicy,

        Boolean shuffleQuestions,

        @DecimalMin(value = "0.00", message = "totalMarks cannot be negative")
        @DecimalMax(value = "99999.99", message = "totalMarks must not exceed 99999.99")
        BigDecimal totalMarks
) {
}
