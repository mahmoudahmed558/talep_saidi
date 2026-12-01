package com.elsaidi.TalebSaidi.catalog.api;

import com.elsaidi.TalebSaidi.catalog.application.CatalogCourseService;
import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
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
 * Tenant-isolated course management API (CAT-001).
 * Restricted to active {@code TEACHER} owners and {@code MODERATOR} assistants holding {@code CONTENT_WRITE}.
 * Archival and restoration to draft are strictly limited to the owning {@code TEACHER}.
 */
@RestController
@RequestMapping("/api/v1/teacher/courses")
@RequiredArgsConstructor
@Tag(name = "Catalog Courses (Teacher Space)", description = "Scoped course CRUD and visibility/archival management")
public class CatalogCourseController {

    private final CatalogCourseService catalogCourseService;

    @PostMapping
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('CONTENT_WRITE')")
    @Operation(summary = "Create a new DRAFT course within the authenticated teacher space")
    public ResponseEntity<ApiResponse<CourseView>> createCourse(
            @Valid @RequestBody CreateCourseRequest request) {
        CourseView view = catalogCourseService.createCourse(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Draft course created successfully", view));
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('CONTENT_WRITE')")
    @Operation(summary = "List courses belonging strictly to the authenticated teacher space")
    public ResponseEntity<ApiResponse<Page<CourseView>>> listCourses(
            @RequestParam(name = "status", required = false) CourseStatus status,
            @RequestParam(name = "gradeLevel", required = false) CourseGradeLevel gradeLevel,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        Page<CourseView> courses = catalogCourseService.listMyCourses(status, gradeLevel, page, size);
        return ResponseEntity.ok(ApiResponse.success("Courses retrieved successfully", courses));
    }

    @GetMapping("/{courseId}")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('CONTENT_WRITE')")
    @Operation(summary = "Retrieve course details owned by the authenticated teacher space")
    public ResponseEntity<ApiResponse<CourseView>> getCourse(@PathVariable UUID courseId) {
        CourseView view = catalogCourseService.getCourse(courseId);
        return ResponseEntity.ok(ApiResponse.success("Course retrieved successfully", view));
    }

    @PutMapping("/{courseId}")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('CONTENT_WRITE')")
    @Operation(summary = "Update a DRAFT or REJECTED course inside the authenticated teacher space")
    public ResponseEntity<ApiResponse<CourseView>> updateCourse(
            @PathVariable UUID courseId,
            @Valid @RequestBody UpdateCourseRequest request) {
        CourseView view = catalogCourseService.updateCourse(courseId, request);
        return ResponseEntity.ok(ApiResponse.success("Course updated successfully", view));
    }

    @PostMapping("/{courseId}/submit")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('CONTENT_WRITE')")
    @Operation(summary = "Submit a DRAFT or REJECTED course for teacher review (CAT-006)")
    public ResponseEntity<ApiResponse<CourseView>> submitCourse(
            @PathVariable UUID courseId,
            @Valid @RequestBody(required = false) ContentWorkflowActionRequest request) {
        CourseView view = catalogCourseService.submitCourseForReview(courseId, request);
        return ResponseEntity.ok(ApiResponse.success("Course submitted for review successfully", view));
    }

    @PostMapping("/{courseId}/approve")
    @TeacherOnly
    @Operation(summary = "Approve a PENDING_REVIEW course (TEACHER owner only, separated from publish)")
    public ResponseEntity<ApiResponse<CourseView>> approveCourse(
            @PathVariable UUID courseId,
            @Valid @RequestBody(required = false) ContentWorkflowActionRequest request) {
        CourseView view = catalogCourseService.approveCourse(courseId, request);
        return ResponseEntity.ok(ApiResponse.success("Course approved successfully", view));
    }

    @PostMapping("/{courseId}/reject")
    @TeacherOnly
    @Operation(summary = "Reject a PENDING_REVIEW course with mandatory review note (TEACHER owner only)")
    public ResponseEntity<ApiResponse<CourseView>> rejectCourse(
            @PathVariable UUID courseId,
            @Valid @RequestBody(required = false) ContentWorkflowActionRequest request) {
        CourseView view = catalogCourseService.rejectCourse(courseId, request);
        return ResponseEntity.ok(ApiResponse.success("Course rejected successfully", view));
    }

    @PostMapping("/{courseId}/publish")
    @TeacherOnly
    @Operation(summary = "Publish an APPROVED course (TEACHER owner only, CAT-006)")
    public ResponseEntity<ApiResponse<CourseView>> publishCourse(@PathVariable UUID courseId) {
        CourseView view = catalogCourseService.publishCourse(courseId);
        return ResponseEntity.ok(ApiResponse.success("Course published successfully", view));
    }

    @PostMapping("/{courseId}/direct-publish")
    @TeacherOnly
    @Operation(summary = "Approve and publish a course directly as TEACHER owner while preserving full review & audit trail")
    public ResponseEntity<ApiResponse<CourseView>> directPublishCourse(
            @PathVariable UUID courseId,
            @Valid @RequestBody(required = false) ContentWorkflowActionRequest request) {
        CourseView view = catalogCourseService.directPublishCourse(courseId, request);
        return ResponseEntity.ok(ApiResponse.success("Course approved and published directly", view));
    }

    @PostMapping(value = "/{courseId}/cover", consumes = org.springframework.http.MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('CONTENT_WRITE')")
    @Operation(summary = "Upload and sanitize a course cover image (JPEG/PNG/WebP only; SVG forbidden)")
    public ResponseEntity<ApiResponse<CourseView>> uploadCourseCover(
            @PathVariable UUID courseId,
            @org.springframework.web.bind.annotation.RequestPart("file") org.springframework.web.multipart.MultipartFile file)
            throws java.io.IOException {
        CourseView view = catalogCourseService.uploadCourseCover(
                courseId,
                file != null ? file.getBytes() : new byte[0],
                file != null ? file.getContentType() : null
        );
        return ResponseEntity.ok(ApiResponse.success("Course cover uploaded successfully", view));
    }

    @PatchMapping("/{courseId}/archive")
    @TeacherOnly
    @Operation(summary = "Hide/archive a course logically (TEACHER owner only, BR-13)")
    public ResponseEntity<ApiResponse<CourseView>> archiveCourse(@PathVariable UUID courseId) {
        CourseView view = catalogCourseService.archiveCourse(courseId);
        return ResponseEntity.ok(ApiResponse.success("Course archived successfully", view));
    }

    @PatchMapping("/{courseId}/restore")
    @TeacherOnly
    @Operation(summary = "Restore an archived course back to DRAFT state (TEACHER owner only)")
    public ResponseEntity<ApiResponse<CourseView>> restoreCourse(@PathVariable UUID courseId) {
        CourseView view = catalogCourseService.restoreCourseToDraft(courseId);
        return ResponseEntity.ok(ApiResponse.success("Course restored to draft successfully", view));
    }
}
