package com.elsaidi.TalebSaidi.assessment.application.extraction;

import java.util.List;

/**
 * Result of a staging question extraction operation. Never persisted directly to the Question Bank;
 * always presented to the teacher/moderator in the Staging Review workspace first (Wave 06 — ISS-06).
 */
public record ExtractionResult(
        String providerUsed,
        boolean visionConfigured,
        boolean fallbackUsed,
        int processedFiles,
        int totalPagesInspected,
        List<String> globalWarnings,
        List<ExtractedQuestionDraft> items
) {
}
