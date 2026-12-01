package com.elsaidi.TalebSaidi.learning.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Unified student home dashboard payload («ساحة الدار» — LRN-003, FE-010, FE-011).
 * Aggregates active enrolled courses, single-source-of-truth lesson progress, resume target,
 * available/upcoming assessments, policy-filtered attempt results (ASM-014), and notifications
 * in one mobile-friendly response without N+1 queries.
 */
public record StudentDashboardView(
        StudentProfileSummary profile,
        DashboardStats stats,
        ResumeLessonCard resumeLesson,
        List<EnrolledCourseCard> courses,
        List<DashboardAssessmentCard> availableAssessments,
        List<DashboardAssessmentCard> upcomingExams,
        List<RecentAttemptResultCard> recentAttempts,
        List<RecentNotificationCard> recentNotifications
) {

    public record StudentProfileSummary(
            UUID studentId,
            String fullName,
            String maskedPhone,
            String gradeLevel,
            String governorate
    ) {
    }

    public record DashboardStats(
            int activeCoursesCount,
            int completedCoursesCount,
            int totalPublishedLessonsCount,
            int completedLessonsCount,
            long totalWatchedSeconds,
            int overallProgressPercent,
            int availableAssessmentsCount,
            int upcomingExamsCount,
            long unreadNotificationsCount
    ) {
    }

    public record ResumeLessonCard(
            UUID courseId,
            String courseTitle,
            String courseSlug,
            String teacherDisplayName,
            UUID lessonId,
            String lessonTitle,
            int lastPositionSec,
            Integer durationSec,
            int completionPercent,
            Instant lastActivityAt
    ) {
    }

    public record EnrolledCourseCard(
            UUID enrollmentId,
            UUID courseId,
            String title,
            String slug,
            String gradeLevel,
            String coverKey,
            UUID teacherId,
            String teacherDisplayName,
            String teacherSlug,
            String subject,
            Instant enrolledAt,
            Instant expiresAt,
            int totalLessons,
            int completedLessons,
            int inProgressLessons,
            int completionPercent,
            UUID resumeLessonId,
            String resumeLessonTitle,
            int resumePositionSec,
            Instant lastActivityAt
    ) {
    }

    public record DashboardAssessmentCard(
            UUID examId,
            UUID courseId,
            String courseTitle,
            UUID lessonId,
            String lessonTitle,
            String kind,
            String title,
            Instant startsAt,
            Instant endsAt,
            Integer durationMin,
            BigDecimal totalMarks,
            int maxAttempts,
            int attemptsUsed,
            String scoreAggregationPolicy,
            String answerRevealPolicy,
            UUID activeAttemptId,
            Instant activeAttemptDeadlineAt
    ) {
    }

    public record RecentAttemptResultCard(
            UUID attemptId,
            UUID examId,
            String examTitle,
            String kind,
            UUID courseId,
            String courseTitle,
            int attemptNo,
            int maxAttempts,
            String status,
            String resultPolicy,
            String answerRevealPolicy,
            String scoreAggregationPolicy,
            Instant submittedAt,
            BigDecimal totalMarks,
            boolean scoreReleased,
            BigDecimal finalScore
    ) {
    }

    public record RecentNotificationCard(
            long id,
            String type,
            String title,
            String body,
            boolean read,
            Instant createdAt
    ) {
    }
}
