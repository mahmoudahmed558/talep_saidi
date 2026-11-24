package com.elsaidi.TalebSaidi.teacherspace.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.api.PageResponse;
import com.elsaidi.TalebSaidi.teacherspace.application.PublicTeacherDirectoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Unauthenticated public directory endpoints for browsing active teachers («أهل العلم»)
 * and filtering courses/spaces across the platform.
 */
@RestController
@RequestMapping("/api/v1/public/teachers")
@RequiredArgsConstructor
@Tag(name = "Public Teacher Directory", description = "Browse and search active teacher profiles publicly")
public class PublicTeacherDirectoryController {

    private final PublicTeacherDirectoryService publicTeacherDirectoryService;

    @GetMapping
    @Operation(summary = "List and filter active teachers with published course counts")
    public ResponseEntity<ApiResponse<PageResponse<PublicTeacherDirectoryItemView>>> listPublicTeachers(
            @RequestParam(required = false) String subject,
            @RequestParam(required = false) String query,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        PageResponse<PublicTeacherDirectoryItemView> response =
                publicTeacherDirectoryService.listPublicTeachers(subject, query, page, size);
        return ResponseEntity.ok(ApiResponse.success("Public teachers retrieved successfully", response));
    }

    @GetMapping("/{slug}")
    @Operation(summary = "Get enriched public teacher directory item by slug")
    public ResponseEntity<ApiResponse<PublicTeacherDirectoryItemView>> getPublicTeacherBySlug(
            @PathVariable String slug) {
        PublicTeacherDirectoryItemView view = publicTeacherDirectoryService.getPublicTeacherBySlug(slug);
        return ResponseEntity.ok(ApiResponse.success("Public teacher profile retrieved successfully", view));
    }
}
