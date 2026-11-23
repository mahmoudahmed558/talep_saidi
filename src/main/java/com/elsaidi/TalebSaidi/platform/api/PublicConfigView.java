package com.elsaidi.TalebSaidi.platform.api;

import java.io.Serializable;
import java.util.Map;

/**
 * Public configuration projection for client and mobile applications (ADM-002, DoD).
 */
public record PublicConfigView(
        boolean maintenanceMode,
        String announcementText,
        int maxFileUploadMb,
        Map<String, String> publicSettings
) implements Serializable {
}
