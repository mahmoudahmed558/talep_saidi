package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.domain.ExamAttemptStatus;
import com.elsaidi.TalebSaidi.assessment.domain.ExamKind;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Full student-facing view of an active or resumed exam/homework attempt (ASM-008, ASM-009).
 *
 * <p>All timestamps are canonical UTC {@link Instant} values computed exclusively on the server.
 * Embedded {@code questions} are frozen snapshot projections stripped of answer keys and explanations.</p>
 */
public record StudentExamAttemptView(
        UUID attemptId,
        UUID examId,
        UUID courseId,
        UUID studentId,
        ExamKind kind,
        String title,
        int attemptNo,
        int maxAttempts,
        ExamAttemptStatus status,
        boolean idempotentReplay,
        Instant startedAt,
        Instant deadlineAt,
        Instant effectiveDeadlineAt,
        int graceSeconds,
        int disconnectTimeoutSeconds,
        Instant lastSeenAt,
        Instant submittedAt,
        Instant serverTime,
        long remainingSeconds,
        boolean inGraceWindow,
        boolean expired,
        String timezone,
        BigDecimal totalMarks,
        Map<String, Object> answersDraft,
        List<StudentExamQuestionView> questions
) {}
