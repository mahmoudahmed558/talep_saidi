package com.elsaidi.TalebSaidi.enrollment.application;

import com.elsaidi.TalebSaidi.enrollment.api.ActivationCodeExportFormat;

import java.util.UUID;

/**
 * Rendered printable activation code export payload (ENR-004).
 *
 * <p>{@link #toString()} never exposes raw bytes or code content.</p>
 */
public record ExportedActivationCodeFile(
        UUID batchId,
        ActivationCodeExportFormat format,
        String filename,
        String contentType,
        int quantity,
        byte[] content
) {
    @Override
    public String toString() {
        return "ExportedActivationCodeFile{"
                + "batchId=" + batchId
                + ", format=" + format
                + ", filename='" + filename + '\''
                + ", contentType='" + contentType + '\''
                + ", quantity=" + quantity
                + ", sizeBytes=" + (content != null ? content.length : 0)
                + '}';
    }
}
