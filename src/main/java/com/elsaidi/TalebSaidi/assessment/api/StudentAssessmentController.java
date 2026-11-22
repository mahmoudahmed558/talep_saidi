package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.application.AssessmentManagementService;
import com.elsaidi.TalebSaidi.assessment.application.ExamAttemptService;
import com.elsaidi.TalebSaidi.assessment.application.ExamAttemptSubmissionService;
import com.elsaidi.TalebSaidi.assessment.domain.ExamKind;
import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Student-facing discovery, attempt, autosave, and submission endpoints for published Homeworks and Exams
 * (ASM-003, ASM-007, ASM-008, ASM-009, ASM-010, ASM-012, BR-01, BR-06, BR-08).
 * Strictly enforces active course enrollment (403 BIZ-004) and hides unpublished drafts (404).
 */
@RestController
@RequestMapping("/api/v1/student/courses/{courseId}")
@RequiredArgsConstructor
@PreAuthorize("hasRole('STUDENT')")
@Tag(name = "Student Course Assessments", description = "Authorized student access to published lesson homeworks, course exams, attempts, autosave, and submission")
public class StudentAssessmentController {

    private final AssessmentManagementService assessmentManagementService;
    private final ExamAttemptService examAttemptService;
    private final ExamAttemptSubmissionService examAttemptSubmissionService;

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

    @PostMapping("/assessments/{assessmentId}/attempts/start")
    @Operation(summary = "Start an assessment attempt idempotently with server-side UTC deadline calculation (ASM-008, ASM-009)")
    public ResponseEntity<ApiResponse<StudentExamAttemptView>> startAttempt(
            @PathVariable UUID courseId,
            @PathVariable UUID assessmentId,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody(required = false) StartExamAttemptRequest request,
            @AuthenticationPrincipal AuthenticatedUser caller) {
        StudentExamAttemptView view = examAttemptService.startAttempt(
                courseId, assessmentId, idempotencyKey, request, caller);
        HttpStatus status = view.idempotentReplay() ? HttpStatus.OK : HttpStatus.CREATED;
        String message = view.idempotentReplay()
                ? "Existing assessment attempt returned idempotently"
                : "Assessment attempt started successfully";
        return ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(message, view));
    }

    @GetMapping("/assessments/{assessmentId}/attempts")
    @Operation(summary = "List authenticated student's own attempts for an assessment (ASM-008, ASM-009)")
    public ResponseEntity<ApiResponse<List<StudentExamAttemptSummaryView>>> listAttempts(
            @PathVariable UUID courseId,
            @PathVariable UUID assessmentId,
            @AuthenticationPrincipal AuthenticatedUser caller) {
        List<StudentExamAttemptSummaryView> items = examAttemptService.listStudentAttempts(courseId, assessmentId, caller);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.success("Assessment attempts retrieved successfully", items));
    }

    @GetMapping("/assessments/{assessmentId}/attempts/{attemptId}")
    @Operation(summary = "Retrieve student's own assessment attempt with live server UTC timer and frozen questions (ASM-008, ASM-009)")
    public ResponseEntity<ApiResponse<StudentExamAttemptView>> getAttempt(
            @PathVariable UUID courseId,
            @PathVariable UUID assessmentId,
            @PathVariable UUID attemptId,
            @AuthenticationPrincipal AuthenticatedUser caller) {
        StudentExamAttemptView view = examAttemptService.getAttempt(courseId, assessmentId, attemptId, caller);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.success("Assessment attempt retrieved successfully", view));
    }

    @PutMapping("/assessments/{assessmentId}/attempts/{attemptId}/answers")
    @Operation(summary = "Idempotently autosave draft answers and refresh heartbeat within deadline + 5s grace (ASM-010)")
    public ResponseEntity<ApiResponse<AutosaveAnswersResponse>> autosaveAnswers(
            @PathVariable UUID courseId,
            @PathVariable UUID assessmentId,
            @PathVariable UUID attemptId,
            @Valid @RequestBody(required = false) AutosaveAnswersRequest request,
            @AuthenticationPrincipal AuthenticatedUser caller) {
        AutosaveAnswersResponse response = examAttemptSubmissionService.autosaveAnswers(
                courseId, assessmentId, attemptId, request, caller);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.success("Draft answers saved successfully", response));
    }

    @PostMapping("/assessments/{assessmentId}/attempts/{attemptId}/submit")
    @Operation(summary = "Atomically submit an assessment attempt; idempotent on repeated submits (ASM-012)")
    public ResponseEntity<ApiResponse<SubmitExamAttemptView>> submitAttempt(
            @PathVariable UUID courseId,
            @PathVariable UUID assessmentId,
            @PathVariable UUID attemptId,
            @Valid @RequestBody(required = false) SubmitExamAttemptRequest request,
            @AuthenticationPrincipal AuthenticatedUser caller) {
        SubmitExamAttemptView view = examAttemptSubmissionService.submitAttempt(
                courseId, assessmentId, attemptId, request, caller);
        String message = view.alreadySubmitted()
                ? "Assessment attempt was already submitted; returning finalized result"
                : "Assessment attempt submitted successfully";
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(message, view));
    }

    @GetMapping("/assessments/{assessmentId}/attempts/{attemptId}/result")
    @Operation(summary = "Retrieve finalized assessment attempt result enforcing ExamResultPolicy & ExplanationPolicy (ASM-014)")
    public ResponseEntity<ApiResponse<StudentExamResultView>> getAttemptResult(
            @PathVariable UUID courseId,
            @PathVariable UUID assessmentId,
            @PathVariable UUID attemptId,
            @AuthenticationPrincipal AuthenticatedUser caller) {
        StudentExamResultView view = examAttemptService.getStudentAttemptResult(
                courseId, assessmentId, attemptId, caller);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.success("Assessment result retrieved successfully", view));
    }
}
