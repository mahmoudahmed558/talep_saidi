package com.elsaidi.TalebSaidi.teacherspace.api;

import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import jakarta.validation.constraints.NotNull;

import java.util.Set;

/**
 * Request body for replacing an assistant's entire permission set (empty set revokes all permissions) (TEN-003).
 */
public record ReplaceStaffPermissionsRequest(
        @NotNull(message = "permissions set must not be null (pass empty array to revoke all)")
        Set<@NotNull(message = "Permission key must not be null") StaffPermission> permissions
) {
}
