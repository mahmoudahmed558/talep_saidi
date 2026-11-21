package com.elsaidi.TalebSaidi.media.application;

/**
 * Direct-to-provider browser upload protocol advertised by an {@link UploadTicket} (MED-002).
 */
public enum UploadProtocol {
    /**
     * Resumable chunked upload over TUS 1.0.0 protocol (recommended for Egyptian networks).
     */
    TUS,

    /**
     * Single-shot or presigned HTTP PUT upload.
     */
    DIRECT_PUT
}
