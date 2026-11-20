package com.elsaidi.TalebSaidi.catalog.api;

import com.elsaidi.TalebSaidi.catalog.application.CatalogPublicService;
import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Public catalog storefront endpoints accessible by students, visitors, and guest clients (CAT-004, CAT-005).
 * Only returns PUBLISHED content from active teachers.
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@Tag(name = "Public Catalog", description = "Public storefront for browsing published courses and learning paths")
public class PublicCatalogController {

    private final CatalogPublicService catalogPublicService;

    @GetMapping("/courses")
    @Operation(summary = "Search and filter published courses in public catalog")
    public ResponseEntity<ApiResponse<Page<PublicCourseSummaryView>>> searchCourses(
            @RequestParam(required = false) CourseGradeLevel gradeLevel,
            @RequestParam(required = false) String subject,
            @RequestParam(required = false) UUID teacherId,
            @RequestParam(required = false) String query,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "createdAt") String sortBy,
            @RequestParam(defaultValue = "desc") String sortDir) {

        Page<PublicCourseSummaryView> result = catalogPublicService.searchCourses(
                gradeLevel, subject, teacherId, query, page, size, sortBy, sortDir);
        return ResponseEntity.ok(ApiResponse.success("Courses retrieved successfully", result));
    }

    @GetMapping("/courses/{id}")
    @Operation(summary = "View published course details and visible syllabus")
    public ResponseEntity<ApiResponse<PublicCourseDetailView>> getCourseDetails(@PathVariable UUID id) {
        PublicCourseDetailView view = catalogPublicService.getCourseDetails(id);
        return ResponseEntity.ok(ApiResponse.success("Course details retrieved successfully", view));
    }

    @GetMapping("/learning-paths")
    @Operation(summary = "Browse published learning paths")
    public ResponseEntity<ApiResponse<Page<PublicLearningPathSummaryView>>> searchLearningPaths(
            @RequestParam(required = false) UUID teacherId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {

        Page<PublicLearningPathSummaryView> result = catalogPublicService.searchLearningPaths(teacherId, page, size);
        return ResponseEntity.ok(ApiResponse.success("Learning paths retrieved successfully", result));
    }

    @GetMapping("/learning-paths/{id}")
    @Operation(summary = "View published learning path details and ordered published courses")
    public ResponseEntity<ApiResponse<PublicLearningPathDetailView>> getLearningPathDetails(@PathVariable UUID id) {
        PublicLearningPathDetailView view = catalogPublicService.getLearningPathDetails(id);
        return ResponseEntity.ok(ApiResponse.success("Learning path details retrieved successfully", view));
    }
}
