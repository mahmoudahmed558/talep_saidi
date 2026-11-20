package com.elsaidi.TalebSaidi.teacherspace.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.teacherspace.application.TeacherSpaceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Publicly accessible endpoint for viewing active teacher space profiles by slug.
 */
@RestController
@RequestMapping("/api/v1/teachers")
@RequiredArgsConstructor
@Tag(name = "Public Teacher Directory", description = "Public catalog view of active teacher profiles")
public class PublicTeacherProfileController {

    private final TeacherSpaceService teacherSpaceService;

    @GetMapping("/slug/{slug}")
    @Operation(summary = "View public teacher profile by slug")
    public ResponseEntity<ApiResponse<PublicTeacherProfileView>> getTeacherBySlug(
            @PathVariable String slug) {
        PublicTeacherProfileView view = teacherSpaceService.getPublicTeacherProfileBySlug(slug);
        return ResponseEntity.ok(ApiResponse.success("Teacher profile retrieved successfully", view));
    }
}
