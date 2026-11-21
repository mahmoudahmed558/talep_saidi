package com.elsaidi.TalebSaidi.enrollment.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Cryptographic activation code generator providing 80 bits of CSPRNG entropy per code (ENR-002, BR-05).
 *
 * <p>Uses a 32-character ambiguity-free Base32 alphabet ({@code 23456789ABCDEFGHJKLMNPQRSTUVWXYZ},
 * excluding {@code 0/O/1/I}) formatted as {@code XXXX-XXXX-XXXX-XXXX} (16 chars = 5 bits * 16 = 80 bits of entropy,
 * i.e. 32^16 ≈ 1.2 × 10^24 possible codes), making brute-force guessing computationally infeasible while remaining
 * easy to read and type from printed cards on mobile devices.</p>
 */
public final class ActivationCodeGenerator {

    public static final String ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    public static final int CODE_LENGTH = 16;
    public static final int GROUP_SIZE = 4;
    public static final int MIN_QUANTITY = 1;
    public static final int MAX_QUANTITY = 10_000;

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private ActivationCodeGenerator() {
    }

    /**
     * Generates a single formatted activation code ({@code XXXX-XXXX-XXXX-XXXX}) with 80 bits of entropy.
     */
    public static String generateSingle() {
        return generateSingle(SECURE_RANDOM);
    }

    static String generateSingle(SecureRandom random) {
        char[] raw = new char[CODE_LENGTH];
        for (int i = 0; i < CODE_LENGTH; i++) {
            raw[i] = ALPHABET.charAt(random.nextInt(ALPHABET.length()));
        }
        return formatCanonical(new String(raw));
    }

    /**
     * Generates {@code quantity} strictly unique formatted activation codes.
     */
    public static List<String> generateBatch(int quantity) {
        if (quantity < MIN_QUANTITY || quantity > MAX_QUANTITY) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "Batch quantity must be between " + MIN_QUANTITY + " and " + MAX_QUANTITY);
        }
        Set<String> uniqueCodes = new LinkedHashSet<>(quantity);
        while (uniqueCodes.size() < quantity) {
            uniqueCodes.add(generateSingle(SECURE_RANDOM));
        }
        return new ArrayList<>(uniqueCodes);
    }

    /**
     * Normalizes a student-typed or formatted activation code by stripping whitespace/hyphens,
     * converting Arabic-Indic numerals to ASCII digits, and uppercasing.
     */
    public static String normalize(String rawCode) {
        if (rawCode == null || rawCode.isBlank()) {
            throw new BusinessException(ErrorCode.ACTIVATION_CODE_INVALID, "Activation code must not be blank");
        }
        StringBuilder sb = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < rawCode.length(); i++) {
            char ch = rawCode.charAt(i);
            if (Character.isWhitespace(ch) || ch == '-' || ch == '_' || ch == '\u2013' || ch == '\u2014') {
                continue;
            }
            if (ch >= '\u0660' && ch <= '\u0669') {
                ch = (char) ('0' + (ch - '\u0660'));
            } else if (ch >= '\u06F0' && ch <= '\u06F9') {
                ch = (char) ('0' + (ch - '\u06F0'));
            }
            sb.append(Character.toUpperCase(ch));
        }
        String canonical = sb.toString().toUpperCase(Locale.ROOT);
        if (canonical.length() != CODE_LENGTH) {
            throw new BusinessException(ErrorCode.ACTIVATION_CODE_INVALID, "Activation code format is invalid");
        }
        for (int i = 0; i < canonical.length(); i++) {
            if (ALPHABET.indexOf(canonical.charAt(i)) < 0) {
                throw new BusinessException(ErrorCode.ACTIVATION_CODE_INVALID, "Activation code contains unsupported characters");
            }
        }
        return canonical;
    }

    public static String formatCanonical(String canonical16) {
        if (canonical16 == null || canonical16.length() != CODE_LENGTH) {
            throw new IllegalArgumentException("canonical code must have length " + CODE_LENGTH);
        }
        return canonical16.substring(0, 4) + "-"
                + canonical16.substring(4, 8) + "-"
                + canonical16.substring(8, 12) + "-"
                + canonical16.substring(12, 16);
    }
}
