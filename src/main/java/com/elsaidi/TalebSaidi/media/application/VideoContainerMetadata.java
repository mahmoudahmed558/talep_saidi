package com.elsaidi.TalebSaidi.media.application;

/**
 * Validated container metadata extracted from a physical video file before marking an asset {@code READY}.
 */
public record VideoContainerMetadata(
        String containerFormat,
        String videoCodec,
        int durationSec,
        long sizeBytes,
        String contentType
) {
}
