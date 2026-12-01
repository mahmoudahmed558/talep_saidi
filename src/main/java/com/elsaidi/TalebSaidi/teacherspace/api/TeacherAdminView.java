package com.elsaidi.TalebSaidi.teacherspace.api;

import com.elsaidi.TalebSaidi.teacherspace.domain.TeacherStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * Super-Admin aggregated view of a teacher space tenant combined with user identity attributes
 * and live quota consumption telemetry (ADM-001, Wave 07 ISS-01).
 */
public record TeacherAdminView(
        UUID userId,
        String fullName,
        String maskedPhone,
        String email,
        String displayName,
        String slug,
        String subject,
        String bio,
        TeacherStatus status,
        int maxStudents,
        int maxStaff,
        int maxVideoAssets,
        int maxVideoMinutes,
        Instant createdAt,
        long usedStudents,
        long usedStaff,
        long usedVideoAssets,
        long usedVideoMinutes
) {
    public TeacherAdminView(
            UUID userId,
            String fullName,
            String maskedPhone,
            String email,
            String displayName,
            String slug,
            String subject,
            String bio,
            TeacherStatus status,
            int maxStudents,
            int maxStaff,
            int maxVideoAssets,
            int maxVideoMinutes,
            Instant createdAt
    ) {
        this(userId, fullName, maskedPhone, email, displayName, slug, subject, bio, status,
                maxStudents, maxStaff, maxVideoAssets, maxVideoMinutes, createdAt, 0L, 0L, 0L, 0L);
    }
}
