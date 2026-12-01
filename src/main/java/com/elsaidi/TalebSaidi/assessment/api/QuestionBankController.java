package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.application.QuestionBankService;
import com.elsaidi.TalebSaidi.assessment.application.extraction.ExtractionCapabilitiesView;
import com.elsaidi.TalebSaidi.assessment.application.extraction.ExtractionResult;
import com.elsaidi.TalebSaidi.assessment.application.extraction.QuestionExtractionService;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionDifficulty;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionStatus;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionType;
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
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Teacher-space Question Bank CRUD, Atomic Idempotent Batch Creation, and Smart Question Staging
 * Extraction API strictly protected by {@code QUESTION_WRITE} permission and server-resolved tenant
 * scope (ASM-001, ASM-002, TEN-004, Wave 06 ISS-06).
 *
 * <p>Students and unauthorized roles can NEVER access Question Bank authoring endpoints.</p>
 */
@RestController
@RequestMapping("/api/v1/teacher/questions")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('TEACHER','MODERATOR') and @scope.canManageCurrentSpace('QUESTION_WRITE')")
@Tag(name = "Teacher Question Bank", description = "Teacher-scoped Question Bank CRUD, Batch Import & Staging Extraction (requires QUESTION_WRITE)")
public class QuestionBankController {

    private final QuestionBankService questionBankService;
    private final QuestionExtractionService questionExtractionService;

    @PostMapping(value = "/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Upload a tenant-restricted question image (JPEG/PNG/WebP only; SVG rejected)")
    public ResponseEntity<ApiResponse<QuestionImageUploadView>> uploadQuestionImage(
            @RequestPart("file") MultipartFile file)
            throws IOException {
        QuestionImageUploadView uploaded = questionBankService.uploadQuestionImage(
                file != null ? file.getBytes() : new byte[0],
                file != null ? file.getContentType() : null
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Question image uploaded successfully", uploaded));
    }

    @GetMapping("/extract/capabilities")
    @Operation(summary = "Inspect Smart Question Import capabilities, limits, and Vision AI availability")
    public ResponseEntity<ApiResponse<ExtractionCapabilitiesView>> getExtractionCapabilities() {
        ExtractionCapabilitiesView capabilities = questionExtractionService.getCapabilities();
        return ResponseEntity.ok(ApiResponse.success("Extraction capabilities retrieved successfully", capabilities));
    }

    @PostMapping(value = "/extract", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Extract staging question drafts from images, PDFs, or pasted structured text (NEVER saves directly to Question Bank)")
    public ResponseEntity<ApiResponse<ExtractionResult>> extractQuestionsToStaging(
            @RequestParam(name = "files", required = false) List<MultipartFile> files,
            @RequestParam(name = "rawText", required = false) String rawText,
            @RequestParam(name = "preferredType", required = false) QuestionType preferredType)
            throws IOException {
        List<QuestionExtractionService.RawUploadPart> parts = new ArrayList<>();
        if (files != null) {
            for (MultipartFile mf : files) {
                if (mf != null && !mf.isEmpty()) {
                    parts.add(new QuestionExtractionService.RawUploadPart(
                            mf.getOriginalFilename(),
                            mf.getContentType(),
                            mf.getSize(),
                            mf.getBytes()
                    ));
                }
            }
        }
        ExtractionResult extracted = questionExtractionService.extractToStaging(parts, rawText, preferredType);
        return ResponseEntity.ok(ApiResponse.success("Questions extracted to staging review successfully", extracted));
    }

    @PostMapping("/batch")
    @Operation(summary = "Atomically create a bounded batch (1..150) of validated Question Bank items with Idempotency-Key support")
    public ResponseEntity<ApiResponse<BatchCreateQuestionsResponse>> batchCreateQuestions(
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKeyHeader,
            @Valid @RequestBody BatchCreateQuestionsRequest request) {
        BatchCreateQuestionsResponse result = questionBankService.batchCreateQuestions(request, idempotencyKeyHeader);
        HttpStatus status = result.idempotentReplay() ? HttpStatus.OK : HttpStatus.CREATED;
        String msg = result.idempotentReplay()
                ? "Question batch already processed (idempotent replay)"
                : "Question batch created atomically";
        return ResponseEntity.status(status).body(ApiResponse.success(msg, result));
    }

    @PostMapping
    @Operation(summary = "Create a new Question Bank item (MCQ_SINGLE, MCQ_MULTI, TRUE_FALSE, or ESSAY)")
    public ResponseEntity<ApiResponse<QuestionView>> createQuestion(
            @Valid @RequestBody CreateQuestionRequest request) {
        QuestionView created = questionBankService.createQuestion(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Question created successfully", created));
    }

    @GetMapping
    @Operation(summary = "List and filter questions in the teacher's Question Bank")
    public ResponseEntity<ApiResponse<PageResponse<QuestionView>>> listQuestions(
            @RequestParam(name = "type", required = false) QuestionType type,
            @RequestParam(name = "difficulty", required = false) QuestionDifficulty difficulty,
            @RequestParam(name = "status", required = false) QuestionStatus status,
            @RequestParam(name = "topic", required = false) String topic,
            @RequestParam(name = "subject", required = false) String subject,
            @RequestParam(name = "tag", required = false) String tag,
            @RequestParam(name = "q", required = false) String query,
            @RequestParam(name = "groupId", required = false) UUID groupId,
            @PageableDefault(size = 20) Pageable pageable) {
        Page<QuestionView> page = questionBankService.listQuestions(
                type, difficulty, status, topic, subject, tag, query, groupId, pageable);
        return ResponseEntity.ok(ApiResponse.success(
                "Questions retrieved successfully",
                PageResponse.of(page)));
    }

    @GetMapping("/{questionId}")
    @Operation(summary = "Retrieve a single question from the teacher's Question Bank")
    public ResponseEntity<ApiResponse<QuestionView>> getQuestion(@PathVariable UUID questionId) {
        QuestionView view = questionBankService.getQuestion(questionId);
        return ResponseEntity.ok(ApiResponse.success("Question retrieved successfully", view));
    }

    @PutMapping("/{questionId}")
    @Operation(summary = "Update an active Question Bank item (supports optimistic expectedVersion check)")
    public ResponseEntity<ApiResponse<QuestionView>> updateQuestion(
            @PathVariable UUID questionId,
            @Valid @RequestBody UpdateQuestionRequest request) {
        QuestionView updated = questionBankService.updateQuestion(questionId, request);
        return ResponseEntity.ok(ApiResponse.success("Question updated successfully", updated));
    }

    @PatchMapping("/{questionId}/archive")
    @Operation(summary = "Soft-archive a Question Bank item without affecting published exam snapshots")
    public ResponseEntity<ApiResponse<QuestionView>> archiveQuestion(@PathVariable UUID questionId) {
        QuestionView archived = questionBankService.archiveQuestion(questionId);
        return ResponseEntity.ok(ApiResponse.success("Question archived successfully", archived));
    }

    @PatchMapping("/{questionId}/restore")
    @Operation(summary = "Restore an archived Question Bank item back to ACTIVE status")
    public ResponseEntity<ApiResponse<QuestionView>> restoreQuestion(@PathVariable UUID questionId) {
        QuestionView restored = questionBankService.restoreQuestion(questionId);
        return ResponseEntity.ok(ApiResponse.success("Question restored successfully", restored));
    }
}
