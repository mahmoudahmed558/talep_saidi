package com.elsaidi.TalebSaidi.teacherspace.api;

import com.elsaidi.TalebSaidi.common.security.StaffPermission;

import java.util.Set;
import java.util.UUID;

/**
 * Server-resolved tenant scope context for an authenticated {@code TEACHER} or {@code MODERATOR} (TEN-004).
 */
public record TeacherScopeView(
        UUID effectiveTeacherId,
        UUID actorUserId,
        String actorRole,
        boolean owner,
        Set<StaffPermission> effectivePermissions
) {
}
