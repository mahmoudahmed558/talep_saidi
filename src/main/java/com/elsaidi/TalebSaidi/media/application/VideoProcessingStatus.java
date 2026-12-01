package com.elsaidi.TalebSaidi.media.application;

/**
 * Provider-agnostic processing lifecycle status of a remote video asset (MED-002).
 * Maps cleanly onto the {@code video_assets.status} column defined in V002.
 */
public enum VideoProcessingStatus {
    UPLOADING,
    PROCESSING,
    READY,
    FAILED,
    CANCELED,
    ARCHIVED
}
