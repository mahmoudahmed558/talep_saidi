package com.elsaidi.TalebSaidi.grading.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.api.PageResponse;
import com.elsaidi.TalebSaidi.grading.application.ManualGradingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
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
import java.util.UUID;

/**
 * Controller providing teacher performance analytics and reporting for assessments (GRD-006).
 *
 * <p>Strictly restricted to the owning {@code TEACHER} or an active assistant holding
 * {@code REPORTS_VIEW} permission within the teacher space.</p>
 */
@RestController
@RequestMapping("/api/v1/teacher/grading/reports")
@RequiredArgsConstructor
@Tag(name = "Teacher Grading Reports", description = "Assessment performance summaries, question analytics, and student grade reports")
public class TeacherGradingReportsController {

    private final ManualGradingService manualGradingService;

    @GetMapping("/exams/{examId}/summary")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('REPORTS_VIEW')")
    @Operation(summary = "Get aggregated assessment performance summary KPIs (GRD-006)")
    public ResponseEntity<ApiResponse<ExamReportSummaryView>> getExamReportSummary(
            @PathVariable UUID examId) {
        ExamReportSummaryView summary = manualGradingService.getExamReportSummary(examId);
        return ResponseEntity.ok(ApiResponse.success("Exam report summary retrieved successfully", summary));
    }

    @GetMapping("/exams/{examId}/questions-analytics")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('REPORTS_VIEW')")
    @Operation(summary = "Get question error rates and average scores ordered by most missed questions (GRD-006)")
    public ResponseEntity<ApiResponse<List<QuestionAnalyticsReportItemView>>> getExamQuestionsAnalytics(
            @PathVariable UUID examId) {
        List<QuestionAnalyticsReportItemView> analytics = manualGradingService.getExamQuestionsAnalytics(examId);
        return ResponseEntity.ok(ApiResponse.success("Exam questions analytics retrieved successfully", analytics));
    }

    @GetMapping("/exams/{examId}/students")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('REPORTS_VIEW')")
    @Operation(summary = "Get paginated student scores for an assessment with search and masked phone (GRD-006, D-018)")
    public ResponseEntity<ApiResponse<PageResponse<StudentExamScoreReportItemView>>> getStudentExamScoresReport(
            @PathVariable UUID examId,
            @RequestParam(name = "studentQuery", required = false) String studentQuery,
            @PageableDefault(size = 20) Pageable pageable) {
        Page<StudentExamScoreReportItemView> page = manualGradingService.getStudentExamScoresReport(
                examId, studentQuery, pageable);
        return ResponseEntity.ok(ApiResponse.success("Student exam scores report retrieved successfully", PageResponse.of(page)));
    }

    @GetMapping("/exams/{examId}/students/{studentId}/attempts")
    @PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('REPORTS_VIEW')")
    @Operation(summary = "List all individual attempts of a specific student for an assessment (Wave 05 — ISS-07A-2)")
    public ResponseEntity<ApiResponse<List<StudentAttemptReportDetailView>>> getStudentAttemptsForExam(
            @PathVariable UUID examId,
            @PathVariable UUID studentId) {
        List<StudentAttemptReportDetailView> attempts = manualGradingService.getStudentAttemptsForExam(examId, studentId);
        return ResponseEntity.ok(ApiResponse.success("Student attempts retrieved successfully", attempts));
    }
}
