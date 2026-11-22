package com.elsaidi.TalebSaidi.assessment.api;

/**
 * Optional note when submitting assessment for teacher review (PR-review, BR-02, ASM-007).
 */
public record SubmitExamReviewRequest(
        String note
) {}
