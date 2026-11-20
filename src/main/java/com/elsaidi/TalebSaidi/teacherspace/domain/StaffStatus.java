package com.elsaidi.TalebSaidi.teacherspace.domain;

/**
 * Membership status of a teaching assistant in a teacher space (TEN-002).
 * Corresponds to CHECK (status IN ('ACTIVE','SUSPENDED')) on {@code teacher_staff}.
 */
public enum StaffStatus {
    ACTIVE,
    SUSPENDED
}
