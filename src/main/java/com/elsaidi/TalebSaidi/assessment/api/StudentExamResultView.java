package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.domain.ExamAttemptStatus;
import com.elsaidi.TalebSaidi.assessment.domain.ExamAttemptSubmitReason;
import com.elsaidi.TalebSaidi.assessment.domain.ExamKind;
import com.elsaidi.TalebSaidi.assessment.domain.ExamResultPolicy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Comprehensive student assessment result view enforcing {@link ExamResultPolicy} (ASM-014).
 *
 * <p><strong>Security Invariant:</strong> When {@link #resultsAvailable} is {@code false},
 * scores and question solutions are strictly redacted to prevent data leakage.</p>
 */
public record StudentExamResultView(
        UUID attemptId,
        UUID examId,
        UUID courseId,
        UUID studentId,
        ExamKind kind,
        String title,
        int attemptNo,
        ExamAttemptStatus status,
        ExamAttemptSubmitReason submitReason,
        Instant startedAt,
        Instant submittedAt,
        Instant serverTime,
        String timezone,
        ExamResultPolicy resultPolicy,
        boolean resultsReleased,
        boolean resultsAvailable,
        BigDecimal autoScore,
        BigDecimal manualScore,
        BigDecimal finalScore,
        BigDecimal totalMarks,
        String message,
        List<StudentExamQuestionResultView> questions
) {}
