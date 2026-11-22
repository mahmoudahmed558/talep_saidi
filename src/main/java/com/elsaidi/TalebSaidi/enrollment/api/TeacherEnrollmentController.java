package com.elsaidi.TalebSaidi.enrollment.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.enrollment.application.TeacherEnrollmentService;
import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentStatus;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Teacher-space controller for viewing and managing enrolled students in a specific course
 * (ENR-001, ENR-005, TEN-003).
 */
@RestController
@RequestMapping("/api/v1/teacher/courses/{courseId}/enrollments")
@RequiredArgsConstructor
@Tag(name = "Teacher Course Enrollments", description = "Endpoints for teachers to manage students enrolled in their courses")
public class TeacherEnrollmentController {

    private final TeacherEnrollmentService teacherEnrollmentService;

    @GetMapping
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('STUDENTS_VIEW')")
    @Operation(summary = "List/search students enrolled in this course (requires STUDENTS_VIEW)")
    public ResponseEntity<ApiResponse<Page<TeacherCourseEnrollmentView>>> getCourseEnrollments(
            @PathVariable UUID courseId,
            @RequestParam(name = "status", required = false) EnrollmentStatus status,
            @RequestParam(name = "q", required = false) String query,
            @PageableDefault(size = 20) Pageable pageable) {
        Page<TeacherCourseEnrollmentView> page = teacherEnrollmentService.getCourseEnrollments(courseId, status, query, pageable);
        return ResponseEntity.ok(ApiResponse.success("Course enrollments retrieved successfully", page));
    }

    @PostMapping("/manual")
    @PreAuthorize("hasRole('TEACHER')")
    @Operation(summary = "Manually grant (or re-grant) a student enrollment in this course with mandatory reason (Teacher only, ENR-005)")
    public ResponseEntity<ApiResponse<TeacherCourseEnrollmentView>> manualEnroll(
            @PathVariable UUID courseId,
            @Valid @RequestBody ManualEnrollRequest request) {
        TeacherCourseEnrollmentView view = teacherEnrollmentService.manualEnroll(courseId, request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Student enrolled successfully", view));
    }

    @PatchMapping("/students/{studentId}/suspend")
    @PreAuthorize("hasRole('TEACHER')")
    @Operation(summary = "Temporarily suspend a student's enrollment with mandatory reason (Teacher only, ENR-005)")
    public ResponseEntity<ApiResponse<TeacherCourseEnrollmentView>> suspendEnrollment(
            @PathVariable UUID courseId,
            @PathVariable UUID studentId,
            @Valid @RequestBody EnrollmentActionRequest request) {
        TeacherCourseEnrollmentView view = teacherEnrollmentService.suspendEnrollment(courseId, studentId, request);
        return ResponseEntity.ok(ApiResponse.success("Enrollment suspended successfully", view));
    }

    @PatchMapping("/students/{studentId}/reactivate")
    @PreAuthorize("hasRole('TEACHER')")
    @Operation(summary = "Reactivate a suspended student enrollment with mandatory reason (Teacher only, ENR-005)")
    public ResponseEntity<ApiResponse<TeacherCourseEnrollmentView>> reactivateEnrollment(
            @PathVariable UUID courseId,
            @PathVariable UUID studentId,
            @Valid @RequestBody EnrollmentActionRequest request) {
        TeacherCourseEnrollmentView view = teacherEnrollmentService.reactivateEnrollment(courseId, studentId, request);
        return ResponseEntity.ok(ApiResponse.success("Enrollment reactivated successfully", view));
    }

    @PatchMapping("/students/{studentId}/revoke")
    @PreAuthorize("hasRole('TEACHER')")
    @Operation(summary = "Permanently revoke a student's enrollment with mandatory reason and block access immediately (Teacher only, ENR-005)")
    public ResponseEntity<ApiResponse<TeacherCourseEnrollmentView>> revokeEnrollment(
            @PathVariable UUID courseId,
            @PathVariable UUID studentId,
            @Valid @RequestBody EnrollmentActionRequest request) {
        TeacherCourseEnrollmentView view = teacherEnrollmentService.revokeEnrollment(courseId, studentId, request);
        return ResponseEntity.ok(ApiResponse.success("Enrollment revoked successfully", view));
    }

    @PatchMapping("/students/{studentId}/expiration")
    @PreAuthorize("hasRole('TEACHER')")
    @Operation(summary = "Extend or update a student's enrollment expiration date with mandatory reason (Teacher only, ENR-005)")
    public ResponseEntity<ApiResponse<TeacherCourseEnrollmentView>> updateExpiration(
            @PathVariable UUID courseId,
            @PathVariable UUID studentId,
            @Valid @RequestBody UpdateEnrollmentExpirationRequest request) {
        TeacherCourseEnrollmentView view = teacherEnrollmentService.updateEnrollmentExpiration(courseId, studentId, request);
        return ResponseEntity.ok(ApiResponse.success("Enrollment expiration updated successfully", view));
    }
}
