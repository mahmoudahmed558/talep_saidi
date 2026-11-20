package com.elsaidi.TalebSaidi.teacherspace.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record UpdateTeacherLimitsRequest(
        @Min(value = 1, message = "maxStudents must be at least 1")
        @Max(value = 1000000, message = "maxStudents exceeds allowed ceiling")
        int maxStudents,

        @Min(value = 0, message = "maxStaff cannot be negative")
        @Max(value = 100, message = "maxStaff exceeds allowed ceiling")
        int maxStaff,

        @Min(value = 0, message = "maxVideoAssets cannot be negative")
        @Max(value = 100000, message = "maxVideoAssets exceeds allowed ceiling")
        Integer maxVideoAssets,

        @Min(value = 0, message = "maxVideoMinutes cannot be negative")
        @Max(value = 1000000, message = "maxVideoMinutes exceeds allowed ceiling")
        Integer maxVideoMinutes
) {
    public UpdateTeacherLimitsRequest(int maxStudents, int maxStaff) {
        this(maxStudents, maxStaff, null, null);
    }
}
