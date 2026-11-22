package com.elsaidi.TalebSaidi.assessment.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * Domain/application event published after an exam/homework attempt is atomically finalized (ASM-012).
 * Enables downstream consumers (auto-grading ASM-013, progress unlock D-009, notifications) without coupling.
 */
public record ExamAttemptSubmittedEvent(
        UUID attemptId,
        UUID examId,
        UUID courseId,
        UUID studentId,
        ExamAttemptSubmitReason submitReason,
        ExamAttemptStatus finalStatus,
        int answeredQuestionCount,
        int totalQuestionCount,
        Instant submittedAt
) {}
