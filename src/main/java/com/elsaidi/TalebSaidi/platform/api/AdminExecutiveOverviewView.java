package com.elsaidi.TalebSaidi.platform.api;

import com.elsaidi.TalebSaidi.platform.api.health.HealthDashboardView;

import java.time.Instant;
import java.util.List;

/**
 * Super Admin Executive + Operational Command Center overview combining business/educational KPIs
 * with live infrastructure health and explicit KPI source/period metadata (Wave 07 — ISS-01).
 */
public record AdminExecutiveOverviewView(
        Instant generatedAt,
        int cacheTtlSeconds,
        int periodDays,
        String activeDefinition,
        BusinessKpis businessKpis,
        MediaKpis mediaKpis,
        List<KpiMetadata> kpiDefinitions,
        HealthDashboardView opsHealth
) {
    public record BusinessKpis(
            long totalUsers,
            long activeUsers,
            long activeStudents,
            long activeTeachers,
            long suspendedTeachers,
            long activeModerators,
            long activeSupportAgents,
            long activeSuperAdmins,
            long newUsersInPeriod,
            long publishedCourses,
            long adminSuspendedCourses,
            long totalEnrollments,
            long activeEnrollments,
            long newEnrollmentsInPeriod,
            long activationBatchesCount,
            long activationCodesTotal,
            long activationCodesRedeemed,
            long activationCodesUnused,
            long activeExamsNow,
            long inProgressAttemptsNow
    ) {
    }

    public record MediaKpis(
            long uploadingCount,
            long processingCount,
            long readyCount,
            long failedCount,
            long stalePendingCount
    ) {
    }

    public record KpiMetadata(
            String key,
            String labelAr,
            String source,
            String definition
    ) {
    }
}
