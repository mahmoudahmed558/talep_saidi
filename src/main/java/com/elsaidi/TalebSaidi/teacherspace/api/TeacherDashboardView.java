package com.elsaidi.TalebSaidi.teacherspace.api;

import com.elsaidi.TalebSaidi.common.security.StaffPermission;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Unified teacher workspace dashboard payload («ديوان الأستاذ» — TEN-008, FE-010).
 * Strictly isolated to the caller's resolved {@code effectiveTeacherId} with lightweight
 * aggregated SQL counters, live quota telemetry, recent courses, and pending review queue preview.
 */
public record TeacherDashboardView(
        SpaceSummary space,
        CallerContext caller,
        WorkspaceCounts counts,
        TeacherQuotaUsageView quotas,
        List<RecentCourseCard> recentCourses,
        List<PendingReviewPreviewItem> recentPendingReviews
) {

    public record SpaceSummary(
            UUID teacherId,
            String displayName,
            String slug,
            String subject,
            String status
    ) {
    }

    public record CallerContext(
            UUID userId,
            String role,
            boolean isOwner,
            Set<StaffPermission> permissions,
            long unreadNotificationsCount
    ) {
    }

    public record WorkspaceCounts(
            long totalCourses,
            long publishedCourses,
            long draftCourses,
            long pendingReviewCourses,
            long publishedLessons,
            long pendingReviewLessons,
            long publishedAssessments,
            long pendingReviewAssessments,
            long pendingReviewItemsTotal,
            long activeStudents,
            long pendingManualGradingAttempts,
            long activeStaffMembers
    ) {
    }

    public record RecentCourseCard(
            UUID courseId,
            String title,
            String slug,
            String gradeLevel,
            String status,
            int priceMinor,
            Instant updatedAt
    ) {
    }

    public record PendingReviewPreviewItem(
            String entityType,
            UUID entityId,
            String title,
            UUID submittedBy,
            String submittedByName,
            Instant submittedAt,
            UUID parentId,
            String parentTitle
    ) {
    }
}
