package com.elsaidi.TalebSaidi.platform.api;

import com.elsaidi.TalebSaidi.platform.domain.AdminBroadcast;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/**
 * DTO contracts for Super Admin Broadcast Campaigns and Global System Banners (Wave 07 — ISS-01).
 */
public final class AdminBroadcastDtos {

    private AdminBroadcastDtos() {
    }

    public record BroadcastPreviewRequest(
            @NotNull AdminBroadcast.AudienceType audienceType,
            String targetGrade,
            UUID targetTeacherId
    ) {}

    public record BroadcastPreviewView(
            AdminBroadcast.AudienceType audienceType,
            String targetGrade,
            UUID targetTeacherId,
            long recipientCount,
            String audienceLabelAr
    ) {}

    public record CreateBroadcastRequest(
            @Size(max = 120) String idempotencyKey,
            @NotBlank @Size(max = 200) String title,
            @NotBlank @Size(max = 4000) String body,
            @NotNull AdminBroadcast.AudienceType audienceType,
            String targetGrade,
            UUID targetTeacherId,
            Boolean showAsBanner,
            AdminBroadcast.BannerSeverity bannerSeverity,
            Instant scheduledAt,
            Instant expiresAt,
            @NotBlank @Size(min = 5, max = 500) String reason
    ) {}

    public record BroadcastReasonRequest(
            @NotBlank @Size(min = 5, max = 500) String reason
    ) {}

    public record AdminBroadcastView(
            UUID id,
            String idempotencyKey,
            String title,
            String body,
            AdminBroadcast.AudienceType audienceType,
            String targetGrade,
            UUID targetTeacherId,
            boolean showAsBanner,
            AdminBroadcast.BannerSeverity bannerSeverity,
            AdminBroadcast.BroadcastStatus status,
            Instant scheduledAt,
            Instant expiresAt,
            int estimatedRecipients,
            int deliveredCount,
            int failedCount,
            int retryCount,
            String lastError,
            String reason,
            UUID createdBy,
            Instant createdAt,
            Instant completedAt,
            UUID cancelledBy,
            Instant cancelledAt,
            boolean idempotentReplay
    ) {}

    public record PublicSystemBannerView(
            UUID id,
            String title,
            String body,
            AdminBroadcast.BannerSeverity severity,
            AdminBroadcast.AudienceType audienceType,
            String targetGrade,
            Instant expiresAt,
            Instant createdAt
    ) {}
}
