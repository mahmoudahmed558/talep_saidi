package com.elsaidi.TalebSaidi.learning.api;

import com.elsaidi.TalebSaidi.learning.domain.LessonProgressStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * Canonical single-source-of-truth view of a student's progress in a single lesson (LRN-001).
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
        Instant completedAt,
        Instant lastActivityAt
) {
}
