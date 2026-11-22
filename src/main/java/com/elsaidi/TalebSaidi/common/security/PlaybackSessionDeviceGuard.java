package com.elsaidi.TalebSaidi.common.security;

/**
 * Shared security port verifying live session validity (BR-04, D-013) and registered student device binding
 * (D-021, ID-010) prior to sensitive operations such as signed video playback authorization (MED-005).
 */
public interface PlaybackSessionDeviceGuard {

    /**
     * Verifies that the authenticated caller's session is still the user's live active session
     * and that any registered student device constraint is satisfied.
     *
     * @param caller               the authenticated user principal (must not be null)
     * @param rawDeviceFingerprint optional raw device fingerprint supplied by the client ({@code X-Device-Fingerprint})
     */
    void verifyActiveSessionAndDevice(AuthenticatedUser caller, String rawDeviceFingerprint);

    /**
     * Verifies only that the authenticated caller's session is still the user's live active session (BR-04, LRN-004).
     */
    default void verifyActiveSession(AuthenticatedUser caller) {
        verifyActiveSessionAndDevice(caller, null);
    }
}
