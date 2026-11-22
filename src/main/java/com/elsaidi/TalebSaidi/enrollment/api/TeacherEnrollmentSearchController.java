package com.elsaidi.TalebSaidi.enrollment.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.api.PageResponse;
import com.elsaidi.TalebSaidi.enrollment.application.TeacherEnrollmentService;
import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Teacher-scoped cross-course student subscription search endpoint (ENR-005, TEN-003).
 */
@RestController
@RequestMapping("/api/v1/teacher/enrollments")
@RequiredArgsConstructor
@Tag(name = "Teacher Enrollments Search", description = "Teacher-scoped student subscription search across owned courses")
public class TeacherEnrollmentSearchController {

    private final TeacherEnrollmentService teacherEnrollmentService;

    @GetMapping
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('STUDENTS_VIEW')")
    @Operation(summary = "Search enrolled students across the teacher's courses by name, phone, courseId, or status (requires STUDENTS_VIEW)")
    public ResponseEntity<ApiResponse<PageResponse<TeacherCourseEnrollmentView>>> searchEnrollments(
            @RequestParam(name = "courseId", required = false) UUID courseId,
            @RequestParam(name = "status", required = false) EnrollmentStatus status,
            @RequestParam(name = "q", required = false) String query,
            @PageableDefault(size = 20) Pageable pageable) {
        Page<TeacherCourseEnrollmentView> page = teacherEnrollmentService.searchTeacherEnrollments(
                courseId, status, query, pageable);
        return ResponseEntity.ok(ApiResponse.success(
                "Teacher enrollments retrieved successfully",
                PageResponse.of(page)));
    }
}
