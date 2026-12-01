package com.elsaidi.TalebSaidi.catalog.api;

import com.elsaidi.TalebSaidi.catalog.application.CatalogLearningPathService;
import com.elsaidi.TalebSaidi.catalog.domain.CourseStatus;
import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.security.rbac.TeacherOnly;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Teacher-scoped endpoints for creating, curating, ordering, and publishing learning paths (CAT-004).
 */
@RestController
@RequestMapping("/api/v1/teacher/learning-paths")
@RequiredArgsConstructor
@Tag(name = "Teacher Learning Paths", description = "Endpoints for teachers and staff to manage sequenced learning paths")
public class CatalogLearningPathController {

    private final CatalogLearningPathService catalogLearningPathService;

    @PostMapping
    @Operation(summary = "Create a draft learning path")
    public ResponseEntity<ApiResponse<TeacherLearningPathView>> createLearningPath(
            @Valid @RequestBody CreateLearningPathRequest request) {
        TeacherLearningPathView view = catalogLearningPathService.createLearningPath(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Learning path created successfully", view));
    }

    @GetMapping
    @Operation(summary = "List learning paths within teacher space")
    public ResponseEntity<ApiResponse<Page<TeacherLearningPathView>>> listLearningPaths(
            @RequestParam(required = false) CourseStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        Page<TeacherLearningPathView> paths = catalogLearningPathService.listMyLearningPaths(status, page, size);
        return ResponseEntity.ok(ApiResponse.success("Learning paths retrieved successfully", paths));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get learning path details with ordered courses")
    public ResponseEntity<ApiResponse<TeacherLearningPathView>> getLearningPath(@PathVariable UUID id) {
        TeacherLearningPathView view = catalogLearningPathService.getLearningPath(id);
        return ResponseEntity.ok(ApiResponse.success("Learning path retrieved successfully", view));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update learning path details")
    public ResponseEntity<ApiResponse<TeacherLearningPathView>> updateLearningPath(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateLearningPathRequest request) {
        TeacherLearningPathView view = catalogLearningPathService.updateLearningPath(id, request);
        return ResponseEntity.ok(ApiResponse.success("Learning path updated successfully", view));
    }

    @PutMapping("/{id}/courses")
    @Operation(summary = "Set and order courses in a learning path")
    public ResponseEntity<ApiResponse<TeacherLearningPathView>> setPathCourses(
            @PathVariable UUID id,
            @Valid @RequestBody SetLearningPathCoursesRequest request) {
        TeacherLearningPathView view = catalogLearningPathService.setPathCourses(id, request);
        return ResponseEntity.ok(ApiResponse.success("Learning path courses updated successfully", view));
    }

    @PutMapping("/{id}/courses/reorder")
    @Operation(summary = "Atomically reorder courses within a learning path")
    public ResponseEntity<ApiResponse<TeacherLearningPathView>> reorderPathCourses(
            @PathVariable UUID id,
            @Valid @RequestBody ReorderLearningPathCoursesRequest request) {
        TeacherLearningPathView view = catalogLearningPathService.reorderPathCourses(id, request);
        return ResponseEntity.ok(ApiResponse.success("Learning path courses reordered successfully", view));
    }

    @PostMapping("/{id}/courses")
    @Operation(summary = "Add a course to learning path")
    public ResponseEntity<ApiResponse<TeacherLearningPathView>> addCourseToPath(
            @PathVariable UUID id,
            @Valid @RequestBody AddCourseToPathRequest request) {
        TeacherLearningPathView view = catalogLearningPathService.addCourseToPath(id, request);
        return ResponseEntity.ok(ApiResponse.success("Course added to learning path successfully", view));
    }

    @DeleteMapping("/{id}/courses/{courseId}")
    @Operation(summary = "Remove a course from learning path")
    public ResponseEntity<ApiResponse<TeacherLearningPathView>> removeCourseFromPath(
            @PathVariable UUID id,
            @PathVariable UUID courseId) {
        TeacherLearningPathView view = catalogLearningPathService.removeCourseFromPath(id, courseId);
        return ResponseEntity.ok(ApiResponse.success("Course removed from learning path successfully", view));
    }

    @PostMapping("/{id}/submit")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('CONTENT_WRITE')")
    @Operation(summary = "Submit a DRAFT or REJECTED learning path for teacher review (CAT-006)")
    public ResponseEntity<ApiResponse<TeacherLearningPathView>> submitLearningPath(
            @PathVariable UUID id,
            @Valid @RequestBody(required = false) ContentWorkflowActionRequest request) {
        TeacherLearningPathView view = catalogLearningPathService.submitLearningPathForReview(id, request);
        return ResponseEntity.ok(ApiResponse.success("Learning path submitted for review successfully", view));
    }

    @PostMapping("/{id}/approve")
    @TeacherOnly
    @Operation(summary = "Approve a PENDING_REVIEW learning path (TEACHER owner only, separated from publish)")
    public ResponseEntity<ApiResponse<TeacherLearningPathView>> approveLearningPath(
            @PathVariable UUID id,
            @Valid @RequestBody(required = false) ContentWorkflowActionRequest request) {
        TeacherLearningPathView view = catalogLearningPathService.approveLearningPath(id, request);
        return ResponseEntity.ok(ApiResponse.success("Learning path approved successfully", view));
    }

    @PostMapping("/{id}/reject")
    @TeacherOnly
    @Operation(summary = "Reject a PENDING_REVIEW learning path with mandatory review note (TEACHER owner only)")
    public ResponseEntity<ApiResponse<TeacherLearningPathView>> rejectLearningPath(
            @PathVariable UUID id,
            @Valid @RequestBody(required = false) ContentWorkflowActionRequest request) {
        TeacherLearningPathView view = catalogLearningPathService.rejectLearningPath(id, request);
        return ResponseEntity.ok(ApiResponse.success("Learning path rejected successfully", view));
    }

    @PatchMapping("/{id}/publish")
    @TeacherOnly
    @Operation(summary = "Publish learning path (Teacher owner only)")
    public ResponseEntity<ApiResponse<TeacherLearningPathView>> publishLearningPath(@PathVariable UUID id) {
        TeacherLearningPathView view = catalogLearningPathService.publishLearningPath(id);
        return ResponseEntity.ok(ApiResponse.success("Learning path published successfully", view));
    }

    @PostMapping("/{id}/direct-publish")
    @TeacherOnly
    @Operation(summary = "Approve and publish a learning path directly as TEACHER owner while preserving review & audit trail")
    public ResponseEntity<ApiResponse<TeacherLearningPathView>> directPublishLearningPath(
            @PathVariable UUID id,
            @Valid @RequestBody(required = false) ContentWorkflowActionRequest request) {
        TeacherLearningPathView view = catalogLearningPathService.directPublishLearningPath(id, request);
        return ResponseEntity.ok(ApiResponse.success("Learning path approved and published directly", view));
    }

    @PatchMapping("/{id}/archive")
    @TeacherOnly
    @Operation(summary = "Archive learning path (Teacher owner only)")
    public ResponseEntity<ApiResponse<TeacherLearningPathView>> archiveLearningPath(@PathVariable UUID id) {
        TeacherLearningPathView view = catalogLearningPathService.archiveLearningPath(id);
        return ResponseEntity.ok(ApiResponse.success("Learning path archived successfully", view));
    }

    @PatchMapping("/{id}/restore")
    @TeacherOnly
    @Operation(summary = "Restore archived learning path to draft (Teacher owner only)")
    public ResponseEntity<ApiResponse<TeacherLearningPathView>> restoreLearningPathToDraft(@PathVariable UUID id) {
        TeacherLearningPathView view = catalogLearningPathService.restoreLearningPathToDraft(id);
        return ResponseEntity.ok(ApiResponse.success("Learning path restored to draft successfully", view));
    }
}
