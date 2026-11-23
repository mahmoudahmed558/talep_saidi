package com.elsaidi.TalebSaidi.teacherspace.api;

import jakarta.validation.constraints.Size;

/**
 * Request payload for recording an operational or administrative reason when suspending a teacher space (ADM-001).
 */
public record SuspendTeacherRequest(
        @Size(min = 5, max = 500, message = "Reason must be between 5 and 500 characters")
        String reason
) {
}
