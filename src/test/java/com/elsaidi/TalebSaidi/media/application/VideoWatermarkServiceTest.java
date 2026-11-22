package com.elsaidi.TalebSaidi.media.application;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import com.elsaidi.TalebSaidi.common.security.StudentWatermarkProfile;
import com.elsaidi.TalebSaidi.common.security.StudentWatermarkProfileProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("MED-007: Dynamic Viewing Watermark & Cryptographic Signature Tests")
class VideoWatermarkServiceTest {

    @Mock
    private StudentWatermarkProfileProvider profileProvider;

    private AppProperties appProperties;
    private Clock fixedClock;
    private VideoWatermarkService watermarkService;

    private UUID userId;
    private UUID sessionId;
    private AuthenticatedUser studentUser;

    @BeforeEach
    void setUp() {
        appProperties = new AppProperties();
        appProperties.getVideo().setWatermarkIntervalSeconds(25);
        appProperties.getVideo().setWatermarkHmacSecret("test_watermark_secret_key_12345");

        fixedClock = Clock.fixed(Instant.parse("2026-11-22T02:00:00Z"), ZoneOffset.UTC);
        watermarkService = new VideoWatermarkService(profileProvider, appProperties, fixedClock);

        userId = UUID.randomUUID();
        sessionId = UUID.randomUUID();
        studentUser = new AuthenticatedUser(userId, "STUDENT", sessionId);
    }

    @Test
    @DisplayName("Generates dynamic watermark with student name and masked phone (010****5678)")
    void generatesDynamicWatermarkWithStudentIdentity() {
        when(profileProvider.findWatermarkProfile(userId))
                .thenReturn(Optional.of(new StudentWatermarkProfile(userId, "أحمد محمود الصعيدي", "010****5678")));

        VideoWatermarkView watermark = watermarkService.generateWatermark(studentUser);

        assertThat(watermark.displayText()).isEqualTo("أحمد محمود الصعيدي - 010****5678");
        assertThat(watermark.studentName()).isEqualTo("أحمد محمود الصعيدي");
        assertThat(watermark.maskedPhone()).isEqualTo("010****5678");
        assertThat(watermark.viewerRef()).isEqualTo(userId.toString());
        assertThat(watermark.sessionId()).isEqualTo(sessionId);
        assertThat(watermark.serverTimestamp()).isEqualTo(fixedClock.instant());
        assertThat(watermark.intervalSeconds()).isEqualTo(25);
        assertThat(watermark.signature()).isNotBlank();
        assertThat(watermark.deterrenceNotice()).contains("Visual deterrence");

        // Verify cryptographic integrity
        assertThat(watermarkService.verifyWatermarkSignature(watermark)).isTrue();
    }

    @Test
    @DisplayName("Generates safe guest watermark for unauthenticated visitors (Free preview)")
    void generatesSafeGuestWatermarkForUnauthenticatedVisitor() {
        VideoWatermarkView watermark = watermarkService.generateWatermark(null);

        assertThat(watermark.displayText()).isEqualTo("زائر - ***");
        assertThat(watermark.studentName()).isEqualTo("زائر");
        assertThat(watermark.maskedPhone()).isEqualTo("***");
        assertThat(watermark.viewerRef()).isEqualTo("guest");
        assertThat(watermark.sessionId()).isNull();
        assertThat(watermark.intervalSeconds()).isEqualTo(25);
        assertThat(watermarkService.verifyWatermarkSignature(watermark)).isTrue();
    }

    @Test
    @DisplayName("Tampered watermark attributes fail HMAC verification")
    void tamperedWatermarkFailsVerification() {
        when(profileProvider.findWatermarkProfile(userId))
                .thenReturn(Optional.of(new StudentWatermarkProfile(userId, "أحمد الصعيدي", "010****1234")));

        VideoWatermarkView original = watermarkService.generateWatermark(studentUser);
        assertThat(watermarkService.verifyWatermarkSignature(original)).isTrue();

        // Tamper student name
        VideoWatermarkView tamperedName = new VideoWatermarkView(
                "طالب آخر - 010****1234",
                "طالب آخر",
                original.maskedPhone(),
                original.viewerRef(),
                original.sessionId(),
                original.serverTimestamp(),
                original.intervalSeconds(),
                original.signature(),
                original.deterrenceNotice()
        );
        assertThat(watermarkService.verifyWatermarkSignature(tamperedName)).isFalse();

        // Tamper timestamp
        VideoWatermarkView tamperedTimestamp = new VideoWatermarkView(
                original.displayText(),
                original.studentName(),
                original.maskedPhone(),
                original.viewerRef(),
                original.sessionId(),
                original.serverTimestamp().plusSeconds(60),
                original.intervalSeconds(),
                original.signature(),
                original.deterrenceNotice()
        );
        assertThat(watermarkService.verifyWatermarkSignature(tamperedTimestamp)).isFalse();
    }

    @Test
    @DisplayName("Watermark movement interval is constrained within 20 to 30 seconds")
    void watermarkIntervalIsConstrainedWithinBounds() {
        appProperties.getVideo().setWatermarkIntervalSeconds(10); // Too low
        VideoWatermarkView low = watermarkService.generateWatermark(null);
        assertThat(low.intervalSeconds()).isEqualTo(20);

        appProperties.getVideo().setWatermarkIntervalSeconds(90); // Too high
        VideoWatermarkView high = watermarkService.generateWatermark(null);
        assertThat(high.intervalSeconds()).isEqualTo(30);
    }
}
