package com.elsaidi.TalebSaidi.teacherspace.domain;

/**
 * Lifecycle states of an isolated teacher space tenant (TEN-001).
 * Corresponds to CHECK (status IN ('ACTIVE','SUSPENDED')) on {@code teacher_profiles}.
 */
public enum TeacherStatus {
    ACTIVE,
    SUSPENDED
}
