package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.domain.ExamAttemptStatus;
import com.elsaidi.TalebSaidi.assessment.domain.ExamAttemptSubmitReason;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Compact student-facing summary of an exam/homework attempt with server-computed UTC timing metadata.
 */
public record StudentExamAttemptSummaryView(
        UUID attemptId,
        UUID examId,
        int attemptNo,
        ExamAttemptStatus status,
        ExamAttemptSubmitReason submitReason,
        Instant startedAt,
        Instant deadlineAt,
        Instant effectiveDeadlineAt,
        int graceSeconds,
        Instant lastSeenAt,
        Instant submittedAt,
        Instant serverTime,
        long remainingSeconds,
        boolean inGraceWindow,
        boolean expired,
        String timezone,
        BigDecimal finalScore
) {}
