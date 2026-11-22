package com.elsaidi.TalebSaidi.media.application;

import java.time.Instant;
import java.util.UUID;

/**
 * Dynamic student watermark configuration and cryptographic HMAC signature for in-player rendering (MED-007, ص 69-73, 88-89).
 *
 * <p><strong>Notice:</strong> This watermark serves visual deterrence and forensic attribution in the event of screen recording.
 * It is not a hardware-grade DRM and does not encrypt screen memory buffers.</p>
 */
public record VideoWatermarkView(
        String displayText,
        String studentName,
        String maskedPhone,
        String viewerRef,
        UUID sessionId,
        Instant serverTimestamp,
        int intervalSeconds,
        String signature,
        String deterrenceNotice
) {
    public static final String DEFAULT_NOTICE = "Visual deterrence & forensic attribution; not hardware DRM";

    @Override
    public String toString() {
        return "VideoWatermarkView{"
                + "displayText='" + displayText + '\''
                + ", studentName='" + studentName + '\''
                + ", maskedPhone='" + maskedPhone + '\''
                + ", viewerRef='" + viewerRef + '\''
                + ", sessionId=" + sessionId
                + ", serverTimestamp=" + serverTimestamp
                + ", intervalSeconds=" + intervalSeconds
                + ", signature='[REDACTED_HMAC]'"
                + ", deterrenceNotice='" + deterrenceNotice + '\''
                + '}';
    }
}
