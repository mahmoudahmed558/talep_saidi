package com.elsaidi.TalebSaidi.assessment.api;

import jakarta.validation.constraints.NotBlank;

/**
 * Rejection note mandatory when rejecting an assessment submitted for review (BR-02, ASM-007).
 */
public record RejectExamReviewRequest(
        @NotBlank(message = "reviewNote is mandatory when rejecting assessment")
        String reviewNote
) {}
