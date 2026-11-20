package com.elsaidi.TalebSaidi.catalog.api;

import com.elsaidi.TalebSaidi.catalog.application.CatalogSectionService;
import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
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
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Tenant-isolated course section ordering, visibility, and cross-course move API (CAT-002).
 * Strictly enforces {@code CONTENT_WRITE} and server-resolved {@code TeacherScope}.
 */
@RestController
@RequestMapping("/api/v1/teacher/courses/{courseId}/sections")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('CONTENT_WRITE')")
@Tag(name = "Catalog Sections (Teacher Space)", description = "Ordered instructional units within courses")
public class CatalogSectionController {

    private final CatalogSectionService catalogSectionService;

    @GetMapping
    @Operation(summary = "List ordered sections of a course in the authenticated teacher space")
    public ResponseEntity<ApiResponse<List<CourseSectionView>>> listSections(@PathVariable UUID courseId) {
        List<CourseSectionView> sections = catalogSectionService.listSections(courseId);
        return ResponseEntity.ok(ApiResponse.success("Sections retrieved successfully", sections));
    }

    @PostMapping
    @Operation(summary = "Create a section inside the course at the specified or next contiguous sortOrder")
    public ResponseEntity<ApiResponse<CourseSectionView>> createSection(
            @PathVariable UUID courseId,
            @Valid @RequestBody CreateSectionRequest request) {
        CourseSectionView view = catalogSectionService.createSection(courseId, request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Section created successfully", view));
    }

    @PutMapping("/{sectionId}")
    @Operation(summary = "Rename a section belonging to the course")
    public ResponseEntity<ApiResponse<CourseSectionView>> renameSection(
            @PathVariable UUID courseId,
            @PathVariable UUID sectionId,
            @Valid @RequestBody UpdateSectionRequest request) {
        CourseSectionView view = catalogSectionService.renameSection(courseId, sectionId, request);
        return ResponseEntity.ok(ApiResponse.success("Section updated successfully", view));
    }

    @PutMapping("/reorder")
    @Operation(summary = "Atomically reorder all sections of a course without duplicate sort orders")
    public ResponseEntity<ApiResponse<List<CourseSectionView>>> reorderSections(
            @PathVariable UUID courseId,
            @Valid @RequestBody ReorderSectionsRequest request) {
        List<CourseSectionView> sections = catalogSectionService.reorderSections(courseId, request);
        return ResponseEntity.ok(ApiResponse.success("Sections reordered successfully", sections));
    }

    @PatchMapping("/{sectionId}/hide")
    @Operation(summary = "Hide a section from students while keeping course structure intact")
    public ResponseEntity<ApiResponse<CourseSectionView>> hideSection(
            @PathVariable UUID courseId,
            @PathVariable UUID sectionId) {
        CourseSectionView view = catalogSectionService.setSectionVisibility(courseId, sectionId, true);
        return ResponseEntity.ok(ApiResponse.success("Section hidden successfully", view));
    }

    @PatchMapping("/{sectionId}/unhide")
    @Operation(summary = "Make a previously hidden section visible")
    public ResponseEntity<ApiResponse<CourseSectionView>> unhideSection(
            @PathVariable UUID courseId,
            @PathVariable UUID sectionId) {
        CourseSectionView view = catalogSectionService.setSectionVisibility(courseId, sectionId, false);
        return ResponseEntity.ok(ApiResponse.success("Section unhidden successfully", view));
    }

    @PostMapping("/{sectionId}/move")
    @Operation(summary = "Move an empty section to another course owned by the same teacher")
    public ResponseEntity<ApiResponse<CourseSectionView>> moveSection(
            @PathVariable UUID courseId,
            @PathVariable UUID sectionId,
            @Valid @RequestBody MoveSectionRequest request) {
        CourseSectionView view = catalogSectionService.moveSection(courseId, sectionId, request);
        return ResponseEntity.ok(ApiResponse.success("Section moved successfully", view));
    }
}
