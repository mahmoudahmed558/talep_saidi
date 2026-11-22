package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.application.AssessmentManagementService;
import com.elsaidi.TalebSaidi.assessment.domain.ExamKind;
import com.elsaidi.TalebSaidi.assessment.domain.ExamStatus;
import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.api.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Teacher-space controller for creating and configuring lesson-linked Homeworks (ASM-003)
 * and scheduled timed Exams (ASM-004, BR-06).
 */
@RestController
@RequestMapping("/api/v1/teacher/assessments")
@RequiredArgsConstructor
@Tag(name = "Teacher Assessments (Homeworks & Exams)", description = "Homework & Exam configuration endpoints (requires EXAM_DRAFT)")
public class TeacherAssessmentController {

    private final AssessmentManagementService assessmentManagementService;

    @PostMapping("/homeworks")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('EXAM_DRAFT')")
    @Operation(summary = "Create a DRAFT lesson-linked Homework (ASM-003)")
    public ResponseEntity<ApiResponse<TeacherAssessmentView>> createHomework(
            @Valid @RequestBody CreateHomeworkRequest request) {
        TeacherAssessmentView created = assessmentManagementService.createHomework(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Homework created successfully", created));
    }

    @PostMapping("/exams")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('EXAM_DRAFT')")
    @Operation(summary = "Create a DRAFT scheduled Exam enforcing BR-06 timing window & duration (ASM-004)")
    public ResponseEntity<ApiResponse<TeacherAssessmentView>> createExam(
            @Valid @RequestBody CreateExamRequest request) {
        TeacherAssessmentView created = assessmentManagementService.createExam(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Exam created successfully", created));
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('EXAM_DRAFT')")
    @Operation(summary = "List homeworks and exams in the teacher space with optional filters")
    public ResponseEntity<ApiResponse<PageResponse<TeacherAssessmentView>>> listAssessments(
            @RequestParam(name = "courseId", required = false) UUID courseId,
            @RequestParam(name = "lessonId", required = false) UUID lessonId,
            @RequestParam(name = "kind", required = false) ExamKind kind,
            @RequestParam(name = "status", required = false) ExamStatus status,
            @PageableDefault(size = 20) Pageable pageable) {
        Page<TeacherAssessmentView> page = assessmentManagementService.listAssessments(
                courseId, lessonId, kind, status, pageable);
        return ResponseEntity.ok(ApiResponse.success("Assessments retrieved successfully", PageResponse.of(page)));
    }

    @GetMapping("/{assessmentId}")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('EXAM_DRAFT')")
    @Operation(summary = "Retrieve configuration details for a single homework or exam")
    public ResponseEntity<ApiResponse<TeacherAssessmentView>> getAssessment(@PathVariable UUID assessmentId) {
        TeacherAssessmentView view = assessmentManagementService.getAssessment(assessmentId);
        return ResponseEntity.ok(ApiResponse.success("Assessment retrieved successfully", view));
    }

    @PutMapping("/{assessmentId}")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('EXAM_DRAFT')")
    @Operation(summary = "Update configuration of a DRAFT/REJECTED homework or exam (supports expectedVersion)")
    public ResponseEntity<ApiResponse<TeacherAssessmentView>> updateAssessment(
            @PathVariable UUID assessmentId,
            @Valid @RequestBody UpdateAssessmentRequest request) {
        TeacherAssessmentView updated = assessmentManagementService.updateAssessment(assessmentId, request);
        return ResponseEntity.ok(ApiResponse.success("Assessment updated successfully", updated));
    }

    @PatchMapping("/{assessmentId}/archive")
    @PreAuthorize("hasRole('TEACHER')")
    @Operation(summary = "Archive a homework or exam (Teacher owner only)")
    public ResponseEntity<ApiResponse<TeacherAssessmentView>> archiveAssessment(@PathVariable UUID assessmentId) {
        TeacherAssessmentView archived = assessmentManagementService.archiveAssessment(assessmentId);
        return ResponseEntity.ok(ApiResponse.success("Assessment archived successfully", archived));
    }
}
