package com.elsaidi.TalebSaidi.assessment.api;

import jakarta.validation.constraints.Size;

/**
 * Optional request payload for starting an assessment attempt (ASM-008, ASM-009).
 *
 * <p><strong>Security invariant (ASM-009):</strong> Intentionally contains NO client timestamp,
 * duration, or deadline fields. All timing is computed strictly from the server UTC clock.</p>
 */
public record StartExamAttemptRequest(
        @Size(max = 128, message = "idempotencyKey must not exceed 128 characters")
        String idempotencyKey
) {}
