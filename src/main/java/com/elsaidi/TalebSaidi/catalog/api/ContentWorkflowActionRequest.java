package com.elsaidi.TalebSaidi.catalog.api;

import jakarta.validation.constraints.Size;

/**
 * Optional/required note payload for content publishing workflow transitions (CAT-006).
 * {@code note} is mandatory for {@code REJECT} and optional for {@code SUBMIT}, {@code APPROVE},
 * {@code ARCHIVE}, and {@code RESTORE}.
 */
public record ContentWorkflowActionRequest(
        @Size(max = 2000, message = "Workflow note cannot exceed 2000 characters")
        String note
) {
}
