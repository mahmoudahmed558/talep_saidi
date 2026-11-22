package com.elsaidi.TalebSaidi.assessment.domain;

/**
 * Supported question types in Taleb Saidi Question Bank & Exams (V004__assessment.sql, ASM-001).
 */
public enum QuestionType {
    /** Multiple-choice question with 2..6 options and exactly 1 correct option. */
    MCQ_SINGLE,
    /** Multiple-choice question with 2..6 options and 1 or more correct options. */
    MCQ_MULTI,
    /** True/False question with exactly 2 options and exactly 1 correct option. */
    TRUE_FALSE,
    /** Open-ended essay question with 0 options; requires manual teacher/moderator grading. */
    ESSAY;

    public boolean isAutoGradable() {
        return this != ESSAY;
    }

    public boolean requiresManualGrading() {
        return this == ESSAY;
    }

    public boolean requiresOptions() {
        return this != ESSAY;
    }
}
