package com.elsaidi.TalebSaidi.catalog.api;

import com.elsaidi.TalebSaidi.catalog.application.CatalogLessonService;
import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.security.rbac.TeacherOnly;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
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

import java.util.List;
import java.util.UUID;

/**
 * Tenant-isolated lesson, attachment resource, and content publishing workflow API (CAT-003, CAT-006).
 *
 * <p>Authoring and submission require {@code CONTENT_WRITE}; approval, rejection, publication,
 * soft-delete/archival, and restoration are strictly restricted to the owning {@code TEACHER} (BR-02, BR-13).</p>
 */
@RestController
@RequestMapping("/api/v1/teacher/courses/{courseId}")
@RequiredArgsConstructor
@Tag(name = "Catalog Lessons & Resources (Teacher Space)", description = "Lesson CRUD, attachments, ordering, and publishing workflow")
public class CatalogLessonController {

    private final CatalogLessonService lessonService;

    @PostMapping("/sections/{sectionId}/lessons")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('CONTENT_WRITE')")
    @Operation(summary = "Create a new DRAFT lesson inside a course section")
    public ResponseEntity<ApiResponse<LessonView>> createLesson(
            @PathVariable UUID courseId,
            @PathVariable UUID sectionId,
            @Valid @RequestBody CreateLessonRequest request) {
        LessonView view = lessonService.createLesson(courseId, sectionId, request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Draft lesson created successfully", view));
    }

    @GetMapping("/lessons")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('CONTENT_WRITE')")
    @Operation(summary = "List lessons in a course (optionally filtered by sectionId)")
    public ResponseEntity<ApiResponse<List<LessonView>>> listLessons(
            @PathVariable UUID courseId,
            @RequestParam(name = "sectionId", required = false) UUID sectionId) {
        List<LessonView> lessons = lessonService.listCourseLessons(courseId, sectionId);
        return ResponseEntity.ok(ApiResponse.success("Lessons retrieved successfully", lessons));
    }

    @GetMapping("/lessons/{lessonId}")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('CONTENT_WRITE')")
    @Operation(summary = "Retrieve lesson details including attachments and media readiness")
    public ResponseEntity<ApiResponse<LessonView>> getLesson(
            @PathVariable UUID courseId,
            @PathVariable UUID lessonId) {
        LessonView view = lessonService.getLesson(courseId, lessonId);
        return ResponseEntity.ok(ApiResponse.success("Lesson retrieved successfully", view));
    }

    @PutMapping("/lessons/{lessonId}")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('CONTENT_WRITE')")
    @Operation(summary = "Update a DRAFT or REJECTED lesson")
    public ResponseEntity<ApiResponse<LessonView>> updateLesson(
            @PathVariable UUID courseId,
            @PathVariable UUID lessonId,
            @Valid @RequestBody UpdateLessonRequest request) {
        LessonView view = lessonService.updateLesson(courseId, lessonId, request);
        return ResponseEntity.ok(ApiResponse.success("Lesson updated successfully", view));
    }

    @PutMapping("/sections/{sectionId}/lessons/reorder")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('CONTENT_WRITE')")
    @Operation(summary = "Atomically reorder lessons within a course section")
    public ResponseEntity<ApiResponse<List<LessonView>>> reorderLessons(
            @PathVariable UUID courseId,
            @PathVariable UUID sectionId,
            @Valid @RequestBody ReorderLessonsRequest request) {
        List<LessonView> reordered = lessonService.reorderLessons(courseId, sectionId, request);
        return ResponseEntity.ok(ApiResponse.success("Lessons reordered successfully", reordered));
    }

    // ==================== Lesson Attachments ====================

    @PostMapping("/lessons/{lessonId}/attachments")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('CONTENT_WRITE')")
    @Operation(summary = "Register a study attachment resource on a DRAFT or REJECTED lesson")
    public ResponseEntity<ApiResponse<LessonAttachmentView>> addAttachment(
            @PathVariable UUID courseId,
            @PathVariable UUID lessonId,
            @Valid @RequestBody CreateLessonAttachmentRequest request) {
        LessonAttachmentView view = lessonService.addAttachment(courseId, lessonId, request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Lesson attachment added successfully", view));
    }

    @PostMapping(value = "/lessons/{lessonId}/attachments/upload", consumes = org.springframework.http.MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('CONTENT_WRITE')")
    @Operation(summary = "Upload a validated private PDF attachment onto a DRAFT or REJECTED lesson")
    public ResponseEntity<ApiResponse<LessonAttachmentView>> uploadPdfAttachment(
            @PathVariable UUID courseId,
            @PathVariable UUID lessonId,
            @org.springframework.web.bind.annotation.RequestPart("file") org.springframework.web.multipart.MultipartFile file,
            @RequestParam(value = "title", required = false) String title)
            throws java.io.IOException {
        LessonAttachmentView view = lessonService.uploadPdfAttachment(
                courseId,
                lessonId,
                file != null ? file.getBytes() : new byte[0],
                file != null ? file.getOriginalFilename() : null,
                title
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("PDF attachment uploaded and verified successfully", view));
    }

    @PostMapping("/lessons/{lessonId}/attachments/{attachmentId}/ticket")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('CONTENT_WRITE')")
    @Operation(summary = "Mint short-lived signed download ticket for teacher/moderator verification of a private attachment")
    public ResponseEntity<ApiResponse<AttachmentDownloadTicketView>> createTeacherAttachmentTicket(
            @PathVariable UUID courseId,
            @PathVariable UUID lessonId,
            @PathVariable UUID attachmentId) {
        AttachmentDownloadTicketView ticket =
                lessonService.createTeacherAttachmentDownloadTicket(courseId, lessonId, attachmentId);
        return ResponseEntity.ok(ApiResponse.success("Attachment download ticket minted successfully", ticket));
    }

    @PostMapping(value = "/lessons/{lessonId}/thumbnail", consumes = org.springframework.http.MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('CONTENT_WRITE')")
    @Operation(summary = "Upload and sanitize a lesson thumbnail image (JPEG/PNG/WebP only; SVG forbidden)")
    public ResponseEntity<ApiResponse<LessonView>> uploadLessonThumbnail(
            @PathVariable UUID courseId,
            @PathVariable UUID lessonId,
            @org.springframework.web.bind.annotation.RequestPart("file") org.springframework.web.multipart.MultipartFile file)
            throws java.io.IOException {
        LessonView view = lessonService.uploadLessonThumbnail(
                courseId,
                lessonId,
                file != null ? file.getBytes() : new byte[0],
                file != null ? file.getContentType() : null
        );
        return ResponseEntity.ok(ApiResponse.success("Lesson thumbnail uploaded successfully", view));
    }

    @GetMapping("/lessons/{lessonId}/attachments")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('CONTENT_WRITE')")
    @Operation(summary = "List study attachments linked to a lesson")
    public ResponseEntity<ApiResponse<List<LessonAttachmentView>>> listAttachments(
            @PathVariable UUID courseId,
            @PathVariable UUID lessonId) {
        List<LessonAttachmentView> attachments = lessonService.listAttachments(courseId, lessonId);
        return ResponseEntity.ok(ApiResponse.success("Lesson attachments retrieved successfully", attachments));
    }

    @DeleteMapping("/lessons/{lessonId}/attachments/{attachmentId}")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('CONTENT_WRITE')")
    @Operation(summary = "Remove a study attachment from a DRAFT or REJECTED lesson")
    public ResponseEntity<ApiResponse<Void>> removeAttachment(
            @PathVariable UUID courseId,
            @PathVariable UUID lessonId,
            @PathVariable UUID attachmentId) {
        lessonService.removeAttachment(courseId, lessonId, attachmentId);
        return ResponseEntity.ok(ApiResponse.success("Lesson attachment removed successfully", null));
    }

    // ==================== Publishing Workflow State Machine (CAT-006) ====================

    @PostMapping("/lessons/{lessonId}/submit")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('CONTENT_WRITE')")
    @Operation(summary = "Submit a DRAFT or REJECTED lesson for teacher review")
    public ResponseEntity<ApiResponse<LessonView>> submitLesson(
            @PathVariable UUID courseId,
            @PathVariable UUID lessonId,
            @Valid @RequestBody(required = false) ContentWorkflowActionRequest request) {
        LessonView view = lessonService.submitLessonForReview(courseId, lessonId, request);
        return ResponseEntity.ok(ApiResponse.success("Lesson submitted for review successfully", view));
    }

    @PostMapping("/lessons/{lessonId}/approve")
    @TeacherOnly
    @Operation(summary = "Approve a PENDING_REVIEW lesson with verified READY media (TEACHER owner only, separated from publish)")
    public ResponseEntity<ApiResponse<LessonView>> approveLesson(
            @PathVariable UUID courseId,
            @PathVariable UUID lessonId,
            @Valid @RequestBody(required = false) ContentWorkflowActionRequest request) {
        LessonView view = lessonService.approveLesson(courseId, lessonId, request);
        return ResponseEntity.ok(ApiResponse.success("Lesson approved successfully", view));
    }

    @PostMapping("/lessons/{lessonId}/reject")
    @TeacherOnly
    @Operation(summary = "Reject a PENDING_REVIEW lesson with mandatory review note (TEACHER owner only)")
    public ResponseEntity<ApiResponse<LessonView>> rejectLesson(
            @PathVariable UUID courseId,
            @PathVariable UUID lessonId,
            @Valid @RequestBody(required = false) ContentWorkflowActionRequest request) {
        LessonView view = lessonService.rejectLesson(courseId, lessonId, request);
        return ResponseEntity.ok(ApiResponse.success("Lesson rejected successfully", view));
    }

    @PostMapping("/lessons/{lessonId}/publish")
    @TeacherOnly
    @Operation(summary = "Publish an APPROVED lesson with verified READY media (TEACHER owner only)")
    public ResponseEntity<ApiResponse<LessonView>> publishLesson(
            @PathVariable UUID courseId,
            @PathVariable UUID lessonId) {
        LessonView view = lessonService.publishLesson(courseId, lessonId);
        return ResponseEntity.ok(ApiResponse.success("Lesson published successfully", view));
    }

    @PostMapping("/lessons/{lessonId}/direct-publish")
    @TeacherOnly
    @Operation(summary = "Approve and publish a lesson directly as TEACHER owner after all delivery & media checks")
    public ResponseEntity<ApiResponse<LessonView>> directPublishLesson(
            @PathVariable UUID courseId,
            @PathVariable UUID lessonId,
            @Valid @RequestBody(required = false) ContentWorkflowActionRequest request) {
        LessonView view = lessonService.directPublishLesson(courseId, lessonId, request);
        return ResponseEntity.ok(ApiResponse.success("Lesson approved and published directly", view));
    }

    @DeleteMapping("/lessons/{lessonId}")
    @TeacherOnly
    @Operation(summary = "Soft-delete / archive a lesson logically (TEACHER owner only, BR-13)")
    public ResponseEntity<ApiResponse<LessonView>> softDeleteLesson(
            @PathVariable UUID courseId,
            @PathVariable UUID lessonId,
            @Valid @RequestBody(required = false) ContentWorkflowActionRequest request) {
        LessonView view = lessonService.softDeleteLesson(courseId, lessonId, request);
        return ResponseEntity.ok(ApiResponse.success("Lesson soft-deleted (archived) successfully", view));
    }

    @PatchMapping("/lessons/{lessonId}/restore")
    @TeacherOnly
    @Operation(summary = "Restore an archived/soft-deleted lesson back to DRAFT (TEACHER owner only)")
    public ResponseEntity<ApiResponse<LessonView>> restoreLesson(
            @PathVariable UUID courseId,
            @PathVariable UUID lessonId,
            @Valid @RequestBody(required = false) ContentWorkflowActionRequest request) {
        LessonView view = lessonService.restoreLessonToDraft(courseId, lessonId, request);
        return ResponseEntity.ok(ApiResponse.success("Lesson restored to draft successfully", view));
    }
}
