package com.elsaidi.TalebSaidi.teacherspace.api;

import java.util.UUID;

/**
 * Enriched public directory projection for active teachers («أهل العلم»),
 * including count of published courses while excluding PII (phone/email)
 * and internal operational quotas.
 */
public record PublicTeacherDirectoryItemView(
        UUID teacherId,
        String displayName,
        String slug,
        String subject,
        String bio,
        long publishedCoursesCount
) {
}
