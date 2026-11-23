package com.elsaidi.TalebSaidi.teacherspace.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Super-Admin request payload for updating teacher space quota limits (ADM-003).
 */
public record UpdateTeacherQuotasRequest(
        @NotNull(message = "maxStudents must not be null")
        @Min(value = 1, message = "maxStudents must be at least 1")
        @Max(value = 500000, message = "maxStudents cannot exceed 500,000")
        Integer maxStudents,

        @NotNull(message = "maxStaff must not be null")
        @Min(value = 0, message = "maxStaff cannot be negative")
        @Max(value = 1000, message = "maxStaff cannot exceed 1,000")
        Integer maxStaff,

        @NotNull(message = "maxVideoAssets must not be null")
        @Min(value = 0, message = "maxVideoAssets cannot be negative")
        @Max(value = 50000, message = "maxVideoAssets cannot exceed 50,000")
        Integer maxVideoAssets,

        @NotNull(message = "maxVideoMinutes must not be null")
        @Min(value = 0, message = "maxVideoMinutes cannot be negative")
        @Max(value = 1000000, message = "maxVideoMinutes cannot exceed 1,000,000")
        Integer maxVideoMinutes,

        @NotBlank(message = "Audit reason is mandatory for quota updates")
        @Size(min = 5, max = 500, message = "Reason must be between 5 and 500 characters")
        String reason
) {
}
