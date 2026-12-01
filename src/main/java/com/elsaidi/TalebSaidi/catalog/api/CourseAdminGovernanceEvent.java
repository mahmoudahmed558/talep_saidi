package com.elsaidi.TalebSaidi.catalog.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Cross-module event notifying the owning teacher whenever Super Admin imposes or lifts an
 * emergency course suspension (Wave 07 — ISS-01).
 */
public record CourseAdminGovernanceEvent(
        UUID courseId,
        UUID teacherId,
        String courseTitle,
        boolean suspended,
        String reason,
        UUID adminActorId,
        Instant occurredAt
) {
}
