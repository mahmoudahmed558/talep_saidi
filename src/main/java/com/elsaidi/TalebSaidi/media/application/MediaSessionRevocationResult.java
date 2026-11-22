package com.elsaidi.TalebSaidi.media.application;

/**
 * Outcome of requesting provider-side active media session revocation for a viewer whose
 * enrollment was revoked or suspended (LRN-004, D-027).
 *
 * <p>Providers that maintain stateful streaming sessions (such as {@code mock}) return
 * {@code providerSupportsSessionRevocation = true} with the count of invalidated tokens/sessions.
 * Stateless CDN token providers (such as Bunny Stream Token Auth V2) honestly return
 * {@code providerSupportsSessionRevocation = false} and document that revocation is enforced via
 * short TTL tokens, cache invalidation, and live enrollment re-checks on every request.</p>
 */
public record MediaSessionRevocationResult(
        String providerName,
        boolean providerSupportsSessionRevocation,
        int revokedSessionCount,
        String note
) {
}
