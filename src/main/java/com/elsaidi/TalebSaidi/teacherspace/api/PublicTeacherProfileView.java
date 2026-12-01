package com.elsaidi.TalebSaidi.teacherspace.api;

import java.util.UUID;

/**
 * Public profile projection exposed to unauthenticated visitors and students browsing teachers.
 * Excludes internal operational limits (maxStudents, maxStaff).
 */
public record PublicTeacherProfileView(
        UUID teacherId,
        String displayName,
        String slug,
        String subject,
        String bio,
        String avatarKey
) {
    public PublicTeacherProfileView(
            UUID teacherId,
            String displayName,
            String slug,
            String subject,
            String bio
    ) {
        this(teacherId, displayName, slug, subject, bio, null);
    }
}
