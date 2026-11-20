package com.elsaidi.TalebSaidi.teacherspace.api;

import com.elsaidi.TalebSaidi.teacherspace.domain.StaffStatus;

import java.time.Instant;
import java.util.UUID;

public record TeacherStaffView(
        UUID id,
        UUID teacherId,
        UUID staffUserId,
        StaffStatus status,
        Instant createdAt
) {
}
