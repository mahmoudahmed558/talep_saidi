package com.elsaidi.TalebSaidi.teacherspace.api;

import com.elsaidi.TalebSaidi.teacherspace.domain.TeacherStatus;

import java.time.Instant;
import java.util.UUID;

public record TeacherProfileView(
        UUID userId,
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
        String avatarKey
) {
    public TeacherProfileView(
            UUID userId,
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
        this(userId, displayName, slug, subject, bio, status, maxStudents, maxStaff, maxVideoAssets, maxVideoMinutes, createdAt, null);
    }
}
