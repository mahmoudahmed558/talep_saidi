package com.elsaidi.TalebSaidi.enrollment.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.enrollment.application.TeacherEnrollmentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Teacher-space controller for viewing and managing enrolled students (ENR-001, TEN-003).
 */
@RestController
@RequestMapping("/api/v1/teacher/courses/{courseId}/enrollments")
@RequiredArgsConstructor
@Tag(name = "Teacher Course Enrollments", description = "Endpoints for teachers to manage students enrolled in their courses")
public class TeacherEnrollmentController {

    private final TeacherEnrollmentService teacherEnrollmentService;

    @GetMapping
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('STUDENTS_VIEW')")
    @Operation(summary = "List students enrolled in this course (requires STUDENTS_VIEW)")
    public ResponseEntity<ApiResponse<Page<TeacherCourseEnrollmentView>>> getCourseEnrollments(
            @PathVariable UUID courseId,
            @PageableDefault(size = 20) Pageable pageable) {
        Page<TeacherCourseEnrollmentView> page = teacherEnrollmentService.getCourseEnrollments(courseId, pageable);
        return ResponseEntity.ok(ApiResponse.success("Course enrollments retrieved successfully", page));
    }

    @PostMapping("/manual")
    @PreAuthorize("hasRole('TEACHER')")
    @Operation(summary = "Manually enroll a student in this course (Teacher only)")
    public ResponseEntity<ApiResponse<TeacherCourseEnrollmentView>> manualEnroll(
            @PathVariable UUID courseId,
            @Valid @RequestBody ManualEnrollRequest request) {
        TeacherCourseEnrollmentView view = teacherEnrollmentService.manualEnroll(courseId, request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Student enrolled successfully", view));
    }

    @PatchMapping("/students/{studentId}/suspend")
    @PreAuthorize("hasRole('TEACHER')")
    @Operation(summary = "Suspend a student's enrollment in this course (Teacher only)")
    public ResponseEntity<ApiResponse<TeacherCourseEnrollmentView>> suspendEnrollment(
            @PathVariable UUID courseId,
            @PathVariable UUID studentId) {
        TeacherCourseEnrollmentView view = teacherEnrollmentService.suspendEnrollment(courseId, studentId);
        return ResponseEntity.ok(ApiResponse.success("Enrollment suspended successfully", view));
    }

    @PatchMapping("/students/{studentId}/reactivate")
    @PreAuthorize("hasRole('TEACHER')")
    @Operation(summary = "Reactivate a student's enrollment in this course (Teacher only)")
    public ResponseEntity<ApiResponse<TeacherCourseEnrollmentView>> reactivateEnrollment(
            @PathVariable UUID courseId,
            @PathVariable UUID studentId) {
        TeacherCourseEnrollmentView view = teacherEnrollmentService.reactivateEnrollment(courseId, studentId);
        return ResponseEntity.ok(ApiResponse.success("Enrollment reactivated successfully", view));
    }
}
