package com.elsaidi.TalebSaidi.catalog.api;

import com.elsaidi.TalebSaidi.catalog.application.AdminCourseOversightService;
import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.catalog.domain.CourseStatus;
import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.api.PageResponse;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.rbac.SuperAdminOnly;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Super Admin Global Course Oversight API supporting non-destructive emergency suspension
 * and restoration (strictly distinct from archival or deletion) (Wave 07 — ISS-01).
 */
@RestController
@RequestMapping("/api/v1/admin/courses")
@RequiredArgsConstructor
@SuperAdminOnly
@Tag(name = "Admin Global Course Oversight", description = "Global course inspection, emergency suspension, and restoration")
public class AdminCourseOversightController {

    private final AdminCourseOversightService oversightService;

    @GetMapping
    @Operation(summary = "List and filter courses globally across all teacher spaces")
    public ResponseEntity<ApiResponse<PageResponse<AdminCourseOversightView>>> listCourses(
            @RequestParam(name = "status", required = false) CourseStatus status,
            @RequestParam(name = "adminSuspended", required = false) Boolean adminSuspended,
            @RequestParam(name = "teacherId", required = false) UUID teacherId,
            @RequestParam(name = "gradeLevel", required = false) CourseGradeLevel gradeLevel,
            @RequestParam(name = "q", required = false) String query,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        PageResponse<AdminCourseOversightView> result = oversightService.listGlobalCourses(
                status, adminSuspended, teacherId, gradeLevel, query, page, size);
        return ResponseEntity.ok(ApiResponse.success("Global courses retrieved successfully", result));
    }

    @PostMapping("/{courseId}/emergency-suspend")
    @Operation(summary = "Emergency-suspend (hide/unpublish) a course without archiving or deleting its data")
    public ResponseEntity<ApiResponse<AdminCourseOversightView>> emergencySuspend(
            @PathVariable UUID courseId,
            @Valid @RequestBody AdminCourseReasonRequest request,
            @AuthenticationPrincipal AuthenticatedUser actor) {
        AdminCourseOversightView updated = oversightService.emergencySuspendCourse(courseId, request.reason(), actor);
        return ResponseEntity.ok(ApiResponse.success("Course emergency-suspended successfully", updated));
    }

    @PostMapping("/{courseId}/restore-suspension")
    @Operation(summary = "Lift Super Admin emergency suspension on a course with mandatory audit reason")
    public ResponseEntity<ApiResponse<AdminCourseOversightView>> restoreSuspension(
            @PathVariable UUID courseId,
            @Valid @RequestBody AdminCourseReasonRequest request,
            @AuthenticationPrincipal AuthenticatedUser actor) {
        AdminCourseOversightView updated = oversightService.restoreSuspendedCourse(courseId, request.reason(), actor);
        return ResponseEntity.ok(ApiResponse.success("Course suspension lifted successfully", updated));
    }
}
