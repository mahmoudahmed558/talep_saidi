package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Guarded Super Admin request to provision a privileged {@code SUPPORT} or {@code SUPER_ADMIN}
 * account with explicit elevated-confirmation flag and mandatory audit reason (Wave 07 — ISS-01).
 */
public record CreatePrivilegedUserRequest(
        @NotBlank(message = "Full name is required")
        @Size(min = 2, max = 120, message = "Full name must be between 2 and 120 characters")
        String fullName,

        @NotBlank(message = "Phone number is required")
        @EgyptianPhone
        String phone,

        @Email(message = "Invalid email format")
        @Size(max = 254, message = "Email must not exceed 254 characters")
        String email,

        @NotBlank(message = "Password is required")
        @Size(min = 8, max = 72, message = "Password must be between 8 and 72 characters")
        String password,

        @NotNull(message = "Target role is required (SUPPORT or SUPER_ADMIN)")
        UserRole role,

        boolean confirmElevatedCreation,

        @NotBlank(message = "Administrative reason is required")
        @Size(min = 5, max = 500, message = "Administrative reason must be between 5 and 500 characters")
        String reason
) {
}
