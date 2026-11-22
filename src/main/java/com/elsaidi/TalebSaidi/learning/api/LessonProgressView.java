package com.elsaidi.TalebSaidi.learning.api;

import com.elsaidi.TalebSaidi.learning.domain.LessonProgressStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * Canonical single-source-of-truth view of a student's progress in a single lesson (LRN-001, MED-006).
 */
public record LessonProgressView(
        UUID studentId,
        UUID courseId,
        UUID lessonId,
        String lessonTitle,
        LessonProgressStatus status,
        int lastPositionSec,
        int watchedSec,
        Integer durationSec,
        int completionPercent,
        int viewsUsed,
        Integer maxViews,
        boolean completed,
        Instant completedAt,
        Instant lastActivityAt
) {
    public LessonProgressView(
            UUID studentId,
            UUID courseId,
            UUID lessonId,
            String lessonTitle,
            LessonProgressStatus status,
            int lastPositionSec,
            int watchedSec,
            Integer durationSec,
            int completionPercent,
            int viewsUsed,
            Instant completedAt,
            Instant lastActivityAt
    ) {
        this(studentId, courseId, lessonId, lessonTitle, status, lastPositionSec, watchedSec,
                durationSec, completionPercent, viewsUsed, null, status == LessonProgressStatus.COMPLETED,
                completedAt, lastActivityAt);
    }
}
