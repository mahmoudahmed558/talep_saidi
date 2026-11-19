package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.identity.domain.DeviceStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * Public projection of a registered device (omits {@code fingerprintHash}).
 */
public record DeviceView(
        UUID id,
        String label,
        DeviceStatus status,
        Instant firstSeenAt,
        Instant lastSeenAt
) {
}
