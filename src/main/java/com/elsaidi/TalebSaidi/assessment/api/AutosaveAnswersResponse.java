package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.domain.ExamAttemptStatus;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Server-authoritative response after an idempotent conditional JSONB autosave / heartbeat (ASM-010).
 */
public record AutosaveAnswersResponse(
        UUID attemptId,
        UUID examId,
        ExamAttemptStatus status,
        List<Long> savedQuestionIds,
        List<Long> skippedOutOfOrderQuestionIds,
        Instant lastSeenAt,
        Instant serverTime,
        Instant deadlineAt,
        Instant effectiveDeadlineAt,
        long remainingSeconds,
        boolean inGraceWindow,
        int recommendedDebounceMs,
        int recommendedAutosaveIntervalSeconds,
        String timezone,
        long version,
        Map<String, Object> answersDraft
) {}
