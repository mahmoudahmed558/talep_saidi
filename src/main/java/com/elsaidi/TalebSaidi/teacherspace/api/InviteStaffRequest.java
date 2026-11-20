package com.elsaidi.TalebSaidi.teacherspace.api;

import com.elsaidi.TalebSaidi.common.security.PermissionBundle;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.identity.api.EgyptianPhone;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Set;

/**
 * Request payload enabling a teacher owner to onboard/invite a new teaching assistant ({@code MODERATOR})
 * directly into their space with an optional starter permission bundle or custom key set (TEN-005).
 */
public record InviteStaffRequest(
        @NotBlank(message = "fullName must not be blank")
        @Size(max = 120, message = "fullName cannot exceed 120 characters")
        String fullName,

        @EgyptianPhone
        String phone,

        @Email(message = "email must be valid")
        @Size(max = 254, message = "email cannot exceed 254 characters")
        String email,

        @NotBlank(message = "temporaryPassword must not be blank")
        @Size(min = 8, max = 72, message = "temporaryPassword must be between 8 and 72 characters")
        String temporaryPassword,

        PermissionBundle bundle,

        Set<@NotNull(message = "Permission key must not be null") StaffPermission> permissions
) {
}
