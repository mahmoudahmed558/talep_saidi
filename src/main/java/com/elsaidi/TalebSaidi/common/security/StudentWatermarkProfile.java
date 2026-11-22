package com.elsaidi.TalebSaidi.common.security;

import java.util.UUID;

/**
 * Minimal identity profile for video viewport dynamic watermark rendering (MED-007, D-005).
 * Contains only safe, masked student display attributes.
 */
public record StudentWatermarkProfile(
        UUID userId,
        String fullName,
        String maskedPhone
) {
}
