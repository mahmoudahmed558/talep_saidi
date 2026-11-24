package com.elsaidi.TalebSaidi.teacherspace.application;

import com.elsaidi.TalebSaidi.teacherspace.api.TeacherDashboardView.PendingReviewPreviewItem;
import com.elsaidi.TalebSaidi.teacherspace.api.TeacherDashboardView.RecentCourseCard;
import com.elsaidi.TalebSaidi.teacherspace.api.TeacherDashboardView.WorkspaceCounts;

import java.util.List;
import java.util.UUID;

/**
 * Read-optimized query port for the teacher workspace dashboard («ديوان الأستاذ» — TEN-008).
 */
public interface TeacherDashboardQueryRepository {

    WorkspaceCounts fetchWorkspaceCounts(UUID teacherId);

    List<RecentCourseCard> fetchRecentCourses(UUID teacherId, int limit);

    List<PendingReviewPreviewItem> fetchRecentPendingReviews(UUID teacherId, int limit);

    long countUnreadNotificationsForUser(UUID userId);
}
