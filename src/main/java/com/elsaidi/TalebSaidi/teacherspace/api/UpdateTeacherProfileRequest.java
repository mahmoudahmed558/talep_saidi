package com.elsaidi.TalebSaidi.teacherspace.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record UpdateTeacherProfileRequest(
        @NotBlank(message = "displayName must not be blank")
        @Size(max = 120, message = "displayName cannot exceed 120 characters")
        String displayName,

        @NotBlank(message = "subject must not be blank")
        @Size(max = 60, message = "subject cannot exceed 60 characters")
        String subject,

        String bio
) {
}
