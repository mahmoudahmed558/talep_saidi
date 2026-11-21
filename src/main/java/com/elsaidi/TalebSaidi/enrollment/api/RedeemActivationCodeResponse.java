package com.elsaidi.TalebSaidi.enrollment.api;

import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * Response returned when a student successfully redeems an activation code (or idempotently replays
 * their own already-redeemed code) (ENR-003, BR-05).
 */
public record RedeemActivationCodeResponse(
        UUID enrollmentId,
        UUID courseId,
        String courseTitle,
        String courseSlug,
        UUID teacherId,
        String teacherDisplayName,
        EnrollmentStatus status,
        Instant startsAt,
        Instant expiresAt,
        boolean idempotentReplay
) {
}
