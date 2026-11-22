package com.elsaidi.TalebSaidi.catalog.application;

/**
 * Encapsulates verified attachment file data and headers for secure delivery (MED-008).
 */
public record DownloadedAttachmentPayload(
        String fileName,
        String contentType,
        long sizeBytes,
        byte[] data
) {
}
