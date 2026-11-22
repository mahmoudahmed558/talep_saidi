package com.elsaidi.TalebSaidi.catalog.application;

/**
 * Storage SPI for managing private, non-public lesson attachment blobs (MED-008, ص 19, 90-93).
 * Attachments are strictly stored in private repositories and never exposed via public buckets.
 */
public interface PrivateAttachmentStorage {

    /**
     * Stores raw attachment data under the given private storage key.
     */
    void store(String fileKey, byte[] data, String contentType);

    /**
     * Loads raw attachment data from private storage.
     * Returns null or empty array if file does not exist.
     */
    byte[] load(String fileKey);

    /**
     * Checks if a file exists in private storage.
     */
    boolean exists(String fileKey);
}
