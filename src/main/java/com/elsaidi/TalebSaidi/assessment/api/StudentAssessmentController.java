package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.application.AssessmentManagementService;
import com.elsaidi.TalebSaidi.assessment.domain.ExamKind;
import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Student-facing discovery endpoints for published Homeworks and Exams (ASM-003 DoD, BR-01).
 * Strictly enforces active course enrollment (403 BIZ-004) and hides unpublished drafts (404).
 */
@RestController
@RequestMapping("/api/v1/student/courses/{courseId}")
@RequiredArgsConstructor
@PreAuthorize("hasRole('STUDENT')")
@Tag(name = "Student Course Assessments", description = "Authorized student access to published lesson homeworks and course exams")
public class StudentAssessmentController {

    private final AssessmentManagementService assessmentManagementService;

    @GetMapping("/lessons/{lessonId}/homeworks")
    @Operation(summary = "List PUBLISHED homeworks linked to a lesson (enrolled students ONLY — ASM-003)")
    public ResponseEntity<ApiResponse<List<StudentAssessmentView>>> listLessonHomeworks(
            @PathVariable UUID courseId,
            @PathVariable UUID lessonId,
            @AuthenticationPrincipal AuthenticatedUser caller) {
        List<StudentAssessmentView> items = assessmentManagementService.listPublishedLessonHomeworksForStudent(
                courseId, lessonId, caller);
        return ResponseEntity.ok(ApiResponse.success("Lesson homeworks retrieved successfully", items));
    }

    @GetMapping("/assessments")
    @Operation(summary = "List PUBLISHED homeworks and/or exams for an enrolled course")
    public ResponseEntity<ApiResponse<List<StudentAssessmentView>>> listCourseAssessments(
            @PathVariable UUID courseId,
            @RequestParam(name = "kind", required = false) ExamKind kind,
            @AuthenticationPrincipal AuthenticatedUser caller) {
        List<StudentAssessmentView> items = assessmentManagementService.listPublishedCourseAssessmentsForStudent(
                courseId, kind, caller);
        return ResponseEntity.ok(ApiResponse.success("Course assessments retrieved successfully", items));
    }

    @GetMapping("/assessments/{assessmentId}")
    @Operation(summary = "Retrieve a single PUBLISHED homework or exam (fail-closed for drafts and unenrolled students)")
    public ResponseEntity<ApiResponse<StudentAssessmentView>> getCourseAssessment(
            @PathVariable UUID courseId,
            @PathVariable UUID assessmentId,
            @AuthenticationPrincipal AuthenticatedUser caller) {
        StudentAssessmentView view = assessmentManagementService.getPublishedAssessmentForStudent(
                courseId, assessmentId, caller);
        return ResponseEntity.ok(ApiResponse.success("Assessment retrieved successfully", view));
    }

    @GetMapping("/assessments/{assessmentId}/enter")
    @Operation(summary = "Validate student entry to assessment checking server-side schedule window (ASM-007)")
    public ResponseEntity<ApiResponse<StudentAssessmentEntryView>> enterAssessment(
            @PathVariable UUID courseId,
            @PathVariable UUID assessmentId,
            @AuthenticationPrincipal AuthenticatedUser caller) {
        StudentAssessmentEntryView view = assessmentManagementService.enterAssessmentForStudent(
                courseId, assessmentId, caller);
        return ResponseEntity.ok(ApiResponse.success("Assessment entry authorized", view));
    }
}
