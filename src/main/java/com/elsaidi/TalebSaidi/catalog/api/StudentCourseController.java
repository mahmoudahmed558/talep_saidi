package com.elsaidi.TalebSaidi.catalog.api;

import com.elsaidi.TalebSaidi.catalog.application.StudentCourseCatalogService;
import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.media.application.VideoWatermarkView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Student & visitor content delivery endpoints enforcing BR-01, free preview, active enrollment,
 * dynamic watermarking, and secure temporary attachment links (CAT-007, ENR-001, MED-005, MED-007, MED-008).
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@Tag(name = "Student & Public Course Content", description = "Endpoints for viewing lessons, attachments, and syllabus with access gating")
public class StudentCourseController {

    private final StudentCourseCatalogService studentCourseCatalogService;

    @GetMapping("/courses/{courseId}/lessons/{lessonId}")
    @Operation(summary = "View lesson details (Free preview or Active enrollment required)")
    public ResponseEntity<ApiResponse<StudentLessonView>> getLesson(
            @PathVariable UUID courseId,
            @PathVariable UUID lessonId,
            @AuthenticationPrincipal AuthenticatedUser user) {
        StudentLessonView view = studentCourseCatalogService.getLesson(courseId, lessonId, user);
        return ResponseEntity.ok(ApiResponse.success("Lesson retrieved successfully", view));
    }

    @GetMapping("/student/courses/{courseId}/lessons/{lessonId}")
    @Operation(summary = "Student portal lesson view (alias for student workspace)")
    public ResponseEntity<ApiResponse<StudentLessonView>> getStudentLesson(
            @PathVariable UUID courseId,
            @PathVariable UUID lessonId,
            @AuthenticationPrincipal AuthenticatedUser user) {
        StudentLessonView view = studentCourseCatalogService.getLesson(courseId, lessonId, user);
        return ResponseEntity.ok(ApiResponse.success("Lesson retrieved successfully", view));
    }

    @GetMapping("/courses/{courseId}/lessons/{lessonId}/attachments/{attachmentId}")
    @Operation(summary = "Access lesson attachment resource (Free preview or Active enrollment required)")
    public ResponseEntity<ApiResponse<StudentAttachmentView>> getAttachment(
            @PathVariable UUID courseId,
            @PathVariable UUID lessonId,
            @PathVariable UUID attachmentId,
            @AuthenticationPrincipal AuthenticatedUser user) {
        StudentAttachmentView view = studentCourseCatalogService.getAttachment(courseId, lessonId, attachmentId, user);
        return ResponseEntity.ok(ApiResponse.success("Attachment retrieved successfully", view));
    }

    @GetMapping("/courses/{courseId}/syllabus")
    @Operation(summary = "View course syllabus with lock/unlock status per lesson")
    public ResponseEntity<ApiResponse<StudentCourseSyllabusView>> getSyllabus(
            @PathVariable UUID courseId,
            @AuthenticationPrincipal AuthenticatedUser user) {
        StudentCourseSyllabusView view = studentCourseCatalogService.getCourseSyllabus(courseId, user);
        return ResponseEntity.ok(ApiResponse.success("Syllabus retrieved successfully", view));
    }

    @PostMapping("/courses/{courseId}/lessons/{lessonId}/playback")
    @Operation(summary = "Mint short-lived signed HLS playback URL (Free preview or Enrolled + active session/device)")
    public ResponseEntity<ApiResponse<LessonPlaybackView>> authorizePlayback(
            @PathVariable UUID courseId,
            @PathVariable UUID lessonId,
            @RequestHeader(name = "X-Device-Fingerprint", required = false) String deviceFingerprint,
            @AuthenticationPrincipal AuthenticatedUser user) {
        LessonPlaybackView view = studentCourseCatalogService.authorizeLessonPlayback(
                courseId, lessonId, user, deviceFingerprint);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore().mustRevalidate())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(ApiResponse.success("Signed playback authorized successfully", view));
    }

    @PostMapping("/student/courses/{courseId}/lessons/{lessonId}/playback")
    @Operation(summary = "Student portal signed HLS playback authorization endpoint")
    public ResponseEntity<ApiResponse<LessonPlaybackView>> authorizeStudentPlayback(
            @PathVariable UUID courseId,
            @PathVariable UUID lessonId,
            @RequestHeader(name = "X-Device-Fingerprint", required = false) String deviceFingerprint,
            @AuthenticationPrincipal AuthenticatedUser user) {
        LessonPlaybackView view = studentCourseCatalogService.authorizeLessonPlayback(
                courseId, lessonId, user, deviceFingerprint);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore().mustRevalidate())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(ApiResponse.success("Signed playback authorized successfully", view));
    }

    @GetMapping("/courses/{courseId}/lessons/{lessonId}/watermark")
    @Operation(summary = "Retrieve dynamic viewing watermark metadata (Free preview or Active enrollment required)")
    public ResponseEntity<ApiResponse<VideoWatermarkView>> getWatermark(
            @PathVariable UUID courseId,
            @PathVariable UUID lessonId,
            @AuthenticationPrincipal AuthenticatedUser user) {
        VideoWatermarkView view = studentCourseCatalogService.getLessonWatermark(courseId, lessonId, user);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore().mustRevalidate())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(ApiResponse.success("Watermark metadata retrieved successfully", view));
    }

    @GetMapping("/student/courses/{courseId}/lessons/{lessonId}/watermark")
    @Operation(summary = "Student portal dynamic viewing watermark endpoint")
    public ResponseEntity<ApiResponse<VideoWatermarkView>> getStudentWatermark(
            @PathVariable UUID courseId,
            @PathVariable UUID lessonId,
            @AuthenticationPrincipal AuthenticatedUser user) {
        VideoWatermarkView view = studentCourseCatalogService.getLessonWatermark(courseId, lessonId, user);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore().mustRevalidate())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(ApiResponse.success("Watermark metadata retrieved successfully", view));
    }

    @PostMapping("/courses/{courseId}/lessons/{lessonId}/attachments/{attachmentId}/ticket")
    @Operation(summary = "Mint short-lived signed download ticket for a study attachment (~5 min)")
    public ResponseEntity<ApiResponse<AttachmentDownloadTicketView>> createAttachmentTicket(
            @PathVariable UUID courseId,
            @PathVariable UUID lessonId,
            @PathVariable UUID attachmentId,
            @AuthenticationPrincipal AuthenticatedUser user) {
        AttachmentDownloadTicketView ticket = studentCourseCatalogService.createAttachmentDownloadTicket(
                courseId, lessonId, attachmentId, user);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore().mustRevalidate())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(ApiResponse.success("Attachment download ticket minted successfully", ticket));
    }

    @PostMapping("/student/courses/{courseId}/lessons/{lessonId}/attachments/{attachmentId}/ticket")
    @Operation(summary = "Student portal attachment download ticket endpoint (~5 min)")
    public ResponseEntity<ApiResponse<AttachmentDownloadTicketView>> createStudentAttachmentTicket(
            @PathVariable UUID courseId,
            @PathVariable UUID lessonId,
            @PathVariable UUID attachmentId,
            @AuthenticationPrincipal AuthenticatedUser user) {
        AttachmentDownloadTicketView ticket = studentCourseCatalogService.createAttachmentDownloadTicket(
                courseId, lessonId, attachmentId, user);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore().mustRevalidate())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(ApiResponse.success("Attachment download ticket minted successfully", ticket));
    }

    @GetMapping("/courses/{courseId}/lessons/{lessonId}/attachments/{attachmentId}/download")
    @Operation(summary = "Download verified private attachment using short-lived signed token")
    public ResponseEntity<byte[]> downloadAttachment(
            @PathVariable UUID courseId,
            @PathVariable UUID lessonId,
            @PathVariable UUID attachmentId,
            @RequestParam("expires") long expires,
            @RequestParam(value = "viewer", required = false, defaultValue = "guest") String viewer,
            @RequestParam("token") String token) {
        var payload = studentCourseCatalogService.downloadAttachment(
                courseId, lessonId, attachmentId, expires, viewer, token);

        String safeFileName = payload.fileName().replaceAll("[\\r\\n\"]", "_");
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore().mustRevalidate())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + safeFileName + "\"")
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "default-src 'none'")
                .contentType(org.springframework.http.MediaType.parseMediaType(payload.contentType()))
                .contentLength(payload.sizeBytes())
                .body(payload.data());
    }
}
