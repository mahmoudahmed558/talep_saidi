package com.elsaidi.TalebSaidi.identity.api;

/**
 * Generic anti-enumeration response returned by {@code POST /api/v1/auth/password/forgot} (ID-013).
 * Identical structure and status regardless of whether the phone number belongs to an active account.
 */
public record PasswordResetInitiatedResponse(
        String maskedPhone,
        int resendCooldownSeconds
) {
}
