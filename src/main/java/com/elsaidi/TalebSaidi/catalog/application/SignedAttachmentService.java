package com.elsaidi.TalebSaidi.catalog.application;

import com.elsaidi.TalebSaidi.catalog.api.AttachmentDownloadTicketView;
import com.elsaidi.TalebSaidi.catalog.domain.LessonAttachment;
import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * Mints and verifies short-lived HMAC-signed download URLs for protected study attachments (MED-008, ص 19, 90-93).
 *
 * <p><strong>Security guarantees:</strong>
 * <ul>
 *   <li>Enforces short TTL window (~5 minutes default).</li>
 *   <li>Keyed HMAC-SHA256 signature binds attachmentId, courseId, lessonId, expiration epoch, and viewerRef.</li>
 *   <li>Rejects expired tokens fail-closed with 403 (ATTACHMENT_LINK_EXPIRED).</li>
 *   <li>Rejects tampered tokens fail-closed with 403 (ATTACHMENT_SIGNATURE_INVALID).</li>
 *   <li>Never exposes raw storage keys or unauthenticated public links.</li>
 * </ul>
 * </p>
 */
@Slf4j
@Service
public class SignedAttachmentService {

    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private final AppProperties appProperties;
    private volatile Clock clock;

    @Autowired
    public SignedAttachmentService(AppProperties appProperties) {
        this(appProperties, Clock.systemUTC());
    }

    public SignedAttachmentService(AppProperties appProperties, Clock clock) {
        this.appProperties = Objects.requireNonNull(appProperties, "appProperties must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    public void setClock(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Mints a short-lived download ticket (~5 min) with HMAC-SHA256 signature.
     */
    public AttachmentDownloadTicketView mintDownloadTicket(
            UUID courseId,
            LessonAttachment attachment,
            String viewerRef) {
        return mintDownloadTicket(courseId, attachment, viewerRef, null);
    }

    /**
     * Mints a short-lived download ticket (~5 min) clamped by an optional {@code maxExpiresAt}
     * (e.g., the student's enrollment expiration timestamp — LRN-004).
     */
    public AttachmentDownloadTicketView mintDownloadTicket(
            UUID courseId,
            LessonAttachment attachment,
            String viewerRef,
            Instant maxExpiresAt) {
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(attachment, "attachment must not be null");

        String effectiveViewer = (viewerRef != null && !viewerRef.isBlank()) ? viewerRef.trim() : "guest";
        Instant now = clock.instant();
        long expirationMinutes = Math.max(1, appProperties.getAttachment().getSignedUrlExpirationMinutes());
        Instant expiresAt = now.plus(Duration.ofMinutes(expirationMinutes));
        if (maxExpiresAt != null && maxExpiresAt.isBefore(expiresAt)) {
            if (!maxExpiresAt.isAfter(now)) {
                throw new BusinessException(ErrorCode.ENROLLMENT_REQUIRED, "Course enrollment has expired");
            }
            expiresAt = maxExpiresAt;
        }
        long ttlSeconds = Math.max(1L, Duration.between(now, expiresAt).getSeconds());

        String token = computeHmac(
                attachment.getId(),
                courseId,
                attachment.getLessonId(),
                expiresAt.getEpochSecond(),
                effectiveViewer
        );

        String downloadUrl = String.format(
                Locale.ROOT,
                "/api/v1/courses/%s/lessons/%s/attachments/%s/download?expires=%d&viewer=%s&token=%s",
                courseId,
                attachment.getLessonId(),
                attachment.getId(),
                expiresAt.getEpochSecond(),
                effectiveViewer,
                token
        );

        return new AttachmentDownloadTicketView(
                attachment.getId(),
                attachment.getLessonId(),
                courseId,
                attachment.getFileName(),
                attachment.getContentType(),
                attachment.getSizeBytes(),
                downloadUrl,
                expiresAt,
                ttlSeconds
        );
    }

    public long getConfiguredExpirationMinutes() {
        return Math.max(1, appProperties.getAttachment().getSignedUrlExpirationMinutes());
    }

    /**
     * Validates download token expiration and HMAC signature.
     * Throws {@link BusinessException} with appropriate error code if invalid or expired.
     */
    public void verifyDownloadToken(
            UUID courseId,
            UUID lessonId,
            UUID attachmentId,
            long expiresAtEpoch,
            String viewerRef,
            String token) {
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(lessonId, "lessonId must not be null");
        Objects.requireNonNull(attachmentId, "attachmentId must not be null");

        if (token == null || token.isBlank()) {
            throw new BusinessException(ErrorCode.ATTACHMENT_SIGNATURE_INVALID, "Missing attachment download token");
        }

        Instant expirationInstant = Instant.ofEpochSecond(expiresAtEpoch);
        if (expirationInstant.isBefore(clock.instant())) {
            throw new BusinessException(
                    ErrorCode.ATTACHMENT_LINK_EXPIRED,
                    "Attachment download link has expired. Please request a new download link"
            );
        }

        String effectiveViewer = (viewerRef != null && !viewerRef.isBlank()) ? viewerRef.trim() : "guest";
        String expectedHmac = computeHmac(attachmentId, courseId, lessonId, expiresAtEpoch, effectiveViewer);

        if (!MessageDigest.isEqual(
                expectedHmac.getBytes(StandardCharsets.UTF_8),
                token.trim().getBytes(StandardCharsets.UTF_8))) {
            throw new BusinessException(
                    ErrorCode.ATTACHMENT_SIGNATURE_INVALID,
                    "Attachment download link signature is invalid or tampered"
            );
        }
    }

    private String computeHmac(
            UUID attachmentId,
            UUID courseId,
            UUID lessonId,
            long expiresAtEpoch,
            String viewerRef) {
        String secret = appProperties.getAttachment().getHmacSecret();
        String payload = attachmentId + "|" + courseId + "|" + lessonId + "|" + expiresAtEpoch + "|" + viewerRef;

        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
            byte[] digest = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception ex) {
            log.error("Failed to compute attachment HMAC signature", ex);
            throw new IllegalStateException("Attachment signature generation failed", ex);
        }
    }
}
