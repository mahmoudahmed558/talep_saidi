package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.domain.ExamKind;
import com.elsaidi.TalebSaidi.assessment.domain.ExamResultPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.ExamWindowState;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Server-time verified assessment entry view confirming the student can enter (ASM-007).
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
        boolean shuffleQuestions,
        BigDecimal totalMarks,
        long questionCount,
        ExamWindowState windowState,
        Instant serverTime
) {}
