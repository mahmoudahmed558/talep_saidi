package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.application.QuestionBankService;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionStatus;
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
 * Teacher-space Question Group CRUD API strictly protected by {@code QUESTION_WRITE} permission
 * and server-resolved tenant scope (Wave 06 — ISS-06).
 */
@RestController
@RequestMapping("/api/v1/teacher/question-groups")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('QUESTION_WRITE')")
@Tag(name = "Teacher Question Groups", description = "Teacher-scoped Question Groups CRUD (requires QUESTION_WRITE)")
public class QuestionGroupController {

    private final QuestionBankService questionBankService;

    @PostMapping
    @Operation(summary = "Create a new Question Group with default type, difficulty, marks, and tag")
    public ResponseEntity<ApiResponse<QuestionGroupView>> createQuestionGroup(
            @Valid @RequestBody CreateQuestionGroupRequest request) {
        QuestionGroupView created = questionBankService.createQuestionGroup(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Question group created successfully", created));
    }

    @GetMapping
    @Operation(summary = "List and filter Question Groups in the teacher's Question Bank")
    public ResponseEntity<ApiResponse<PageResponse<QuestionGroupView>>> listQuestionGroups(
            @RequestParam(name = "status", required = false) QuestionStatus status,
            @RequestParam(name = "tag", required = false) String tag,
            @RequestParam(name = "q", required = false) String query,
            @PageableDefault(size = 20) Pageable pageable) {
        Page<QuestionGroupView> page = questionBankService.listQuestionGroups(status, tag, query, pageable);
        return ResponseEntity.ok(ApiResponse.success(
                "Question groups retrieved successfully",
                PageResponse.of(page)));
    }

    @GetMapping("/{groupId}")
    @Operation(summary = "Retrieve a single Question Group from the teacher's Question Bank")
    public ResponseEntity<ApiResponse<QuestionGroupView>> getQuestionGroup(@PathVariable UUID groupId) {
        QuestionGroupView view = questionBankService.getQuestionGroup(groupId);
        return ResponseEntity.ok(ApiResponse.success("Question group retrieved successfully", view));
    }

    @PutMapping("/{groupId}")
    @Operation(summary = "Update an active Question Group (supports optimistic expectedVersion check)")
    public ResponseEntity<ApiResponse<QuestionGroupView>> updateQuestionGroup(
            @PathVariable UUID groupId,
            @Valid @RequestBody UpdateQuestionGroupRequest request) {
        QuestionGroupView updated = questionBankService.updateQuestionGroup(groupId, request);
        return ResponseEntity.ok(ApiResponse.success("Question group updated successfully", updated));
    }

    @PatchMapping("/{groupId}/archive")
    @Operation(summary = "Soft-archive a Question Group (and optionally its active questions) without touching published exams")
    public ResponseEntity<ApiResponse<QuestionGroupView>> archiveQuestionGroup(
            @PathVariable UUID groupId,
            @RequestParam(name = "archiveQuestions", defaultValue = "false") boolean archiveQuestions) {
        QuestionGroupView archived = questionBankService.archiveQuestionGroup(groupId, archiveQuestions);
        return ResponseEntity.ok(ApiResponse.success("Question group archived successfully", archived));
    }

    @PatchMapping("/{groupId}/restore")
    @Operation(summary = "Restore an archived Question Group back to ACTIVE status")
    public ResponseEntity<ApiResponse<QuestionGroupView>> restoreQuestionGroup(@PathVariable UUID groupId) {
        QuestionGroupView restored = questionBankService.restoreQuestionGroup(groupId);
        return ResponseEntity.ok(ApiResponse.success("Question group restored successfully", restored));
    }
}
