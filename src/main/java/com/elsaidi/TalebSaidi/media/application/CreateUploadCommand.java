package com.elsaidi.TalebSaidi.media.application;

import java.time.Duration;
import java.util.UUID;

/**
 * Provider-agnostic request to reserve a remote video asset and mint a direct-upload ticket (MED-002).
 * Keeps the internal platform asset/lesson reference strictly decoupled from the external provider ID.
 */
public record CreateUploadCommand(
        String title,
        UUID internalAssetRef,
        Duration ticketTtl,
        Long expectedSizeBytes
) {
    public CreateUploadCommand {
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("Video title must not be blank");
        }
        title = title.trim();
        if (ticketTtl != null && (ticketTtl.isZero() || ticketTtl.isNegative())) {
            throw new IllegalArgumentException("ticketTtl must be positive when specified");
        }
        if (expectedSizeBytes != null && expectedSizeBytes < 0) {
            throw new IllegalArgumentException("expectedSizeBytes must not be negative");
        }
    }

    public static CreateUploadCommand ofTitle(String title) {
        return new CreateUploadCommand(title, null, null, null);
    }

    public static CreateUploadCommand of(String title, UUID internalAssetRef) {
        return new CreateUploadCommand(title, internalAssetRef, null, null);
    }
}
