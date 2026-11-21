package com.elsaidi.TalebSaidi.enrollment.api;

import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.UUID;

public record ManualEnrollRequest(
        @NotNull(message = "studentId is required")
        UUID studentId,
        Instant startsAt,
        Instant expiresAt
) {
}
