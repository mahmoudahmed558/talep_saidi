package com.elsaidi.TalebSaidi.assessment.domain;

/**
 * Lifecycle state of a student exam/homework attempt (V004 {@code exam_attempts.status}).
 */
public enum ExamAttemptStatus {
    IN_PROGRESS,
    PENDING_MANUAL,
    GRADED;

    public boolean isActive() {
        return this == IN_PROGRESS;
    }
}
