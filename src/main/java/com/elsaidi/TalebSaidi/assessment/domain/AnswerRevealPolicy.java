package com.elsaidi.TalebSaidi.assessment.domain;

import java.time.Instant;
import java.util.Objects;

/**
 * Controls when per-question correctness ({@code isCorrect}), answer keys ({@code option.correct}),
 * per-question awarded scores, and explanations become visible to the student (Wave 05 — ISS-07A-2).
 *
 * <p>Strictly independent of {@link ExamResultPolicy} (which controls aggregate score timing) and
 * {@link ScoreAggregationPolicy} (which controls official score selection across multiple attempts).
 * Solutions are NEVER shown before aggregate results are allowed by {@link ExamResultPolicy}.</p>
 */
public enum AnswerRevealPolicy {
    /** Reveal answer keys & explanations immediately after each submitted attempt (once score timing allows). */
    AFTER_EACH_ATTEMPT,
    /** Keep answer keys & explanations hidden while student has remaining attempts; unlock after exhausting all attempts, window close, or manual release. */
    AFTER_ALL_ATTEMPTS,
    /** Keep answer keys & explanations hidden until the assessment window closes ({@code endsAt}) or results are manually released. */
    AFTER_CLOSE,
    /** Keep answer keys & explanations hidden until the teacher explicitly clicks release results ({@code resultsReleasedAt}). */
    AFTER_RELEASE,
    /** Never reveal answer keys, per-question correctness, or explanations to students. */
    NEVER;

    /**
     * Evaluates whether solutions (answer keys, per-question correctness, explanations) are visible at {@code now}.
     * Callers MUST verify {@link ExamResultPolicy} allows showing scores first.
     */
    public boolean canRevealSolutions(
            boolean scoreVisible,
            int finalizedAttemptsCount,
            int maxAttempts,
            Instant endsAt,
            Instant resultsReleasedAt,
            Instant now) {
        if (!scoreVisible) {
            return false;
        }
        Objects.requireNonNull(now, "now must not be null");
        boolean released = resultsReleasedAt != null && !now.isBefore(resultsReleasedAt);
        boolean closed = endsAt != null && !now.isBefore(endsAt);

        return switch (this) {
            case AFTER_EACH_ATTEMPT -> true;
            case AFTER_ALL_ATTEMPTS -> released || closed || finalizedAttemptsCount >= maxAttempts;
            case AFTER_CLOSE -> released || closed;
            case AFTER_RELEASE -> released;
            case NEVER -> false;
        };
    }

    /**
     * Derives the safe default reveal policy when omitted by a caller, aligned with {@link ExamResultPolicy}.
     */
    public static AnswerRevealPolicy defaultFor(ExamResultPolicy resultPolicy) {
        if (resultPolicy == ExamResultPolicy.MANUAL) {
            return AFTER_RELEASE;
        }
        if (resultPolicy == ExamResultPolicy.AFTER_CLOSE) {
            return AFTER_CLOSE;
        }
        return AFTER_ALL_ATTEMPTS;
    }
}
