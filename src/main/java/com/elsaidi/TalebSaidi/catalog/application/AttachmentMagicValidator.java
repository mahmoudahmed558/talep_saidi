package com.elsaidi.TalebSaidi.catalog.application;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Validates file signatures (magic bytes) against declared MIME content types to detect
 * and block MIME spoofing and executable disguise attacks on lesson attachments (MED-008, ص 19, 90-93).
 */
@Component
public class AttachmentMagicValidator {

    private static final byte[] PDF_MAGIC = new byte[]{0x25, 0x50, 0x44, 0x46, 0x2D}; // %PDF-
    private static final byte[] PNG_MAGIC = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
    private static final byte[] JPEG_MAGIC = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] ZIP_MAGIC = new byte[]{0x50, 0x4B, 0x03, 0x04}; // PK.. for DOCX/PPTX
    private static final byte[] RIFF_MAGIC = new byte[]{0x52, 0x49, 0x46, 0x46}; // RIFF for WEBP
    private static final byte[] WEBP_MAGIC = new byte[]{0x57, 0x45, 0x42, 0x50}; // WEBP

    /**
     * Verifies that the given data bytes match the declared contentType signature.
     * Throws {@link BusinessException} with {@link ErrorCode#ATTACHMENT_MIME_SPOOFED} if spoofed.
     */
    public void validateMagicBytes(byte[] data, String contentType) {
        if (data == null || data.length == 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Attachment file data must not be empty");
        }
        if (contentType == null || contentType.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Attachment contentType must not be blank");
        }

        String normalized = contentType.trim().toLowerCase(Locale.ROOT);
        boolean valid;

        switch (normalized) {
            case "application/pdf" -> valid = matchesPrefix(data, PDF_MAGIC);
            case "image/png" -> valid = matchesPrefix(data, PNG_MAGIC);
            case "image/jpeg" -> valid = matchesPrefix(data, JPEG_MAGIC);
            case "image/webp" -> valid = matchesWebp(data);
            case "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                 "application/vnd.openxmlformats-officedocument.presentationml.presentation" ->
                    valid = matchesPrefix(data, ZIP_MAGIC);
            case "text/plain" -> valid = matchesPlainText(data);
            default -> throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "Unsupported attachment contentType for magic byte verification: " + normalized
            );
        }

        if (!valid) {
            throw new BusinessException(
                    ErrorCode.ATTACHMENT_MIME_SPOOFED,
                    "File contents do not match declared MIME type '" + normalized + "'. Magic byte validation failed."
            );
        }
    }

    private boolean matchesPrefix(byte[] data, byte[] magic) {
        if (data.length < magic.length) {
            return false;
        }
        for (int i = 0; i < magic.length; i++) {
            if (data[i] != magic[i]) {
                return false;
            }
        }
        return true;
    }

    private boolean matchesWebp(byte[] data) {
        if (data.length < 12) {
            return false;
        }
        if (!matchesPrefix(data, RIFF_MAGIC)) {
            return false;
        }
        for (int i = 0; i < WEBP_MAGIC.length; i++) {
            if (data[8 + i] != WEBP_MAGIC[i]) {
                return false;
            }
        }
        return true;
    }

    private boolean matchesPlainText(byte[] data) {
        // Plain text must not contain binary null bytes in the inspection sample (first 512 bytes)
        int limit = Math.min(data.length, 512);
        for (int i = 0; i < limit; i++) {
            if (data[i] == 0x00) {
                return false; // Null byte indicates binary executable
            }
        }
        return true;
    }

    /**
     * Generates a valid minimal sample byte array matching the specified content type for tests.
     */
    public static byte[] createValidSample(String contentType) {
        String normalized = contentType.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "application/pdf" -> "%PDF-1.7\n%Minimal valid PDF sample for testing\n%%EOF".getBytes(StandardCharsets.US_ASCII);
            case "image/png" -> new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};
            case "image/jpeg" -> new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0x10, 0x4A, 0x46};
            case "image/webp" -> new byte[]{0x52, 0x49, 0x46, 0x46, 0x20, 0, 0, 0, 0x57, 0x45, 0x42, 0x50, 0x56, 0x50, 0x38};
            case "text/plain" -> "Valid plain text content for testing attachments.".getBytes(StandardCharsets.UTF_8);
            default -> new byte[]{0x50, 0x4B, 0x03, 0x04, 0x14, 0, 0, 0}; // ZIP header
        };
    }
}
