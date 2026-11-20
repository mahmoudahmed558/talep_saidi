package com.elsaidi.TalebSaidi.teacherspace.api;

import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.teacherspace.domain.StaffStatus;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * Enriched team roster projection combining assistant membership metadata, redacted identity display fields,
 * and live granted permissions (TEN-005).
 */
public record TeamMemberView(
        UUID staffId,
        UUID teacherId,
        UUID staffUserId,
        String fullName,
        String maskedPhone,
        StaffStatus status,
        Set<StaffPermission> permissions,
        Instant createdAt
) {
}
