package com.elsaidi.TalebSaidi.teacherspace.api;

import java.util.UUID;

/**
 * Enriched public directory projection for active teachers («أهل العلم»),
 * including count of published courses and avatar key while excluding PII (phone/email)
 * and internal operational quotas.
 */
public record PublicTeacherDirectoryItemView(
        UUID teacherId,
        String displayName,
        String slug,
        String subject,
        String bio,
        long publishedCoursesCount,
        String avatarKey
) {
    public PublicTeacherDirectoryItemView(
            UUID teacherId,
            String displayName,
            String slug,
            String subject,
            String bio,
            long publishedCoursesCount
    ) {
        this(teacherId, displayName, slug, subject, bio, publishedCoursesCount, null);
    }
}
