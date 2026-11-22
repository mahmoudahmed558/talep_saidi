package com.elsaidi.TalebSaidi.catalog.application;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("MED-008: Attachment Magic Bytes & MIME Spoofing Detection Tests")
class AttachmentMagicValidatorTest {

    private AttachmentMagicValidator validator;

    @BeforeEach
    void setUp() {
        validator = new AttachmentMagicValidator();
    }

    @Test
    @DisplayName("Valid PDF with %PDF- header passes magic byte verification")
    void validPdfPasses() {
        byte[] pdfBytes = "%PDF-1.4\n1 0 obj\n<<>>\nendobj\ntrailer\n<<>>\n%%EOF".getBytes(StandardCharsets.US_ASCII);
        assertThatCode(() -> validator.validateMagicBytes(pdfBytes, "application/pdf"))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Valid PNG, JPEG, WEBP, and Plain Text pass magic byte verification")
    void validOtherFormatsPass() {
        byte[] pngBytes = AttachmentMagicValidator.createValidSample("image/png");
        assertThatCode(() -> validator.validateMagicBytes(pngBytes, "image/png"))
                .doesNotThrowAnyException();

        byte[] jpegBytes = AttachmentMagicValidator.createValidSample("image/jpeg");
        assertThatCode(() -> validator.validateMagicBytes(jpegBytes, "image/jpeg"))
                .doesNotThrowAnyException();

        byte[] webpBytes = AttachmentMagicValidator.createValidSample("image/webp");
        assertThatCode(() -> validator.validateMagicBytes(webpBytes, "image/webp"))
                .doesNotThrowAnyException();

        byte[] textBytes = AttachmentMagicValidator.createValidSample("text/plain");
        assertThatCode(() -> validator.validateMagicBytes(textBytes, "text/plain"))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("MIME spoofing: Executable (.exe) disguised as PDF is blocked with ATTACHMENT_MIME_SPOOFED")
    void executableDisguisedAsPdfIsBlocked() {
        // Windows PE executable header: MZ (0x4D, 0x5A)
        byte[] exeDisguisedAsPdf = new byte[]{0x4D, 0x5A, (byte) 0x90, 0x00, 0x03, 0x00, 0x00, 0x00};

        assertThatThrownBy(() -> validator.validateMagicBytes(exeDisguisedAsPdf, "application/pdf"))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.ATTACHMENT_MIME_SPOOFED);
    }

    @Test
    @DisplayName("MIME spoofing: HTML script disguised as PDF is blocked")
    void htmlDisguisedAsPdfIsBlocked() {
        byte[] htmlDisguisedAsPdf = "<script>alert('xss')</script>".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> validator.validateMagicBytes(htmlDisguisedAsPdf, "application/pdf"))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.ATTACHMENT_MIME_SPOOFED);
    }

    @Test
    @DisplayName("MIME spoofing: Binary with null bytes disguised as text/plain is blocked")
    void binaryWithNullBytesDisguisedAsTextIsBlocked() {
        byte[] binaryData = new byte[]{0x61, 0x62, 0x00, 0x63, 0x64}; // contains null byte

        assertThatThrownBy(() -> validator.validateMagicBytes(binaryData, "text/plain"))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.ATTACHMENT_MIME_SPOOFED);
    }
}
