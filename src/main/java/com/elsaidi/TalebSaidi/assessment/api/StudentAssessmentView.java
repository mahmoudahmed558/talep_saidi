package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.domain.ExamKind;
import com.elsaidi.TalebSaidi.assessment.domain.ExamResultPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.ExamWindowState;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Strictly student-safe view of a published Homework or Exam (ASM-003, ASM-004).
 * Never exposes internal review notes, author IDs, or answer keys.
 */
public record StudentAssessmentView(
        UUID id,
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
        boolean answersVisibleAfterSubmission,
        boolean shuffleQuestions,
        BigDecimal totalMarks,
        ExamWindowState windowState
) {
}
