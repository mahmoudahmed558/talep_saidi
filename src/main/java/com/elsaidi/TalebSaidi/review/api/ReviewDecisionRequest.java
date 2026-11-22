package com.elsaidi.TalebSaidi.review.api;

import jakarta.validation.constraints.Size;

/**
 * Payload for review approve/reject actions (REV-001, REV-003).
 * {@code note} is mandatory for {@code REJECT} and optional for {@code APPROVE}.
 */
public record ReviewDecisionRequest(
        @Size(max = 2000, message = "Review note cannot exceed 2000 characters")
        String note
) {}
