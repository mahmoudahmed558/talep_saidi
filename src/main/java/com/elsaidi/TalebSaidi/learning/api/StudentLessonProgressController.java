package com.elsaidi.TalebSaidi.learning.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.rbac.StudentOnly;
import com.elsaidi.TalebSaidi.learning.application.LessonProgressService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Student learning progress & resume endpoints backed by the single {@code lesson_progress} source of truth (LRN-001).
 */
@RestController
@RequestMapping("/api/v1/student")
@RequiredArgsConstructor
@StudentOnly
@Tag(name = "Student Lesson Progress", description = "Track lesson completion, watched time, and resume position")
public class StudentLessonProgressController {

    private final LessonProgressService lessonProgressService;

    @PutMapping("/courses/{courseId}/lessons/{lessonId}/progress")
    @Operation(summary = "Update resume position and watched time for a lesson (60% server completion rule)")
    public ResponseEntity<ApiResponse<LessonProgressView>> updateLessonProgress(
            @PathVariable UUID courseId,
            @PathVariable UUID lessonId,
            @Valid @RequestBody UpdateLessonProgressRequest request,
            @AuthenticationPrincipal AuthenticatedUser user) {
        if (user == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        LessonProgressView view = lessonProgressService.recordProgress(user.userId(), courseId, lessonId, request);
        return ResponseEntity.ok(ApiResponse.success("Lesson progress updated successfully", view));
    }

    @PostMapping("/courses/{courseId}/lessons/{lessonId}/heartbeat")
    @Operation(summary = "Periodic video playback heartbeat (~30s) saving resume position and enforcing max_views")
    public ResponseEntity<ApiResponse<LessonProgressView>> sendPlaybackHeartbeat(
            @PathVariable UUID courseId,
            @PathVariable UUID lessonId,
            @Valid @RequestBody LessonHeartbeatRequest request,
            @AuthenticationPrincipal AuthenticatedUser user) {
        if (user == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        LessonProgressView view = lessonProgressService.processHeartbeat(user.userId(), courseId, lessonId, request);
        return ResponseEntity.ok(ApiResponse.success("Heartbeat processed successfully", view));
    }

    @GetMapping("/courses/{courseId}/lessons/{lessonId}/progress")
    @Operation(summary = "Retrieve current student progress and resume position for a single lesson")
    public ResponseEntity<ApiResponse<LessonProgressView>> getLessonProgress(
            @PathVariable UUID courseId,
            @PathVariable UUID lessonId,
            @AuthenticationPrincipal AuthenticatedUser user) {
        if (user == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        LessonProgressView view = lessonProgressService.getLessonProgress(user.userId(), courseId, lessonId);
        return ResponseEntity.ok(ApiResponse.success("Lesson progress retrieved successfully", view));
    }

    @GetMapping("/courses/{courseId}/progress")
    @Operation(summary = "Retrieve unified course progress summary and resume target from single source of truth")
    public ResponseEntity<ApiResponse<CourseProgressSummaryView>> getCourseProgress(
            @PathVariable UUID courseId,
            @AuthenticationPrincipal AuthenticatedUser user) {
        if (user == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        CourseProgressSummaryView view = lessonProgressService.getCourseProgress(user.userId(), courseId);
        return ResponseEntity.ok(ApiResponse.success("Course progress retrieved successfully", view));
    }
}
