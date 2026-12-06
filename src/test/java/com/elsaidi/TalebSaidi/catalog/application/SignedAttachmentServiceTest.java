package com.elsaidi.TalebSaidi.catalog.application;

import com.elsaidi.TalebSaidi.catalog.api.AttachmentDownloadTicketView;
import com.elsaidi.TalebSaidi.catalog.domain.LessonAttachment;
import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("MED-008: Signed Temporary Attachment Download URL Tests")
class SignedAttachmentServiceTest {

    private AppProperties appProperties;
    private Clock fixedClock;
    private SignedAttachmentService service;

    private UUID courseId;
    private UUID lessonId;
    private UUID attachmentId;
    private LessonAttachment attachment;

    @BeforeEach
    void setUp() {
        appProperties = new AppProperties();
        appProperties.getAttachment().setSignedUrlExpirationMinutes(5);
        appProperties.getAttachment().setHmacSecret("test_attachment_hmac_secret_998877");

        fixedClock = Clock.fixed(Instant.parse("2026-11-22T02:00:00Z"), ZoneOffset.UTC);
        service = new SignedAttachmentService(appProperties, fixedClock);

        courseId = UUID.randomUUID();
        lessonId = UUID.randomUUID();
        attachmentId = UUID.randomUUID();

        attachment = LessonAttachment.create(
                lessonId,
                "attachments/unit1/notes.pdf",
                "notes.pdf",
                "application/pdf",
                1024L
        );
        ReflectionTestUtils.setField(attachment, "id", attachmentId);
    }

    @Test
    @DisplayName("Mints signed download ticket with ~5 min TTL and valid HMAC token")
    void mintsSignedDownloadTicketWithFiveMinTtl() {
        String viewerRef = UUID.randomUUID().toString();
        AttachmentDownloadTicketView ticket = service.mintDownloadTicket(courseId, attachment, viewerRef);

        assertThat(ticket.attachmentId()).isEqualTo(attachmentId);
        assertThat(ticket.lessonId()).isEqualTo(lessonId);
        assertThat(ticket.courseId()).isEqualTo(courseId);
        assertThat(ticket.fileName()).isEqualTo("notes.pdf");
        assertThat(ticket.contentType()).isEqualTo("application/pdf");
        assertThat(ticket.expiresAt()).isEqualTo(fixedClock.instant().plus(Duration.ofMinutes(5)));
        assertThat(ticket.ttlSeconds()).isEqualTo(300L);
        assertThat(ticket.downloadUrl()).contains("/attachments/" + attachmentId + "/download");
        assertThat(ticket.downloadUrl()).contains("token=");

        // Extract token and verify
        String token = extractQueryParam(ticket.downloadUrl(), "token");
        long expires = Long.parseLong(extractQueryParam(ticket.downloadUrl(), "expires"));

        assertThatCode(() -> service.verifyDownloadToken(courseId, lessonId, attachmentId, expires, viewerRef, token))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Expired token (> 5 min) is rejected with 403 ATTACHMENT_LINK_EXPIRED")
    void expiredTokenIsRejected() {
        String viewerRef = "guest";
        AttachmentDownloadTicketView ticket = service.mintDownloadTicket(courseId, attachment, viewerRef);

        String token = extractQueryParam(ticket.downloadUrl(), "token");
        long expires = Long.parseLong(extractQueryParam(ticket.downloadUrl(), "expires"));

        // Advance clock past expiration (e.g. 6 minutes later)
        Clock futureClock = Clock.fixed(fixedClock.instant().plus(Duration.ofMinutes(6)), ZoneOffset.UTC);
        service.setClock(futureClock);

        assertThatThrownBy(() -> service.verifyDownloadToken(courseId, lessonId, attachmentId, expires, viewerRef, token))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.ATTACHMENT_LINK_EXPIRED);
    }

    @Test
    @DisplayName("Tampered token or mismatched viewer/course is rejected with 403 ATTACHMENT_SIGNATURE_INVALID")
    void tamperedTokenIsRejected() {
        String viewerRef = UUID.randomUUID().toString();
        AttachmentDownloadTicketView ticket = service.mintDownloadTicket(courseId, attachment, viewerRef);

        String token = extractQueryParam(ticket.downloadUrl(), "token");
        long expires = Long.parseLong(extractQueryParam(ticket.downloadUrl(), "expires"));

        // Tampered token string
        assertThatThrownBy(() -> service.verifyDownloadToken(courseId, lessonId, attachmentId, expires, viewerRef, token + "bad"))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.ATTACHMENT_SIGNATURE_INVALID);

        // Different viewer
        assertThatThrownBy(() -> service.verifyDownloadToken(courseId, lessonId, attachmentId, expires, "another_viewer", token))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.ATTACHMENT_SIGNATURE_INVALID);

        // Different courseId
        assertThatThrownBy(() -> service.verifyDownloadToken(UUID.randomUUID(), lessonId, attachmentId, expires, viewerRef, token))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.ATTACHMENT_SIGNATURE_INVALID);
    }

    @Test
    @DisplayName("DEF-004 Regression: Mints strict ASCII epoch digits in downloadUrl even under Arabic JVM default locale (ar-SA)")
    void mintsStrictAsciiEpochDigitsEvenUnderArabicDefaultJvmLocale() {
        Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-SA"));
            String viewerRef = UUID.randomUUID().toString();
            AttachmentDownloadTicketView ticket = service.mintDownloadTicket(courseId, attachment, viewerRef);

            assertThat(ticket.downloadUrl()).matches("^[\\x20-\\x7E]+$");
            String expiresStr = extractQueryParam(ticket.downloadUrl(), "expires");
            assertThat(expiresStr).matches("^[0-9]+$");

            long expires = Long.parseLong(expiresStr);
            String token = extractQueryParam(ticket.downloadUrl(), "token");
            assertThatCode(() -> service.verifyDownloadToken(courseId, lessonId, attachmentId, expires, viewerRef, token))
                    .doesNotThrowAnyException();
        } finally {
            Locale.setDefault(previous);
        }
    }

    private String extractQueryParam(String url, String param) {
        String[] parts = url.split("\\?");
        if (parts.length < 2) return "";
        for (String pair : parts[1].split("&")) {
            String[] kv = pair.split("=");
            if (kv[0].equals(param) && kv.length > 1) {
                return kv[1];
            }
        }
        return "";
    }
}
