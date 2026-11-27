package com.elsaidi.TalebSaidi.grading.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.api.PageResponse;
import com.elsaidi.TalebSaidi.grading.application.ManualGradingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Teacher-space controller for manual essay grading queue (GRD-001),
 * essay scoring with feedback (GRD-002), and authoritative final score aggregation (GRD-003).
 *
 * <p>Strictly restricted to the owning {@code TEACHER} or an active bound {@code MODERATOR}
 * holding live {@code ESSAY_GRADE} permission within the same tenant space.</p>
 */
@RestController
@RequestMapping("/api/v1/teacher/grading")
@RequiredArgsConstructor
@Tag(name = "Teacher Manual Grading", description = "Manual grading queue, essay scoring with feedback, and final score calculation")
public class TeacherManualGradingController {

    private final ManualGradingService manualGradingService;

    @GetMapping("/queue")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('ESSAY_GRADE')")
    @Operation(summary = "List PENDING_MANUAL attempts in the teacher space with optional exam/course/student filters (GRD-001)")
    public ResponseEntity<ApiResponse<PageResponse<ManualGradingQueueItemView>>> listManualGradingQueue(
            @RequestParam(name = "examId", required = false) UUID examId,
            @RequestParam(name = "courseId", required = false) UUID courseId,
            @RequestParam(name = "studentId", required = false) UUID studentId,
            @RequestParam(name = "studentQuery", required = false) String studentQuery,
            @PageableDefault(size = 20) Pageable pageable) {
        Page<ManualGradingQueueItemView> page = manualGradingService.listManualGradingQueue(
                examId, courseId, studentId, studentQuery, pageable);
        return ResponseEntity.ok(ApiResponse.success("Manual grading queue retrieved successfully", PageResponse.of(page)));
    }

    @GetMapping("/attempts/{attemptId}")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('ESSAY_GRADE')")
    @Operation(summary = "Get essay answers and live score breakdown for a single attempt (GRD-001, GRD-003)")
    public ResponseEntity<ApiResponse<ManualGradingAttemptDetailView>> getAttemptGradingDetail(
            @PathVariable UUID attemptId) {
        ManualGradingAttemptDetailView detail = manualGradingService.getAttemptGradingDetail(attemptId);
        return ResponseEntity.ok(ApiResponse.success("Attempt grading detail retrieved successfully", detail));
    }

    @PutMapping("/attempts/{attemptId}/questions/{examQuestionId}")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('ESSAY_GRADE')")
    @Operation(summary = "Grade a single essay answer with feedback and recompute final attempt score (GRD-002, GRD-003)")
    public ResponseEntity<ApiResponse<GradeEssayAnswerResponse>> gradeEssayAnswer(
            @PathVariable UUID attemptId,
            @PathVariable Long examQuestionId,
            @Valid @RequestBody GradeEssayAnswerRequest request) {
        GradeEssayAnswerResponse response = manualGradingService.gradeEssayAnswer(attemptId, examQuestionId, request);
        String message = response.idempotentReplay()
                ? "Essay grade already recorded (idempotent replay)"
                : "Essay answer graded successfully";
        return ResponseEntity.ok(ApiResponse.success(message, response));
    }

    @PostMapping("/attempts/{attemptId}/grade-essays")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('ESSAY_GRADE')")
    @Operation(summary = "Atomically grade one or more essay answers for an attempt and recompute final score (GRD-002, GRD-003)")
    public ResponseEntity<ApiResponse<BatchGradeEssayAnswersResponse>> gradeAttemptEssaysBatch(
            @PathVariable UUID attemptId,
            @Valid @RequestBody BatchGradeEssayAnswersRequest request) {
        BatchGradeEssayAnswersResponse response = manualGradingService.gradeAttemptEssaysBatch(attemptId, request);
        String message = response.idempotentReplay()
                ? "Essay grades already recorded (idempotent replay)"
                : "Essay answers graded successfully";
        return ResponseEntity.ok(ApiResponse.success(message, response));
    }

    @PutMapping("/attempts/{attemptId}/questions/{examQuestionId}/adjust")
    @PreAuthorize("hasRole('TEACHER') and @scope.canAccessCurrentSpace()")
    @Operation(summary = "Adjust an already graded question score with mandatory audit reason — restricted strictly to owning TEACHER (GRD-004, BR-12)")
    public ResponseEntity<ApiResponse<AdjustScoreResponse>> adjustScore(
            @PathVariable UUID attemptId,
            @PathVariable Long examQuestionId,
            @Valid @RequestBody AdjustScoreRequest request) {
        AdjustScoreResponse response = manualGradingService.adjustScore(attemptId, examQuestionId, request);
        return ResponseEntity.ok(ApiResponse.success("Score adjusted successfully with audit trail", response));
    }
}
