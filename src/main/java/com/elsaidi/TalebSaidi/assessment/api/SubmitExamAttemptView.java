package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.domain.ExamAttemptStatus;
import com.elsaidi.TalebSaidi.assessment.domain.ExamAttemptSubmitReason;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Idempotent finalization response returned on first and repeated attempt submissions (ASM-012).
 */
public record SubmitExamAttemptView(
        UUID attemptId,
        UUID examId,
        UUID courseId,
        int attemptNo,
        ExamAttemptStatus status,
        ExamAttemptSubmitReason submitReason,
        boolean alreadySubmitted,
        Instant startedAt,
        Instant deadlineAt,
        Instant submittedAt,
        Instant serverTime,
        String timezone,
        int totalQuestionCount,
        int answeredQuestionCount,
        List<SubmittedAnswerView> answers
) {}
