package com.elsaidi.TalebSaidi.identity.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;

/**
 * Lightweight phone normalizer enforcing consistent E.164 storage format on {@link User#getPhone()}.
 * Full Egyptian operator validation and DTO annotations are built in ID-002.
 */
public final class PhoneNormalizer {

    private PhoneNormalizer() {
    }

    /**
     * Normalizes input phone numbers (including Arabic-Indic digits) into clean E.164 format.
     * Supports Egyptian formats like {@code 01012345678}, {@code 201012345678}, {@code 00201012345678},
     * or {@code +201012345678} -> {@code +201012345678}.
     */
    public static String normalize(String rawPhone) {
        if (rawPhone == null || rawPhone.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Phone number must not be blank");
        }

        String ascii = toAsciiDigits(rawPhone).replaceAll("[\\s\\-().]+", "");
        if (ascii.startsWith("00")) {
            ascii = "+" + ascii.substring(2);
        } else if (ascii.startsWith("01") && ascii.length() == 11) {
            ascii = "+2" + ascii;
        } else if (ascii.startsWith("201") && ascii.length() == 12) {
            ascii = "+" + ascii;
        } else if (!ascii.startsWith("+")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Phone number must be a valid local 01x or E.164 format");
        }

        if (!ascii.matches("^\\+[1-9][0-9]{7,18}$")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid phone number format: " + rawPhone);
        }
        return ascii;
    }

    private static String toAsciiDigits(String input) {
        StringBuilder sb = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c >= '\u0660' && c <= '\u0669') { // Arabic-Indic ٠-٩
                sb.append((char) ('0' + (c - '\u0660')));
            } else if (c >= '\u06F0' && c <= '\u06F9') { // Extended Arabic-Indic ۰-۹
                sb.append((char) ('0' + (c - '\u06F0')));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
