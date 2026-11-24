package com.elsaidi.TalebSaidi.identity.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Confirmation payload returned after irreversible student account anonymization and erasure (D-012).
 */
public record StudentAccountDeletionResponse(
        UUID userId,
        String status,
        Instant deletedAt
) {
}
