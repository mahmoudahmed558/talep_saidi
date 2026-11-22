package com.elsaidi.TalebSaidi.assessment.domain;

/**
 * Controls when (if ever) a question's model explanation may be revealed to a student (ASM-001, V014).
 *
 * <p><strong>Security invariant:</strong> Explanations are NEVER exposed while an attempt is still
 * {@code IN_PROGRESS} regardless of policy.</p>
 */
public enum ExplanationPolicy {
    /** Visible to the student as soon as their attempt is submitted. */
    AFTER_SUBMISSION,
    /** Visible only after the teacher/system releases exam results (safe default). */
    AFTER_RESULTS_RELEASE,
    /** Kept strictly private on the server for teacher/grader rubric reference only. */
    NEVER;

    public boolean isVisibleToStudent(boolean attemptSubmitted, boolean resultsReleased) {
        if (!attemptSubmitted) {
            return false;
        }
        return switch (this) {
            case AFTER_SUBMISSION -> true;
            case AFTER_RESULTS_RELEASE -> resultsReleased;
            case NEVER -> false;
        };
    }
}
