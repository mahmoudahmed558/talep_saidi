package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.domain.AnswerRevealPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.ExamAttemptStatus;
import com.elsaidi.TalebSaidi.assessment.domain.ExamAttemptSubmitReason;
import com.elsaidi.TalebSaidi.assessment.domain.ExamKind;
import com.elsaidi.TalebSaidi.assessment.domain.ExamResultPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.ScoreAggregationPolicy;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Comprehensive student assessment result view enforcing separated {@link ExamResultPolicy},
 * {@link AnswerRevealPolicy}, and {@link ScoreAggregationPolicy} (ASM-014, ISS-10A, Wave 05).
 *
 * <p><strong>Security Invariants:</strong>
 * <ul>
 *   <li>When {@link #resultsAvailable} is {@code false}, aggregate scores and question items are redacted.</li>
 *   <li>When {@link #solutionsAvailable} is {@code false}, per-option {@code correct} flags, per-question
 *       {@code correct}/{@code awardedScore}, and {@code explanation} fields are {@code null} (omitted on wire).</li>
 * </ul>
 * </p>
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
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
        AnswerRevealPolicy answerRevealPolicy,
        ScoreAggregationPolicy scoreAggregationPolicy,
        boolean resultsReleased,
        boolean resultsAvailable,
        boolean solutionsAvailable,
        BigDecimal autoScore,
        BigDecimal manualScore,
        BigDecimal finalScore,
        BigDecimal totalMarks,
        String message,
        List<StudentExamQuestionResultView> questions
) {}
