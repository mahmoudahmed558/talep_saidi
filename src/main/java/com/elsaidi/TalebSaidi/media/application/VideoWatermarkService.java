package com.elsaidi.TalebSaidi.media.application;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.StudentWatermarkProfile;
import com.elsaidi.TalebSaidi.common.security.StudentWatermarkProfileProvider;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Generates and cryptographically signs dynamic viewer watermarks for in-player rendering (MED-007, ص 69-73, 88-89).
 *
 * <p><strong>Features & Security Constraints:</strong>
 * <ul>
 *   <li>Dynamically binds student full name and masked phone number (e.g. {@code 010****5678}) from verified profile.</li>
 *   <li>Configures periodic movement interval (default 25s, between 20-30s per specification).</li>
 *   <li>Signs watermark payload with keyed HMAC-SHA256 to ensure player payload integrity.</li>
 *   <li>Documents explicitly that watermark is for visual deterrence & forensic attribution, not hard DRM.</li>
 * </ul>
 * </p>
 */
@Slf4j
@Service
public class VideoWatermarkService {

    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private final StudentWatermarkProfileProvider profileProvider;
    private final AppProperties appProperties;
    private volatile Clock clock;

    @Autowired
    public VideoWatermarkService(
            StudentWatermarkProfileProvider profileProvider,
            AppProperties appProperties) {
        this(profileProvider, appProperties, Clock.systemUTC());
    }

    public VideoWatermarkService(
            StudentWatermarkProfileProvider profileProvider,
            AppProperties appProperties,
            Clock clock) {
        this.profileProvider = Objects.requireNonNull(profileProvider, "profileProvider must not be null");
        this.appProperties = Objects.requireNonNull(appProperties, "appProperties must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    public void setClock(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Mints a tamper-proof dynamic watermark view for the given authenticated student or guest.
     */
    public VideoWatermarkView generateWatermark(AuthenticatedUser callerOrNull) {
        Instant now = clock.instant();
        int intervalSeconds = Math.max(20, Math.min(30, appProperties.getVideo().getWatermarkIntervalSeconds()));

        String studentName;
        String maskedPhone;
        String viewerRef;
        UUID sessionId;

        if (callerOrNull != null) {
            viewerRef = callerOrNull.userId().toString();
            sessionId = callerOrNull.sessionId();

            Optional<StudentWatermarkProfile> profileOpt = profileProvider.findWatermarkProfile(callerOrNull.userId());
            if (profileOpt.isPresent()) {
                StudentWatermarkProfile profile = profileOpt.get();
                studentName = profile.fullName();
                maskedPhone = profile.maskedPhone();
            } else {
                studentName = "طالب مسجل";
                maskedPhone = "***";
            }
        } else {
            studentName = "زائر";
            maskedPhone = "***";
            viewerRef = "guest";
            sessionId = null;
        }

        String displayText = studentName + " - " + maskedPhone;
        String signature = computeSignature(viewerRef, studentName, maskedPhone, sessionId, now.getEpochSecond());

        return new VideoWatermarkView(
                displayText,
                studentName,
                maskedPhone,
                viewerRef,
                sessionId,
                now,
                intervalSeconds,
                signature,
                VideoWatermarkView.DEFAULT_NOTICE
        );
    }

    /**
     * Verifies the HMAC-SHA256 signature of a watermark view to ensure it has not been tampered with.
     */
    public boolean verifyWatermarkSignature(VideoWatermarkView view) {
        if (view == null || view.signature() == null || view.serverTimestamp() == null) {
            return false;
        }
        String expectedSig = computeSignature(
                view.viewerRef(),
                view.studentName(),
                view.maskedPhone(),
                view.sessionId(),
                view.serverTimestamp().getEpochSecond()
        );
        return MessageDigest.isEqual(
                expectedSig.getBytes(StandardCharsets.UTF_8),
                view.signature().getBytes(StandardCharsets.UTF_8)
        );
    }

    private String computeSignature(
            String viewerRef,
            String studentName,
            String maskedPhone,
            UUID sessionId,
            long epochSeconds) {
        String secret = appProperties.getVideo().getWatermarkHmacSecret();
        String payload = (viewerRef != null ? viewerRef : "") + "|"
                + (studentName != null ? studentName : "") + "|"
                + (maskedPhone != null ? maskedPhone : "") + "|"
                + (sessionId != null ? sessionId.toString() : "") + "|"
                + epochSeconds;

        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
            byte[] hmacBytes = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hmacBytes);
        } catch (Exception ex) {
            log.error("Failed to compute watermark HMAC signature", ex);
            throw new IllegalStateException("Watermark signature generation failed", ex);
        }
    }
}
