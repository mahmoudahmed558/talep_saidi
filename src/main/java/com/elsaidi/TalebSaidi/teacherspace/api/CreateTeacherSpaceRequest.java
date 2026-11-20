package com.elsaidi.TalebSaidi.teacherspace.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record CreateTeacherSpaceRequest(
        @NotNull(message = "userId must not be null")
        UUID userId,

        @NotBlank(message = "displayName must not be blank")
        @Size(max = 120, message = "displayName cannot exceed 120 characters")
        String displayName,

        @NotBlank(message = "slug must not be blank")
        @Size(min = 2, max = 80, message = "slug must be between 2 and 80 characters")
        @Pattern(regexp = "^[a-z0-9]+(?:-[a-z0-9]+)*$", message = "slug must contain only lowercase alphanumeric characters and single hyphens")
        String slug,

        @NotBlank(message = "subject must not be blank")
        @Size(max = 60, message = "subject cannot exceed 60 characters")
        String subject,

        String bio,

        @Min(value = 1, message = "maxStudents must be at least 1")
        @Max(value = 1000000, message = "maxStudents exceeds allowed ceiling")
        Integer maxStudents,

        @Min(value = 0, message = "maxStaff cannot be negative")
        @Max(value = 100, message = "maxStaff exceeds allowed ceiling")
        Integer maxStaff,

        @Min(value = 0, message = "maxVideoAssets cannot be negative")
        @Max(value = 100000, message = "maxVideoAssets exceeds allowed ceiling")
        Integer maxVideoAssets,

        @Min(value = 0, message = "maxVideoMinutes cannot be negative")
        @Max(value = 1000000, message = "maxVideoMinutes exceeds allowed ceiling")
        Integer maxVideoMinutes
) {
    public CreateTeacherSpaceRequest(
            UUID userId,
            String displayName,
            String slug,
            String subject,
            String bio,
            Integer maxStudents,
            Integer maxStaff) {
        this(userId, displayName, slug, subject, bio, maxStudents, maxStaff, null, null);
    }
}
