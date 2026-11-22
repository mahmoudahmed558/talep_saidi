package com.elsaidi.TalebSaidi.enrollment.api;

/**
 * Supported printable export formats for activation code batches (ENR-004).
 */
public enum ActivationCodeExportFormat {
    CSV("text/csv; charset=UTF-8", "csv"),
    PDF("application/pdf", "pdf");

    private final String contentType;
    private final String extension;

    ActivationCodeExportFormat(String contentType, String extension) {
        this.contentType = contentType;
        this.extension = extension;
    }

    public String getContentType() {
        return contentType;
    }

    public String getExtension() {
        return extension;
    }
}
