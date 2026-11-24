package com.elsaidi.TalebSaidi.learning.application;

import com.elsaidi.TalebSaidi.learning.api.StudentDashboardView;

import java.time.Instant;
import java.util.UUID;

/**
 * Read-optimized query port assembling the student progress dashboard («ساحة الدار» — LRN-003).
 */
public interface StudentDashboardQueryRepository {

    StudentDashboardView fetchDashboard(
            UUID studentId,
            Instant now,
            int coursesLimit,
            int assessmentsLimit,
            int notificationsLimit
    );
}
