package com.elsaidi.TalebSaidi.assessment.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Idempotent autosave / heartbeat request payload for an active exam attempt (ASM-010).
 *
 * <p>An empty {@code answers} list acts as a pure liveness heartbeat updating {@code last_seen_at}
 * to satisfy the D-014 60-second reconnection window.</p>
 */
public record AutosaveAnswersRequest(
        @Valid
        @Size(max = 250, message = "answers batch cannot exceed 250 items")
        List<AutosaveAnswerItem> answers
) {}
