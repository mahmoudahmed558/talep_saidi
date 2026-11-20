package com.elsaidi.TalebSaidi.teacherspace.api;

import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.Set;

/**
 * Request body for granting or revoking one or more granular assistant permissions (TEN-003).
 */
public record ModifyStaffPermissionsRequest(
        @NotEmpty(message = "At least one permission key must be provided")
        Set<@NotNull(message = "Permission key must not be null") StaffPermission> permissions
) {
}
