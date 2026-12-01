package com.elsaidi.TalebSaidi.assessment.domain;

/**
 * Controls which finalized attempt constitutes a student's official recorded score when
 * {@code maxAttempts > 1} (Wave 05 — ISS-07A-2).
 *
 * <p>Used as the single canonical rule across Teacher reports (summary KPIs, pass/fail, averages,
 * student gradebook) and Student dashboards/grouped result cards so no view ever silently defaults
 * to an arbitrary attempt.</p>
 */
public enum ScoreAggregationPolicy {
    /** The student's first graded attempt ({@code attempt_no ASC}) is the official score (safe default for scheduled EXAM). */
    FIRST_ATTEMPT,
    /** The student's highest graded score ({@code final_score DESC}) is the official score (default for practice HOMEWORK). */
    HIGHEST_SCORE,
    /** The student's latest graded attempt ({@code attempt_no DESC}) is the official score. */
    LATEST_ATTEMPT;

    public static ScoreAggregationPolicy defaultFor(ExamKind kind) {
        return kind == ExamKind.EXAM ? FIRST_ATTEMPT : HIGHEST_SCORE;
    }
}
