package com.elsaidi.TalebSaidi.learning.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Single-source-of-truth progress summary for a student across all published lessons in a course (LRN-001).
 */
public record CourseProgressSummaryView(
        UUID studentId,
        UUID courseId,
        String courseTitle,
        int totalLessons,
        int completedLessons,
        int inProgressLessons,
        int notStartedLessons,
        int courseCompletionPercent,
        UUID resumeLessonId,
        Instant lastActivityAt,
        List<LessonProgressView> lessons
) {
}
