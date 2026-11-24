package com.elsaidi.TalebSaidi.learning.application;

import com.elsaidi.TalebSaidi.learning.api.StudentDashboardView;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Application service orchestrating the student progress & learning dashboard («ساحة الدار» — LRN-003).
 */
@Service
@RequiredArgsConstructor
public class StudentDashboardService {

    private final StudentDashboardQueryRepository dashboardQueryRepository;

    @Transactional(readOnly = true)
    public StudentDashboardView getStudentDashboard(
            UUID studentId,
            int coursesLimit,
            int assessmentsLimit,
            int notificationsLimit) {
        Objects.requireNonNull(studentId, "studentId must not be null");
        int boundedCourses = Math.max(1, Math.min(coursesLimit, 50));
        int boundedAssessments = Math.max(1, Math.min(assessmentsLimit, 30));
        int boundedNotifications = Math.max(1, Math.min(notificationsLimit, 20));

        return dashboardQueryRepository.fetchDashboard(
                studentId,
                Instant.now(),
                boundedCourses,
                boundedAssessments,
                boundedNotifications
        );
    }
}
