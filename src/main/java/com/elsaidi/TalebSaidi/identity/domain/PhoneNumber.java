package com.elsaidi.TalebSaidi.identity.domain;

import java.util.Objects;

/**
 * Immutable domain Value Object representing a validated Egyptian mobile phone number.
 * Guarantees standard E.164 and National format representation, along with operator identification.
 * <p>
 * Overrides {@link #toString()} to return the masked PII representation ({@code +2010****5678}),
 * ensuring that passing this value object to logger statements or string concatenation never
 * leaks cleartext customer phone numbers into application logs.
 */
public record PhoneNumber(
        String e164,
        String national,
        EgyptianCarrier carrier
) {
    public PhoneNumber {
        Objects.requireNonNull(e164, "e164 must not be null");
        Objects.requireNonNull(national, "national must not be null");
        Objects.requireNonNull(carrier, "carrier must not be null");
    }

    /**
     * Factory constructor parsing, normalizing, and resolving carrier for the given raw input.
     *
     * @param rawPhone raw Egyptian phone string in any accepted format
     * @return validated {@link PhoneNumber} instance
     */
    public static PhoneNumber of(String rawPhone) {
        String normalized = PhoneNormalizer.normalize(rawPhone);
        String national = PhoneNormalizer.normalizeToNational(rawPhone);
        EgyptianCarrier carrier = PhoneNormalizer.detectCarrier(normalized);
        return new PhoneNumber(normalized, national, carrier);
    }

    /**
     * Returns the PII-masked string representation suitable for public display and audit logs.
     */
    public String masked() {
        return PhoneNormalizer.mask(e164);
    }

    /**
     * Default string output returns the masked representation to protect PII in logs.
     */
    @Override
    public String toString() {
        return masked();
    }
}
