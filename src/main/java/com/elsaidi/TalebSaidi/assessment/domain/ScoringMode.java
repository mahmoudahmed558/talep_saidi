package com.elsaidi.TalebSaidi.assessment.domain;

/**
 * Server-side scoring strategy derived from a question's {@link QuestionType} (ASM-001).
 */
public enum ScoringMode {
    /** Auto-graded: awards full marks when the single selected option matches the unique correct option. */
    EXACT_SINGLE_MATCH,
    /** Auto-graded: awards full marks when the selected option set exactly matches all correct options. */
    EXACT_MULTI_MATCH,
    /** Manually graded by teacher or authorized grader against server-side rubric/explanation. */
    MANUAL_RUBRIC
}
