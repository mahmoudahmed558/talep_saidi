package com.elsaidi.TalebSaidi.teacherspace.api;

import com.elsaidi.TalebSaidi.identity.api.EgyptianPhone;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Super-Admin request for atomic teacher user onboarding and teacher space provisioning (ADM-001).
 */
public record OnboardTeacherRequest(
        @NotBlank(message = "Phone number is required")
        @EgyptianPhone
        String phone,

        @Email(message = "Invalid email address format")
        String email,

        @NotBlank(message = "Initial password is required")
        @Size(min = 8, max = 100, message = "Password must be at least 8 characters")
        String password,

        @NotBlank(message = "Teacher full name is required")
        @Size(min = 2, max = 120, message = "Full name must be between 2 and 120 characters")
        String fullName,

        @NotBlank(message = "Slug is required")
        @Pattern(regexp = "^[a-z0-9]+(?:-[a-z0-9]+)*$", message = "Slug must contain only lowercase alphanumeric characters and hyphens")
        @Size(min = 2, max = 80, message = "Slug must be between 2 and 80 characters")
        String slug,

        @NotBlank(message = "Subject is required")
        @Size(min = 2, max = 60, message = "Subject must be between 2 and 60 characters")
        String subject,

        @Size(max = 2000, message = "Bio cannot exceed 2000 characters")
        String bio,

        @Min(value = 1, message = "maxStudents must be at least 1")
        @Max(value = 500000, message = "maxStudents cannot exceed 500,000")
        Integer maxStudents,

        @Min(value = 0, message = "maxStaff cannot be negative")
        @Max(value = 50, message = "maxStaff cannot exceed 50")
        Integer maxStaff,

        @Min(value = 0, message = "maxVideoAssets cannot be negative")
        @Max(value = 5000, message = "maxVideoAssets cannot exceed 5,000")
        Integer maxVideoAssets,

        @Min(value = 0, message = "maxVideoMinutes cannot be negative")
        @Max(value = 60000, message = "maxVideoMinutes cannot exceed 60,000")
        Integer maxVideoMinutes
) {
}
