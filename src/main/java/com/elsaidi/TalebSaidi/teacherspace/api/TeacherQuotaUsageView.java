package com.elsaidi.TalebSaidi.teacherspace.api;

import java.util.UUID;

/**
 * Live quota limits and current consumption across students, assistants, and video storage (TEN-006).
 */
public record TeacherQuotaUsageView(
        UUID teacherId,
        int maxStudents,
        long usedStudents,
        int maxStaff,
        long usedStaff,
        int maxVideoAssets,
        long usedVideoAssets,
        int maxVideoMinutes,
        long usedVideoSeconds
) {
}
