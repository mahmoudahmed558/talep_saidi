package com.elsaidi.TalebSaidi.enrollment.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.common.api.PageResponse;
import com.elsaidi.TalebSaidi.common.security.rbac.TeacherOnly;
import com.elsaidi.TalebSaidi.enrollment.application.ActivationCodeBatchService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Teacher-owner-only endpoints for generating and inspecting activation code batches (ENR-002, BR-02, BR-05).
 */
@RestController
@RequestMapping("/api/v1/teacher/activation-batches")
@RequiredArgsConstructor
@TeacherOnly
@Tag(name = "Teacher Activation Code Batches", description = "Cryptographic batch generation and status summaries (TEACHER owner only)")
public class ActivationCodeBatchController {

    private final ActivationCodeBatchService activationCodeBatchService;

    @PostMapping
    @Operation(summary = "Generate a new batch of single-use activation codes (plaintext returned ONCE)")
    public ResponseEntity<ApiResponse<CreatedActivationCodeBatchView>> createBatch(
            @Valid @RequestBody CreateActivationCodeBatchRequest request) {
        CreatedActivationCodeBatchView created = activationCodeBatchService.createBatch(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore().mustRevalidate())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(ApiResponse.success("Activation code batch generated successfully (codes shown once)", created));
    }

    @GetMapping
    @Operation(summary = "List teacher's activation code batches with usage counts (no plaintext codes)")
    public ResponseEntity<ApiResponse<PageResponse<ActivationCodeBatchSummaryView>>> listBatches(
            @RequestParam(name = "courseId", required = false) UUID courseId,
            @PageableDefault(size = 20) Pageable pageable) {
        Page<ActivationCodeBatchSummaryView> page = activationCodeBatchService.listBatches(courseId, pageable);
        return ResponseEntity.ok(ApiResponse.success(
                "Activation code batches retrieved successfully",
                PageResponse.of(page)));
    }

    @GetMapping("/{batchId}")
    @Operation(summary = "Retrieve summary counts for a single activation code batch (no plaintext codes)")
    public ResponseEntity<ApiResponse<ActivationCodeBatchSummaryView>> getBatch(
            @PathVariable UUID batchId) {
        ActivationCodeBatchSummaryView view = activationCodeBatchService.getBatch(batchId);
        return ResponseEntity.ok(ApiResponse.success("Activation code batch retrieved successfully", view));
    }
}
