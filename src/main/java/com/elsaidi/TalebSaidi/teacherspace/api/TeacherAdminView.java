package com.elsaidi.TalebSaidi.teacherspace.api;

import com.elsaidi.TalebSaidi.teacherspace.domain.TeacherStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * Super-Admin aggregated view of a teacher space tenant combined with user identity attributes (ADM-001).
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
        Instant createdAt
) {
}
