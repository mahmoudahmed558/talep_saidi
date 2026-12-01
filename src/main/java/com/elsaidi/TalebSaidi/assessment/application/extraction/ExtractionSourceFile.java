package com.elsaidi.TalebSaidi.assessment.application.extraction;

/**
 * Validated in-memory binary input for question extraction (images or PDF).
 * Never persisted to temporary disk files and never contains student PII (Wave 06 — ISS-06).
 */
public record ExtractionSourceFile(
        String sanitizedFileName,
        String verifiedMimeType,
        byte[] bytes
) {
}
