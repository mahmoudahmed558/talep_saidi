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
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Teacher-space controller for configuring lesson-linked Homeworks (ASM-003),
 * scheduled Exams (ASM-004, BR-06), question assembly (ASM-005), snapshot freeze (ASM-006, BR-07),
 * and review workflow state machine (ASM-007, BR-02).
 */
@RestController
@RequestMapping("/api/v1/teacher/assessments")
@RequiredArgsConstructor
@Tag(name = "Teacher Assessments (Homeworks & Exams)", description = "Homework & Exam assembly, review, and publishing endpoints")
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
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and (@scope.canManageCurrentSpace('EXAM_DRAFT') or @scope.canManageCurrentSpace('REPORTS_VIEW'))")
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

    // ==================== Question Assembly Endpoints (ASM-005, ASM-006) ====================

    @GetMapping("/{assessmentId}/questions")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('EXAM_DRAFT')")
    @Operation(summary = "List assembled questions with options and answers for this assessment (ASM-005)")
    public ResponseEntity<ApiResponse<List<TeacherExamQuestionView>>> listExamQuestions(
            @PathVariable UUID assessmentId) {
        List<TeacherExamQuestionView> questions = assessmentManagementService.listExamQuestions(assessmentId);
        return ResponseEntity.ok(ApiResponse.success("Exam questions retrieved successfully", questions));
    }

    @PostMapping("/{assessmentId}/questions")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('EXAM_DRAFT')")
    @Operation(summary = "Add a question from Question Bank to an editable assessment (Copy-on-Add Snapshot, ASM-005)")
    public ResponseEntity<ApiResponse<TeacherExamQuestionView>> addQuestionToExam(
            @PathVariable UUID assessmentId,
            @Valid @RequestBody AddExamQuestionRequest request) {
        TeacherExamQuestionView added = assessmentManagementService.addQuestionToExam(assessmentId, request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Question added to assessment successfully", added));
    }

    @PostMapping("/{assessmentId}/questions/batch")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('EXAM_DRAFT')")
    @Operation(summary = "Batch add questions from Question Bank to an editable assessment (ASM-005)")
    public ResponseEntity<ApiResponse<List<TeacherExamQuestionView>>> batchAddQuestionsToExam(
            @PathVariable UUID assessmentId,
            @Valid @RequestBody BatchAddExamQuestionsRequest request) {
        List<TeacherExamQuestionView> added = assessmentManagementService.batchAddQuestionsToExam(assessmentId, request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Questions batch added successfully", added));
    }

    @PostMapping("/{assessmentId}/questions/from-group/{groupId}")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('EXAM_DRAFT')")
    @Operation(summary = "Add all ACTIVE questions of a Question Group into a DRAFT/REJECTED assessment (Copy-on-Add Snapshot, Wave 06 ISS-06)")
    public ResponseEntity<ApiResponse<List<TeacherExamQuestionView>>> addQuestionGroupToExam(
            @PathVariable UUID assessmentId,
            @PathVariable UUID groupId) {
        List<TeacherExamQuestionView> added = assessmentManagementService.addQuestionGroupToExam(assessmentId, groupId);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Question group added to assessment successfully", added));
    }

    @PutMapping("/{assessmentId}/questions/{examQuestionId}")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('EXAM_DRAFT')")
    @Operation(summary = "Update marks or sort order on an assembled question (ASM-005)")
    public ResponseEntity<ApiResponse<TeacherExamQuestionView>> updateExamQuestion(
            @PathVariable UUID assessmentId,
            @PathVariable Long examQuestionId,
            @Valid @RequestBody UpdateExamQuestionRequest request) {
        TeacherExamQuestionView updated = assessmentManagementService.updateExamQuestion(assessmentId, examQuestionId, request);
        return ResponseEntity.ok(ApiResponse.success("Exam question updated successfully", updated));
    }

    @DeleteMapping("/{assessmentId}/questions/{examQuestionId}")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('EXAM_DRAFT')")
    @Operation(summary = "Remove an assembled question from an editable assessment (ASM-005)")
    public ResponseEntity<ApiResponse<Void>> removeExamQuestion(
            @PathVariable UUID assessmentId,
            @PathVariable Long examQuestionId) {
        assessmentManagementService.removeExamQuestion(assessmentId, examQuestionId);
        return ResponseEntity.ok(ApiResponse.success("Question removed from assessment successfully", null));
    }

    @PutMapping("/{assessmentId}/questions/reorder")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('EXAM_DRAFT')")
    @Operation(summary = "Reorder questions in an editable assessment (ASM-005)")
    public ResponseEntity<ApiResponse<List<TeacherExamQuestionView>>> reorderExamQuestions(
            @PathVariable UUID assessmentId,
            @Valid @RequestBody ReorderExamQuestionsRequest request) {
        List<TeacherExamQuestionView> reordered = assessmentManagementService.reorderExamQuestions(assessmentId, request);
        return ResponseEntity.ok(ApiResponse.success("Questions reordered successfully", reordered));
    }

    // ==================== Review Workflow & Publishing Endpoints (ASM-007, BR-02) ====================

    @PostMapping("/{assessmentId}/submit-review")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('EXAM_DRAFT')")
    @Operation(summary = "Submit a DRAFT or REJECTED assessment for teacher review (PR-review, BR-02, ASM-007)")
    public ResponseEntity<ApiResponse<TeacherAssessmentView>> submitAssessmentForReview(
            @PathVariable UUID assessmentId,
            @RequestBody(required = false) SubmitExamReviewRequest request) {
        TeacherAssessmentView view = assessmentManagementService.submitAssessmentForReview(assessmentId, request);
        return ResponseEntity.ok(ApiResponse.success("Assessment submitted for review successfully", view));
    }

    @PostMapping("/{assessmentId}/publish")
    @PreAuthorize("hasRole('TEACHER') and @scope.canAccessCurrentSpace()")
    @Operation(summary = "Publish assessment and freeze question snapshot (TEACHER owner only, BR-02, BR-07, ASM-006, ASM-007)")
    public ResponseEntity<ApiResponse<TeacherAssessmentView>> publishAssessment(
            @PathVariable UUID assessmentId) {
        TeacherAssessmentView view = assessmentManagementService.publishAssessment(assessmentId);
        return ResponseEntity.ok(ApiResponse.success("Assessment published and frozen successfully", view));
    }

    @PostMapping("/{assessmentId}/reject")
    @PreAuthorize("hasRole('TEACHER') and @scope.canAccessCurrentSpace()")
    @Operation(summary = "Reject a PENDING_REVIEW assessment with mandatory review note (TEACHER owner only, BR-02, ASM-007)")
    public ResponseEntity<ApiResponse<TeacherAssessmentView>> rejectAssessmentReview(
            @PathVariable UUID assessmentId,
            @Valid @RequestBody RejectExamReviewRequest request) {
        TeacherAssessmentView view = assessmentManagementService.rejectAssessmentReview(assessmentId, request);
        return ResponseEntity.ok(ApiResponse.success("Assessment review rejected", view));
    }

    @PostMapping("/{assessmentId}/release-results")
    @PreAuthorize("hasRole('TEACHER') and @scope.canAccessCurrentSpace()")
    @Operation(summary = "Explicitly release assessment results to enrolled students (Teacher owner only — ASM-014, D-008, D-015)")
    public ResponseEntity<ApiResponse<TeacherAssessmentView>> releaseResults(
            @PathVariable UUID assessmentId) {
        TeacherAssessmentView view = assessmentManagementService.releaseResults(assessmentId);
        return ResponseEntity.ok(ApiResponse.success("Assessment results released successfully", view));
    }
}
