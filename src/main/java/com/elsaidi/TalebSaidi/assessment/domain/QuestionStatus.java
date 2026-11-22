package com.elsaidi.TalebSaidi.assessment.domain;

/**
 * Lifecycle state of a Question Bank item (V004__assessment.sql, ASM-001, ASM-002).
 * Archiving preserves immutability of past exam snapshots (BR-07).
 */
public enum QuestionStatus {
    ACTIVE,
    ARCHIVED
}
