package com.elsaidi.TalebSaidi.catalog.api;

import com.elsaidi.TalebSaidi.catalog.application.StudentCourseCatalogService;
import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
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
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Student & visitor content delivery endpoints enforcing BR-01, free preview, and active enrollment (CAT-007, ENR-001).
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
}
