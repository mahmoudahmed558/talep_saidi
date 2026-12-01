package com.elsaidi.TalebSaidi.platform.application;

import com.elsaidi.TalebSaidi.platform.api.AdminExecutiveOverviewView;
import com.elsaidi.TalebSaidi.platform.api.health.HealthDashboardView;
import com.elsaidi.TalebSaidi.platform.infrastructure.JdbcAdminOverviewRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bounded short-TTL cached service combining platform business/educational KPIs with live
 * operational health indicators for the Super Admin Command Center (Wave 07 — ISS-01).
 */
@Service
@RequiredArgsConstructor
public class AdminExecutiveOverviewService {

    public static final int DEFAULT_CACHE_TTL_SECONDS = 15;
    private static final String ACTIVE_DEFINITION =
            "الحسابات بحالة ACTIVE غير المحذوفة، والاشتراكات النشطة غير المنتهية الصلاحية حتى لحظة التحديث";

    private static final List<AdminExecutiveOverviewView.KpiMetadata> KPI_DEFINITIONS = List.of(
            new AdminExecutiveOverviewView.KpiMetadata(
                    "activeUsers", "الحسابات النشطة", "users (status='ACTIVE')",
                    "جميع حسابات المنصة بحالة ACTIVE عبر الأدوار الخمسة"),
            new AdminExecutiveOverviewView.KpiMetadata(
                    "publishedCourses", "المقررات المنشورة", "courses (status='PUBLISHED', admin_suspended_at IS NULL)",
                    "المقررات المتاحة فعليًا للطلاب وغير الموقوفة إداريًا"),
            new AdminExecutiveOverviewView.KpiMetadata(
                    "activeEnrollments", "الاشتراكات النشطة", "enrollments (status='ACTIVE' AND non-expired)",
                    "اشتراكات الطلاب السارية فعليًا وقت الاستعلام"),
            new AdminExecutiveOverviewView.KpiMetadata(
                    "activationCodes", "أكواد التفعيل", "activation_codes & activation_code_batches",
                    "إحصاءات مجمعة دون كشف أي كود خام أو تجزئة سرية"),
            new AdminExecutiveOverviewView.KpiMetadata(
                    "activeExamsNow", "الامتحانات والواجبات المفتوحة الآن", "exams (PUBLISHED in active time window)",
                    "التقييمات المنشورة التي تقع اللحظة الحالية ضمن نافذتها الزمنية"),
            new AdminExecutiveOverviewView.KpiMetadata(
                    "mediaPipeline", "خط معالجة الفيديو", "video_assets (UPLOADING/PROCESSING/READY/FAILED)",
                    "حالة ملفات الفيديو مع رصد العالق منها لأكثر من ٣٠ دقيقة")
    );

    private record CachedEntry(AdminExecutiveOverviewView view, Instant expiresAt) {
    }

    private final JdbcAdminOverviewRepository overviewRepository;
    private final SystemHealthDashboardService healthDashboardService;
    private final Map<Integer, CachedEntry> cache = new ConcurrentHashMap<>();

    @Transactional(readOnly = true)
    public AdminExecutiveOverviewView getExecutiveOverview(Integer periodDaysParam, boolean forceRefresh) {
        int periodDays = normalizePeriodDays(periodDaysParam);
        Instant now = Instant.now();

        if (!forceRefresh) {
            CachedEntry cached = cache.get(periodDays);
            if (cached != null && now.isBefore(cached.expiresAt())) {
                return cached.view();
            }
        }

        AdminExecutiveOverviewView.BusinessKpis business = overviewRepository.loadBusinessKpis(periodDays, now);
        AdminExecutiveOverviewView.MediaKpis media = overviewRepository.loadMediaKpis(now);
        HealthDashboardView opsHealth = healthDashboardService.getHealthDashboard();

        AdminExecutiveOverviewView view = new AdminExecutiveOverviewView(
                now,
                DEFAULT_CACHE_TTL_SECONDS,
                periodDays,
                ACTIVE_DEFINITION,
                business,
                media,
                KPI_DEFINITIONS,
                opsHealth
        );
        cache.put(periodDays, new CachedEntry(view, now.plusSeconds(DEFAULT_CACHE_TTL_SECONDS)));
        return view;
    }

    public void evictCache() {
        cache.clear();
    }

    private static int normalizePeriodDays(Integer raw) {
        if (raw == null) {
            return 30;
        }
        return Math.max(1, Math.min(365, raw));
    }
}
