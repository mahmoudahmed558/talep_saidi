package com.elsaidi.TalebSaidi.learning.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.rbac.StudentOnly;
import com.elsaidi.TalebSaidi.learning.application.StudentDashboardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller serving the unified student learning dashboard («ساحة الدار» — LRN-003).
 */
@RestController
@RequestMapping("/api/v1/student/dashboard")
@RequiredArgsConstructor
@StudentOnly
@Tag(name = "Student Dashboard", description = "Unified student home dashboard with courses, resume target, assessments, and results")
public class StudentDashboardController {

    private final StudentDashboardService studentDashboardService;

    @GetMapping
    @Operation(summary = "Retrieve authenticated student's unified dashboard («ساحة الدار»)")
    public ResponseEntity<ApiResponse<StudentDashboardView>> getMyDashboard(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestParam(defaultValue = "20") int coursesLimit,
            @RequestParam(defaultValue = "10") int assessmentsLimit,
            @RequestParam(defaultValue = "5") int notificationsLimit) {
        if (principal == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        StudentDashboardView view = studentDashboardService.getStudentDashboard(
                principal.userId(),
                coursesLimit,
                assessmentsLimit,
                notificationsLimit
        );
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(ApiResponse.success("Student dashboard retrieved successfully", view));
    }
}
