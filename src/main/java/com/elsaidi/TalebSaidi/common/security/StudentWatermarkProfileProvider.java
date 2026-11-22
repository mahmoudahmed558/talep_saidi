package com.elsaidi.TalebSaidi.common.security;

import java.util.Optional;
import java.util.UUID;

/**
 * Public SPI allowing media playback & catalog services to securely retrieve
 * student display identity for dynamic viewing watermark generation without
 * exposing raw entities or private profile tables (MED-007, D-005).
 */
public interface StudentWatermarkProfileProvider {
    Optional<StudentWatermarkProfile> findWatermarkProfile(UUID userId);
}
