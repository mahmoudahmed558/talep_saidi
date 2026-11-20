package com.elsaidi.TalebSaidi.teacherspace.api;

import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.teacherspace.domain.StaffStatus;

import java.util.Set;
import java.util.UUID;

/**
 * Read projection of a teaching assistant's bound space and currently granted permissions (TEN-003).
 */
public record StaffPermissionsView(
        UUID staffId,
        UUID teacherId,
        UUID staffUserId,
        StaffStatus status,
        Set<StaffPermission> permissions
) {
}
