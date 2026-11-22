package com.elsaidi.TalebSaidi.assessment.domain;

/**
 * Assessment kind stored in {@code exams.kind} (V004__assessment.sql, ASM-003, ASM-004).
 *
 * <ul>
 *   <li>{@link #HOMEWORK} - Lesson-linked practice homework with optional due date and flexible attempts (ASM-003).</li>
 *   <li>{@link #EXAM} - Scheduled timed exam requiring starts_at, ends_at, and duration_min (BR-06, ASM-004).</li>
 * </ul>
 */
public enum ExamKind {
    HOMEWORK,
    EXAM
}
