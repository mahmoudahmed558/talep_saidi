package com.elsaidi.TalebSaidi.enrollment.api;

import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * Public domain event published by {@code enrollment} whenever a teacher grants, suspends,
 * reactivates, revokes, or updates the expiration of a student's course enrollment (ENR-005).
 *
 * <p>Consumed asynchronously/decoupled by the {@code notification} module to notify the student
 * without creating direct module-to-infrastructure dependencies.</p>
 */
public record EnrollmentStatusChangedEvent(
        UUID enrollmentId,
        UUID studentId,
        UUID courseId,
        String courseTitle,
        UUID teacherId,
        Action action,
        EnrollmentStatus previousStatus,
        EnrollmentStatus newStatus,
        String reason,
        UUID actorId,
        Instant occurredAt
) {
    public enum Action {
        GRANTED,
        SUSPENDED,
        REACTIVATED,
        REVOKED,
        EXPIRATION_UPDATED
    }
}
