package com.elsaidi.TalebSaidi.common.observability;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Thread-safe log sanitizer enforcing OPS-007 & D-018:
 *   1. Masks Egyptian mobile numbers (010/011/012/015, +20, 0020) as {@code 010****5678}.
 *   2. Redacts Bearer JWT/Opaque tokens ({@code Bearer [REDACTED]}).
 *   3. Redacts sensitive JSON and key=value fields (password, otp, token, secret, apiKey, passphrase, codeHash).
 *   4. Masks formatted 16-char activation codes ({@code XXXX-XXXX-XXXX-XXXX -> ****-****-****-****}).
 */
public final class SensitiveLogMasker {

    private static final Pattern BEARER_PATTERN = Pattern.compile(
            "(?i)(Bearer\\s+)[A-Za-z0-9._~+/=-]{8,}");

    private static final Pattern RAW_JWT_PATTERN = Pattern.compile(
            "(?<![A-Za-z0-9_-])eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}(?![A-Za-z0-9_-])");

    private static final Pattern JSON_SECRET_FIELD_PATTERN = Pattern.compile(
            "(?i)(\"(?:password|currentPassword|newPassword|confirmPassword|otp|otpCode|token|accessToken|refreshToken|secret|hmacSecret|apiKey|tokenAuthKey|passphrase|codeHash|fingerprintHash)\"\\s*:\\s*\")([^\"]*)(\")");

    private static final Pattern JSON_NUMERIC_OTP_PATTERN = Pattern.compile(
            "(?i)(\"(?:otp|otpCode)\"\\s*:\\s*)(\\d{4,8})\\b");

    private static final Pattern KV_SECRET_FIELD_PATTERN = Pattern.compile(
            "(?i)\\b(password|currentPassword|newPassword|otp|otpCode|accessToken|refreshToken|jwtSecret|secret|apiKey|passphrase|codeHash)=([^,\\s;\\]&\"']+)");

    private static final Pattern ACTIVATION_CODE_PATTERN = Pattern.compile(
            "\\b[2-9A-HJ-NP-Z]{4}-[2-9A-HJ-NP-Z]{4}-[2-9A-HJ-NP-Z]{4}-[2-9A-HJ-NP-Z]{4}\\b");

    private static final Pattern EGYPTIAN_PHONE_PATTERN = Pattern.compile(
            "(?<!\\d)(?:\\+20|0020|0)(1[0125])(\\d{4})(\\d{4})(?!\\d)");

    private SensitiveLogMasker() {
    }

    public static String mask(String raw) {
        if (raw == null || raw.isEmpty()) {
            return raw;
        }
        String sanitized = BEARER_PATTERN.matcher(raw).replaceAll("$1[REDACTED]");
        sanitized = RAW_JWT_PATTERN.matcher(sanitized).replaceAll("[JWT_REDACTED]");
        sanitized = JSON_SECRET_FIELD_PATTERN.matcher(sanitized).replaceAll("$1[REDACTED]$3");
        sanitized = JSON_NUMERIC_OTP_PATTERN.matcher(sanitized).replaceAll("$1\"[REDACTED]\"");
        sanitized = KV_SECRET_FIELD_PATTERN.matcher(sanitized).replaceAll("$1=[REDACTED]");
        sanitized = ACTIVATION_CODE_PATTERN.matcher(sanitized).replaceAll("****-****-****-****");

        Matcher phoneMatcher = EGYPTIAN_PHONE_PATTERN.matcher(sanitized);
        if (phoneMatcher.find()) {
            StringBuilder sb = new StringBuilder(sanitized.length());
            do {
                String prefix = "0" + phoneMatcher.group(1);
                String tail = phoneMatcher.group(3);
                phoneMatcher.appendReplacement(sb, Matcher.quoteReplacement(prefix + "****" + tail));
            } while (phoneMatcher.find());
            phoneMatcher.appendTail(sb);
            sanitized = sb.toString();
        }
        return sanitized;
    }
}
