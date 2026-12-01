package com.elsaidi.TalebSaidi.enrollment.api;

import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentSource;
import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/**
 * Super Admin oversight DTOs for global activation code batches, safe hash-only code inspection,
 * and exceptional audited enrollment grants/revocations (Wave 07 — ISS-01).
 */
public final class AdminEnrollmentOversightDtos {

    private AdminEnrollmentOversightDtos() {
    }

    public record AdminActivationBatchView(
            UUID batchId,
            UUID teacherId,
            String teacherDisplayName,
            UUID courseId,
            String courseTitle,
            int quantity,
            long redeemedCount,
            long unusedCount,
            long revokedCount,
            String note,
            Instant expiresAt,
            Instant createdAt
    ) {
    }

    public record InspectActivationCodeRequest(
            @NotBlank(message = "Activation code is required")
            @Size(min = 4, max = 64, message = "Activation code length is invalid")
            String rawCode,

            @NotBlank(message = "Administrative reason is required")
            @Size(min = 5, max = 500, message = "Administrative reason must be between 5 and 500 characters")
            String reason
    ) {
    }

    /**
     * Safe inspection result: NEVER echoes the raw code, NEVER returns the full HMAC hash,
     * and NEVER exposes sibling codes in the batch.
     */
    public record InspectActivationCodeView(
            boolean found,
            String status,
            String hashFingerprintPrefix,
            UUID batchId,
            UUID teacherId,
            String teacherDisplayName,
            UUID courseId,
            String courseTitle,
            String maskedRedeemerPhone,
            Instant usedAt,
            Instant expiresAt
    ) {
    }

    public record AdminEnrollmentRowView(
            UUID enrollmentId,
            UUID studentId,
            String studentName,
            String maskedStudentPhone,
            UUID courseId,
            String courseTitle,
            UUID teacherId,
            String teacherDisplayName,
            EnrollmentSource source,
            EnrollmentStatus status,
            Instant startsAt,
            Instant expiresAt,
            String statusReason,
            Instant updatedAt
    ) {
    }

    public record ExceptionalGrantEnrollmentRequest(
            @NotNull(message = "studentId is required")
            UUID studentId,

            @NotNull(message = "courseId is required")
            UUID courseId,

            Instant expiresAt,

            @NotBlank(message = "Administrative reason is required")
            @Size(min = 5, max = 500, message = "Administrative reason must be between 5 and 500 characters")
            String reason
    ) {
    }

    public record ExceptionalEnrollmentReasonRequest(
            @NotBlank(message = "Administrative reason is required")
            @Size(min = 5, max = 500, message = "Administrative reason must be between 5 and 500 characters")
            String reason
    ) {
    }
}
