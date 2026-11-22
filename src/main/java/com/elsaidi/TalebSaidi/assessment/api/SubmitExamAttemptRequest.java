package com.elsaidi.TalebSaidi.assessment.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Optional request body when finalizing an exam/homework attempt (ASM-012).
 *
 * <p>Allows flushing any last-second unsaved {@code finalAnswers} atomically inside the same
 * submission transaction (only if within server-side deadline + 5s grace) so the last selected
 * answer is never lost.</p>
 */
public record SubmitExamAttemptRequest(
        @Valid
        @Size(max = 250, message = "finalAnswers cannot exceed 250 items")
        List<AutosaveAnswerItem> finalAnswers
) {}
