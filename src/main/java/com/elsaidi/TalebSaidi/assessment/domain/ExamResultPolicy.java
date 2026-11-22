package com.elsaidi.TalebSaidi.assessment.domain;

import java.time.Instant;
import java.util.Objects;

/**
 * Controls when student answers, solutions, and scores become visible (V004__assessment.sql, D-008, D-015, ASM-003, ASM-004).
 *
 * <p>Per {@code D-008}/{@code D-015}, the MVP default is {@link #IMMEDIATE}.</p>
 */
public enum ExamResultPolicy {
    /** Answers/scores are shown immediately after the student submits the attempt. */
    IMMEDIATE,
    /** Answers/scores are hidden until the assessment closes ({@code endsAt}) or results are manually released. */
    AFTER_CLOSE,
    /** Answers/scores remain hidden until the teacher explicitly releases results ({@code resultsReleasedAt}). */
    MANUAL;

    /**
     * Evaluates whether a student may view detailed answers/scores at {@code now}.
     * NEVER returns {@code true} before the attempt has been submitted.
     */
    public boolean canShowAnswersAndResultToStudent(
            boolean attemptSubmitted,
            Instant endsAt,
            Instant resultsReleasedAt,
            Instant now) {
        if (!attemptSubmitted) {
            return false;
        }
        Objects.requireNonNull(now, "now must not be null");
        return switch (this) {
            case IMMEDIATE -> true;
            case AFTER_CLOSE -> resultsReleasedAt != null || (endsAt != null && !now.isBefore(endsAt));
            case MANUAL -> resultsReleasedAt != null;
        };
    }
}
