package com.elsaidi.TalebSaidi.assessment.domain;

/**
 * Publishing lifecycle state of a Homework or Exam (V004__assessment.sql, BR-02, BR-07, ASM-003, ASM-004).
 */
public enum ExamStatus {
    DRAFT,
    PENDING_REVIEW,
    REJECTED,
    PUBLISHED,
    ARCHIVED;

    public boolean isEditable() {
        return this == DRAFT || this == REJECTED;
    }

    public boolean isFrozen() {
        return this == PUBLISHED || this == ARCHIVED;
    }
}
