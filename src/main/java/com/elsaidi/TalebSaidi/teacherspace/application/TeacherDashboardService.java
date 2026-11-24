package com.elsaidi.TalebSaidi.teacherspace.application;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.PlatformRoles;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.common.security.TenantDatabaseSessionHelper;
import com.elsaidi.TalebSaidi.teacherspace.api.TeacherDashboardView;
import com.elsaidi.TalebSaidi.teacherspace.api.TeacherDashboardView.CallerContext;
import com.elsaidi.TalebSaidi.teacherspace.api.TeacherDashboardView.PendingReviewPreviewItem;
import com.elsaidi.TalebSaidi.teacherspace.api.TeacherDashboardView.RecentCourseCard;
import com.elsaidi.TalebSaidi.teacherspace.api.TeacherDashboardView.SpaceSummary;
import com.elsaidi.TalebSaidi.teacherspace.api.TeacherDashboardView.WorkspaceCounts;
import com.elsaidi.TalebSaidi.teacherspace.api.TeacherQuotaUsageView;
import com.elsaidi.TalebSaidi.teacherspace.domain.TeacherProfile;
import com.elsaidi.TalebSaidi.teacherspace.infrastructure.TeacherProfileRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Application service orchestrating the teacher workspace dashboard («ديوان الأستاذ» — TEN-008).
 * Binds PostgreSQL session tenant context and scopes every metric strictly to {@code effectiveTeacherId}.
 */
@Service
@RequiredArgsConstructor
public class TeacherDashboardService {

    private final TeacherProfileRepository teacherProfileRepository;
    private final TeacherQuotaService teacherQuotaService;
    private final TeacherDashboardQueryRepository dashboardQueryRepository;
    private final TenantDatabaseSessionHelper tenantDbSessionHelper;

    @Transactional(readOnly = true)
    public TeacherDashboardView getDashboard(
            UUID effectiveTeacherId,
            AuthenticatedUser caller,
            Set<StaffPermission> effectivePermissions,
            int recentLimit) {
        Objects.requireNonNull(effectiveTeacherId, "effectiveTeacherId must not be null");
        Objects.requireNonNull(caller, "caller must not be null");

        tenantDbSessionHelper.bindTransactionTenant(effectiveTeacherId);

        TeacherProfile profile = teacherProfileRepository.findById(effectiveTeacherId)
                .orElseThrow(() -> new BusinessException(ErrorCode.TEACHER_NOT_FOUND, "Teacher space not found"));

        if (!profile.isActive()) {
            throw new BusinessException(ErrorCode.TEACHER_SUSPENDED, "Teacher space is currently suspended");
        }

        int boundedLimit = Math.max(1, Math.min(recentLimit, 20));
        boolean isOwner = PlatformRoles.TEACHER.equals(caller.role())
                && caller.userId().equals(effectiveTeacherId);

        WorkspaceCounts counts = dashboardQueryRepository.fetchWorkspaceCounts(effectiveTeacherId);
        TeacherQuotaUsageView quotas = teacherQuotaService.getQuotaUsage(effectiveTeacherId);
        List<RecentCourseCard> recentCourses = dashboardQueryRepository.fetchRecentCourses(effectiveTeacherId, boundedLimit);
        List<PendingReviewPreviewItem> recentPendingReviews =
                dashboardQueryRepository.fetchRecentPendingReviews(effectiveTeacherId, boundedLimit);
        long unreadNotifications = dashboardQueryRepository.countUnreadNotificationsForUser(caller.userId());

        SpaceSummary spaceSummary = new SpaceSummary(
                profile.getUserId(),
                profile.getDisplayName(),
                profile.getSlug(),
                profile.getSubject(),
                profile.getStatus().name()
        );

        CallerContext callerContext = new CallerContext(
                caller.userId(),
                caller.role(),
                isOwner,
                effectivePermissions,
                unreadNotifications
        );

        return new TeacherDashboardView(
                spaceSummary,
                callerContext,
                counts,
                quotas,
                recentCourses,
                recentPendingReviews
        );
    }
}
