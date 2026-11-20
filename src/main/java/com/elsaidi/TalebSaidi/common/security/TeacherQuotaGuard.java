package com.elsaidi.TalebSaidi.common.security;

import java.util.UUID;

/**
 * Cross-module SPI in {@code common.security} implemented by {@code teacherspace} to enforce
 * server-side tenant quotas (staff seats, enrolled students, video count/duration) across modules
 * without introducing direct entity or repository dependencies (TEN-006).
 */
public interface TeacherQuotaGuard {

    void assertCanAddStaff(UUID teacherId);

    void assertCanEnrollNewStudent(UUID teacherId, UUID studentId);

    void assertCanUploadVideo(UUID teacherId, int additionalDurationSec);
}
