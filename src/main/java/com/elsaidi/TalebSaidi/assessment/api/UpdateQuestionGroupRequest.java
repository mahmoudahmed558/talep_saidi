package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.domain.QuestionDifficulty;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionType;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * Request payload for updating an ACTIVE Question Group (Wave 06 — ISS-06).
 */
public record UpdateQuestionGroupRequest(
        @NotBlank(message = "Question group name must not be blank")
        @Size(max = 200, message = "Question group name must not exceed 200 characters")
        String name,

        @Size(max = 60, message = "Question group tag must not exceed 60 characters")
        String tag,

        @Size(max = 100, message = "Question group topic must not exceed 100 characters")
        String topic,

        @NotNull(message = "Default question type is required")
        QuestionType defaultType,

        QuestionDifficulty defaultDifficulty,

        @DecimalMin(value = "0.01", message = "Default marks must be greater than 0")
        @DecimalMax(value = "9999.99", message = "Default marks must not exceed 9999.99")
        BigDecimal defaultMarks,

        @Min(value = 0, message = "expectedVersion cannot be negative")
        Long expectedVersion
) {
}
