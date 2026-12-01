package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.domain.AnswerRevealPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.ExamKind;
import com.elsaidi.TalebSaidi.assessment.domain.ExamResultPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.ExamWindowState;
import com.elsaidi.TalebSaidi.assessment.domain.ScoreAggregationPolicy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Server-time verified assessment entry view confirming the student can enter (ASM-007, Wave 05).
 */
public record StudentAssessmentEntryView(
        UUID assessmentId,
        UUID courseId,
        UUID lessonId,
        ExamKind kind,
        String title,
        String instructions,
        Instant startsAt,
        Instant endsAt,
        Integer durationMin,
        int maxAttempts,
        ExamResultPolicy resultPolicy,
        AnswerRevealPolicy answerRevealPolicy,
        ScoreAggregationPolicy scoreAggregationPolicy,
        boolean shuffleQuestions,
        boolean shuffleOptions,
        BigDecimal totalMarks,
        long questionCount,
        ExamWindowState windowState,
        Instant serverTime
) {}
