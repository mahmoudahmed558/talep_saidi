package com.elsaidi.TalebSaidi.review.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.api.PageResponse;
import com.elsaidi.TalebSaidi.review.application.TeacherReviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * REST API for Teacher Review Inbox and Content Review History (REV-001, REV-002, REV-003).
 * Enforces teacher space multi-tenant isolation and Anti-IDOR boundary.
 */
@RestController
@RequestMapping("/api/v1/teacher/reviews")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canAccessCurrentSpace()")
@Tag(name = "Teacher Review Inbox & History", description = "Teacher review queue and immutable review audit history")
public class TeacherReviewController {

    private final TeacherReviewService teacherReviewService;

    @GetMapping("/inbox")
    @Operation(summary = "Get list of pending review items in the teacher space with optional entityType filter and pagination (REV-002)")
    public ResponseEntity<ApiResponse<PageResponse<ReviewInboxItemView>>> getReviewInbox(
            @RequestParam(name = "entityType", required = false) String entityType,
            @PageableDefault(size = 20) Pageable pageable
    ) {
        var page = teacherReviewService.getReviewInbox(entityType, pageable);
        return ResponseEntity.ok(ApiResponse.success(
                "Review inbox retrieved successfully",
                PageResponse.of(page)
        ));
    }

    @GetMapping("/pending-count")
    @Operation(summary = "Get the total count of items pending review for badge rendering (REV-002)")
    public ResponseEntity<ApiResponse<Map<String, Long>>> getPendingCount() {
        long count = teacherReviewService.getPendingCount();
        return ResponseEntity.ok(ApiResponse.success(
                "Pending reviews count retrieved successfully",
                Map.of("pendingCount", count)
        ));
    }

    @GetMapping("/history")
    @Operation(summary = "Get full chronological review audit trail for a specific entity via query parameters (REV-003)")
    public ResponseEntity<ApiResponse<List<ContentReviewHistoryEntryView>>> getReviewHistory(
            @RequestParam(name = "entityType") String entityType,
            @RequestParam(name = "entityId") UUID entityId
    ) {
        var history = teacherReviewService.getReviewHistory(entityType, entityId);
        return ResponseEntity.ok(ApiResponse.success(
                "Review history retrieved successfully",
                history
        ));
    }

    @GetMapping("/entities/{entityType}/{entityId}/history")
    @Operation(summary = "Get full chronological review audit trail for a specific entity via path parameters (REV-003)")
    public ResponseEntity<ApiResponse<List<ContentReviewHistoryEntryView>>> getEntityReviewHistory(
            @PathVariable("entityType") String entityType,
            @PathVariable("entityId") UUID entityId
    ) {
        var history = teacherReviewService.getReviewHistory(entityType, entityId);
        return ResponseEntity.ok(ApiResponse.success(
                "Review history retrieved successfully",
                history
        ));
    }
}
