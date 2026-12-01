package com.elsaidi.TalebSaidi.platform.infrastructure;

import com.elsaidi.TalebSaidi.platform.api.AdminExecutiveOverviewView;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Read-only aggregated KPI queries for the Super Admin Executive Dashboard (Wave 07 — ISS-01).
 * Uses bounded SQL counts directly against indexed columns without importing cross-module JPA entities.
 */
@Repository
@RequiredArgsConstructor
public class JdbcAdminOverviewRepository {

    private final JdbcClient jdbcClient;

    public AdminExecutiveOverviewView.BusinessKpis loadBusinessKpis(int periodDays, Instant now) {
        Instant periodStart = now.minus(periodDays, ChronoUnit.DAYS);

        long totalUsers = queryLong("SELECT COUNT(*) FROM users WHERE status <> 'DELETED'");
        long activeUsers = queryLong("SELECT COUNT(*) FROM users WHERE status = 'ACTIVE'");
        long activeStudents = queryLong("SELECT COUNT(*) FROM users WHERE role = 'STUDENT' AND status = 'ACTIVE'");
        long activeTeachers = queryLong("""
                SELECT COUNT(*)
                FROM teacher_profiles tp
                JOIN users u ON u.id = tp.user_id
                WHERE tp.status = 'ACTIVE' AND u.status = 'ACTIVE'
                """);
        long suspendedTeachers = queryLong("SELECT COUNT(*) FROM teacher_profiles WHERE status = 'SUSPENDED'");
        long activeModerators = queryLong("SELECT COUNT(*) FROM users WHERE role = 'MODERATOR' AND status = 'ACTIVE'");
        long activeSupportAgents = queryLong("SELECT COUNT(*) FROM users WHERE role = 'SUPPORT' AND status = 'ACTIVE'");
        long activeSuperAdmins = queryLong("SELECT COUNT(*) FROM users WHERE role = 'SUPER_ADMIN' AND status = 'ACTIVE'");
        long newUsersInPeriod = queryLongWithInstant(
                "SELECT COUNT(*) FROM users WHERE status <> 'DELETED' AND created_at >= :since", periodStart);

        long publishedCourses = queryLong(
                "SELECT COUNT(*) FROM courses WHERE status = 'PUBLISHED' AND admin_suspended_at IS NULL");
        long adminSuspendedCourses = queryLong(
                "SELECT COUNT(*) FROM courses WHERE admin_suspended_at IS NOT NULL");

        long totalEnrollments = queryLong("SELECT COUNT(*) FROM enrollments");
        long activeEnrollments = queryLongWithInstant("""
                SELECT COUNT(*)
                FROM enrollments
                WHERE status = 'ACTIVE'
                  AND (expires_at IS NULL OR expires_at > :since)
                """, now);
        long newEnrollmentsInPeriod = queryLongWithInstant(
                "SELECT COUNT(*) FROM enrollments WHERE created_at >= :since", periodStart);

        long activationBatchesCount = queryLong("SELECT COUNT(*) FROM activation_code_batches");
        long activationCodesTotal = queryLong("SELECT COUNT(*) FROM activation_codes");
        long activationCodesRedeemed = queryLong("SELECT COUNT(*) FROM activation_codes WHERE status = 'USED'");
        long activationCodesUnused = queryLong("SELECT COUNT(*) FROM activation_codes WHERE status = 'NEW'");

        long activeExamsNow = queryLongWithInstant("""
                SELECT COUNT(*)
                FROM exams
                WHERE status = 'PUBLISHED'
                  AND (starts_at IS NULL OR starts_at <= :since)
                  AND (ends_at IS NULL OR ends_at >= :since)
                """, now);
        long inProgressAttemptsNow = queryLong(
                "SELECT COUNT(*) FROM exam_attempts WHERE status = 'IN_PROGRESS'");

        return new AdminExecutiveOverviewView.BusinessKpis(
                totalUsers,
                activeUsers,
                activeStudents,
                activeTeachers,
                suspendedTeachers,
                activeModerators,
                activeSupportAgents,
                activeSuperAdmins,
                newUsersInPeriod,
                publishedCourses,
                adminSuspendedCourses,
                totalEnrollments,
                activeEnrollments,
                newEnrollmentsInPeriod,
                activationBatchesCount,
                activationCodesTotal,
                activationCodesRedeemed,
                activationCodesUnused,
                activeExamsNow,
                inProgressAttemptsNow
        );
    }

    public AdminExecutiveOverviewView.MediaKpis loadMediaKpis(Instant now) {
        Instant staleCutoff = now.minus(30, ChronoUnit.MINUTES);
        long uploading = queryLong("SELECT COUNT(*) FROM video_assets WHERE status = 'UPLOADING'");
        long processing = queryLong("SELECT COUNT(*) FROM video_assets WHERE status = 'PROCESSING'");
        long ready = queryLong("SELECT COUNT(*) FROM video_assets WHERE status = 'READY'");
        long failed = queryLong("SELECT COUNT(*) FROM video_assets WHERE status = 'FAILED'");
        long stalePending = queryLongWithInstant("""
                SELECT COUNT(*)
                FROM video_assets
                WHERE status IN ('UPLOADING', 'PROCESSING')
                  AND updated_at < :since
                """, staleCutoff);
        return new AdminExecutiveOverviewView.MediaKpis(uploading, processing, ready, failed, stalePending);
    }

    private long queryLong(String sql) {
        Long val = jdbcClient.sql(sql).query(Long.class).single();
        return val != null ? val : 0L;
    }

    private long queryLongWithInstant(String sql, Instant instant) {
        Long val = jdbcClient.sql(sql)
                .param("since", Timestamp.from(instant))
                .query(Long.class)
                .single();
        return val != null ? val : 0L;
    }
}
