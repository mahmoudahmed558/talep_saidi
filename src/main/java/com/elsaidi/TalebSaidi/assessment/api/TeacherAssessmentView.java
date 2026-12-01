package com.elsaidi.TalebSaidi.assessment.api;

import com.elsaidi.TalebSaidi.assessment.domain.AnswerRevealPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.ExamKind;
import com.elsaidi.TalebSaidi.assessment.domain.ExamResultPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.ExamStatus;
import com.elsaidi.TalebSaidi.assessment.domain.ExamWindowState;
import com.elsaidi.TalebSaidi.assessment.domain.ScoreAggregationPolicy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Teacher/moderator authoring view for a Homework or Exam configuration (ASM-003, ASM-004, Wave 05).
 */
public record TeacherAssessmentView(
        UUID id,
        UUID teacherId,
        UUID courseId,
        String courseTitle,
        UUID lessonId,
        String lessonTitle,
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
        long questionCount,
        BigDecimal totalMarks,
        ExamStatus status,
        ExamWindowState windowState,
        Instant resultsReleasedAt,
        UUID createdBy,
        UUID approvedBy,
        String reviewNote,
        Long version,
        Instant createdAt,
        Instant updatedAt
) {
}
