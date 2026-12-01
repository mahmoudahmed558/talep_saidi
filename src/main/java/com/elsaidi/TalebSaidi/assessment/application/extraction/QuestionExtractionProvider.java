package com.elsaidi.TalebSaidi.assessment.application.extraction;

/**
 * Application-layer SPI port for extracting staging question drafts from images, PDFs, or
 * structured text while keeping vendor HTTP/AI details strictly out of {@code domain} and
 * {@code application} packages (Wave 06 — ISS-06).
 */
public interface QuestionExtractionProvider {

    boolean isVisionConfigured();

    ExtractionResult extract(ExtractionRequest request);
}
