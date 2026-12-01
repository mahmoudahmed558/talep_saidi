package com.elsaidi.TalebSaidi.assessment.application.extraction;

import java.util.List;

/**
 * Public capabilities metadata for the Smart Question Import workspace (Wave 06 — ISS-06).
 */
public record ExtractionCapabilitiesView(
        boolean visionConfigured,
        boolean textFallbackSupported,
        boolean pdfTextExtractionSupported,
        int maxFiles,
        long maxTotalBytes,
        int maxPdfPages,
        int maxQuestionsPerBatch,
        int extractionsPerTeacherPerHour,
        List<String> supportedMimeTypes
) {
}
