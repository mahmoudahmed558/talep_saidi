package com.elsaidi.TalebSaidi.identity.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Egyptian mobile phone normalizer and validator conforming to NTRA numbering rules
 * and Egyptian Data Protection Law 151/2020 privacy requirements (D-012, D-018).
 * <p>
 * Supported operators:
 * <ul>
 *     <li>Vodafone Egypt: {@code 010} / {@code +2010}</li>
 *     <li>Etisalat Misr: {@code 011} / {@code +2011}</li>
 *     <li>Orange Egypt: {@code 012} / {@code +2012}</li>
 *     <li>WE (Telecom Egypt): {@code 015} / {@code +2015}</li>
 * </ul>
 * <p>
 * Standard canonical storage format is E.164 (13 characters, e.g., {@code +201012345678}).
 * Middle 4 digits are masked in application logs and PII projections (e.g., {@code +2010****5678}).
 */
public final class PhoneNormalizer {

    private static final Pattern SEPARATORS_PATTERN = Pattern.compile("[\\s\\-().]+");
    private static final Pattern EGYPTIAN_E164_PATTERN = Pattern.compile("^\\+201[0125][0-9]{8}$");

    private PhoneNormalizer() {
    }

    /**
     * Normalizes an Egyptian mobile phone number into canonical E.164 format ({@code +201[0125]xxxxxxxx}).
     * Handles local numbers ({@code 010...}), international with or without plus ({@code 2010...}, {@code +2010...}),
     * double zero international access ({@code 002010...}), formatted strings with spaces/hyphens/parentheses,
     * and Eastern Arabic-Indic / Persian digits ({@code ٠١٠...}, {@code ۰۱۰...}).
     *
     * @param rawPhone raw input string
     * @return 13-character canonical E.164 string (e.g., {@code +201012345678})
     * @throws BusinessException with {@link ErrorCode#VALIDATION_FAILED} if phone is blank, malformed, or not a valid Egyptian mobile
     */
    public static String normalize(String rawPhone) {
        if (rawPhone == null || rawPhone.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Phone number must not be blank");
        }

        String cleaned = toAsciiDigits(rawPhone).trim();
        cleaned = SEPARATORS_PATTERN.matcher(cleaned).replaceAll("");

        String e164;
        if (cleaned.startsWith("00201") && cleaned.length() == 14) {
            e164 = "+" + cleaned.substring(2);
        } else if (cleaned.startsWith("201") && cleaned.length() == 12) {
            e164 = "+" + cleaned;
        } else if (cleaned.startsWith("01") && cleaned.length() == 11) {
            e164 = "+2" + cleaned;
        } else if (cleaned.startsWith("+201") && cleaned.length() == 13) {
            e164 = cleaned;
        } else {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "Invalid Egyptian mobile phone number format: " + maskSafe(rawPhone)
            );
        }

        if (!EGYPTIAN_E164_PATTERN.matcher(e164).matches()) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "Invalid Egyptian mobile carrier prefix or digit length: " + maskSafe(rawPhone)
            );
        }

        return e164;
    }

    /**
     * Normalizes an Egyptian mobile phone number into 11-digit local national format ({@code 01[0125]xxxxxxxx}).
     *
     * @param rawPhone raw input string
     * @return 11-digit national phone string (e.g., {@code 01012345678})
     */
    public static String normalizeToNational(String rawPhone) {
        String e164 = normalize(rawPhone);
        return "0" + e164.substring(3);
    }

    /**
     * Null-safe, exception-safe validation check for Egyptian mobile phone numbers.
     *
     * @param rawPhone candidate phone string
     * @return true if valid Egyptian mobile number, false otherwise
     */
    public static boolean isValid(String rawPhone) {
        if (rawPhone == null || rawPhone.isBlank()) {
            return false;
        }
        try {
            normalize(rawPhone);
            return true;
        } catch (BusinessException ex) {
            return false;
        }
    }

    /**
     * Identifies the Egyptian mobile network operator (MNO) for the given phone number.
     *
     * @param rawPhone raw or normalized phone string
     * @return {@link EgyptianCarrier}
     * @throws BusinessException if the number is not a valid Egyptian mobile
     */
    public static EgyptianCarrier detectCarrier(String rawPhone) {
        String e164 = normalize(rawPhone);
        return EgyptianCarrier.fromNormalizedE164(e164)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.VALIDATION_FAILED,
                        "Unknown Egyptian carrier for number: " + maskSafe(rawPhone)
                ));
    }

    /**
     * Safely attempts to detect the carrier without throwing exceptions.
     */
    public static Optional<EgyptianCarrier> findCarrier(String rawPhone) {
        if (!isValid(rawPhone)) {
            return Optional.empty();
        }
        try {
            return Optional.of(detectCarrier(rawPhone));
        } catch (Exception ex) {
            return Optional.empty();
        }
    }

    /**
     * Masks the middle 4 digits of a phone number to prevent cleartext PII leakage in logs,
     * audit trails, and UI projections per Egyptian Law 151/2020.
     * <p>
     * Examples:
     * <ul>
     *     <li>E.164: {@code +201012345678} -> {@code +2010****5678}</li>
     *     <li>National: {@code 01012345678} -> {@code 010****5678}</li>
     *     <li>Arabic: {@code ٠١٠١٢٣٤٥٦٧٨} -> {@code 010****5678}</li>
     * </ul>
     *
     * @param phone raw or normalized phone number
     * @return masked phone string
     */
    public static String mask(String phone) {
        if (phone == null || phone.isBlank()) {
            return "***";
        }

        String cleaned = toAsciiDigits(phone).trim();
        cleaned = SEPARATORS_PATTERN.matcher(cleaned).replaceAll("");

        if (cleaned.startsWith("+20") && cleaned.length() == 13) {
            // E.164: keep +201x (5 chars), mask 4 digits, keep last 4 digits
            return cleaned.substring(0, 5) + "****" + cleaned.substring(9);
        }

        if (cleaned.startsWith("01") && cleaned.length() == 11) {
            // National: keep 01x (3 chars), mask 4 digits, keep last 4 digits
            return cleaned.substring(0, 3) + "****" + cleaned.substring(7);
        }

        if (cleaned.startsWith("00201") && cleaned.length() == 14) {
            // International with 00: keep 00201x (6 chars), mask 4 digits, keep last 4 digits
            return cleaned.substring(0, 6) + "****" + cleaned.substring(10);
        }

        if (cleaned.startsWith("201") && cleaned.length() == 12) {
            // International without +: keep 201x (4 chars), mask 4 digits, keep last 4 digits
            return cleaned.substring(0, 4) + "****" + cleaned.substring(8);
        }

        if (cleaned.length() >= 8) {
            int prefixLen = cleaned.startsWith("+") ? Math.min(5, cleaned.length() - 4) : Math.min(3, cleaned.length() - 4);
            int suffixLen = 4;
            int maskLen = cleaned.length() - prefixLen - suffixLen;
            return cleaned.substring(0, prefixLen) + "*".repeat(Math.max(maskLen, 3)) + cleaned.substring(cleaned.length() - suffixLen);
        }

        return "***";
    }

    /**
     * Null-safe and exception-safe wrapper for {@link #mask(String)} guaranteed never to throw.
     */
    public static String maskSafe(String phone) {
        try {
            return mask(phone);
        } catch (Exception ex) {
            return "***";
        }
    }

    /**
     * Converts Eastern Arabic-Indic numerals (٠-٩) and Extended Arabic-Indic / Persian numerals (۰-۹)
     * into standard Western ASCII digits (0-9).
     */
    public static String toAsciiDigits(String input) {
        if (input == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c >= '\u0660' && c <= '\u0669') { // Arabic-Indic ٠-٩
                sb.append((char) ('0' + (c - '\u0660')));
            } else if (c >= '\u06F0' && c <= '\u06F9') { // Extended Arabic-Indic / Persian ۰-۹
                sb.append((char) ('0' + (c - '\u06F0')));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
