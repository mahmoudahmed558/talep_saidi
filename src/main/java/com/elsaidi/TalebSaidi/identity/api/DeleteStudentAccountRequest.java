package com.elsaidi.TalebSaidi.identity.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request payload for student self-service account deletion per D-012 (Egyptian Law 151/2020).
 */
public record DeleteStudentAccountRequest(
        @NotBlank(message = "Current password is required to confirm account deletion")
        String currentPassword,

        @Size(max = 500, message = "Deletion reason cannot exceed 500 characters")
        String reason
) {
}
