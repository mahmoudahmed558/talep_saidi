package com.elsaidi.TalebSaidi.common.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.validation.annotation.Validated;

import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@Validated
@Configuration
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private ApiProperties api = new ApiProperties();
    private CorsProperties cors = new CorsProperties();
    private SecurityProperties security = new SecurityProperties();
    private OtpProperties otp = new OtpProperties();
    private VideoProperties video = new VideoProperties();
    private MediaProperties media = new MediaProperties();
    private EnrollmentProperties enrollment = new EnrollmentProperties();
    private AttachmentProperties attachment = new AttachmentProperties();
    private RateLimitProperties rateLimit = new RateLimitProperties();
    private AssessmentProperties assessment = new AssessmentProperties();
    private QuestionImportProperties questionImport = new QuestionImportProperties();
    private FlywayProperties flyway = new FlywayProperties();
    private ObservabilityProperties observability = new ObservabilityProperties();

    @Getter
    @Setter
    public static class ApiProperties {
        @NotBlank
        private String version = "v1";

        @NotBlank
        private String basePath = "/api/v1";
    }

    @Getter
    @Setter
    public static class CorsProperties {
        @NotEmpty
        private List<String> allowedOrigins = List.of("http://localhost:5173");

        @NotEmpty
        private List<String> allowedMethods = List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS");

        private long maxAge = 3600;
    }

    @Getter
    @Setter
    public static class SecurityProperties {
        private JwtProperties jwt = new JwtProperties();
        private PasswordProperties password = new PasswordProperties();
        private LoginProperties login = new LoginProperties();
        private DeviceProperties device = new DeviceProperties();
    }

    @Getter
    @Setter
    public static class DeviceProperties {
        private int maxStudentDevices = 1;
        private boolean enforceDeviceLimitForStudentsOnly = true;
        private boolean revokeDevicesOnPasswordReset = false;
        private String fingerprintPepper = "taleb_saidi_device_fp_pepper_2026_v1";
    }

    @Getter
    @Setter
    public static class PasswordProperties {
        private int bcryptStrength = 12;
        private int minLength = 8;
        private int maxLength = 72;
    }

    @Getter
    @Setter
    public static class LoginProperties {
        private int maxFailedAttempts = 5;
        private int lockDurationMinutes = 15;
    }

    @Getter
    @Setter
    public static class JwtProperties {
        @NotBlank
        private String secret;

        private String issuer = "taleb-saidi";
        private String audience = "taleb-saidi-api";
        private long accessTokenExpirationMinutes = 15;
        private long refreshTokenExpirationDays = 7;
        private RefreshCookieProperties refreshCookie = new RefreshCookieProperties();
    }

    @Getter
    @Setter
    public static class RefreshCookieProperties {
        private String name = "refresh_token";
        private boolean secure = true;
        private String sameSite = "Strict";
        private String path = "/api/v1/auth";
    }

    @Getter
    @Setter
    public static class OtpProperties {
        @NotBlank
        private String provider = "mock";

        private int length = 6;
        private int expirationMinutes = 5;
        private int maxAttempts = 5;
        private int resendCooldownSeconds = 60;

        @NotBlank
        private String hmacSecret = "taleb_saidi_otp_hmac_secret_2026_v1";

        private SmsProperties sms = new SmsProperties();

        @Getter
        @Setter
        public static class SmsProperties {
            private String endpointUrl = "https://api.sms-gateway.example.com/v1/messages";
            private String apiKey = "sandbox-api-key";
            private String senderId = "TalebSaidi";
            private int connectTimeoutMs = 3000;
            private int readTimeoutMs = 5000;
            private int maxRetries = 2;
            private int retryBackoffMs = 200;
        }
    }

    @Getter
    @Setter
    public static class VideoProperties {
        @NotBlank
        private String provider = "mock";

        private long signedUrlExpirationMinutes = 180;
        private long signedUrlMinMinutes = 30;
        private long signedUrlMaxMinutes = 360;
        private long uploadTicketExpirationMinutes = 60;
        private String defaultAllowedCountries = "EG";
        private long staleCheckIntervalMs = 1800000;
        private long staleCutoffMinutes = 30;
        private int watermarkIntervalSeconds = 25;
        private String watermarkHmacSecret = "taleb_saidi_watermark_hmac_secret_2026_v1";
        private String localBaseUrl = "http://localhost:8080";
        private String mockBaseUrl = "https://localhost:8443/api/v1/media/mock";
        private String localStoragePath = "./data/videos";
        private long localMaxSizeBytes = 1_073_741_824L;
        @NotBlank
        private String localHmacSecret = "taleb_saidi_local_video_hmac_secret_2026_v1";
        private BunnyProperties bunny = new BunnyProperties();

        @Getter
        @Setter
        public static class BunnyProperties {
            private String apiBaseUrl = "https://video.bunnycdn.com";
            private String tusUploadUrl = "https://video.bunnycdn.com/tusupload";
            private String cdnHostname = "";
            private String libraryId = "";
            private String apiKey = "";
            private String readOnlyApiKey = "";
            private String tokenAuthKey = "";
            private String archiveCollectionId = "";
            private int connectTimeoutMs = 5000;
            private int readTimeoutMs = 10000;
            private int maxRetries = 2;
            private int retryBackoffMs = 250;

            @Override
            public String toString() {
                return "BunnyProperties{"
                        + "apiBaseUrl='" + apiBaseUrl + '\''
                        + ", tusUploadUrl='" + tusUploadUrl + '\''
                        + ", cdnHostname='" + cdnHostname + '\''
                        + ", libraryId='" + libraryId + '\''
                        + ", apiKey='[REDACTED]'"
                        + ", readOnlyApiKey='[REDACTED]'"
                        + ", tokenAuthKey='[REDACTED]'"
                        + ", archiveCollectionId='" + archiveCollectionId + '\''
                        + ", connectTimeoutMs=" + connectTimeoutMs
                        + ", readTimeoutMs=" + readTimeoutMs
                        + ", maxRetries=" + maxRetries
                        + ", retryBackoffMs=" + retryBackoffMs
                        + '}';
            }
        }
    }

    @Getter
    @Setter
    public static class MediaProperties {
        private String storagePath = "./data/media";
        private long maxImageSizeBytes = 5_242_880L; // 5 MB
        private int maxImageDimension = 4096;
        private long restrictedImageTtlMinutes = 30;
        @NotBlank
        private String hmacSecret = "taleb_saidi_media_image_hmac_secret_2026_v1";

        @Override
        public String toString() {
            return "MediaProperties{"
                    + "storagePath='" + storagePath + '\''
                    + ", maxImageSizeBytes=" + maxImageSizeBytes
                    + ", maxImageDimension=" + maxImageDimension
                    + ", restrictedImageTtlMinutes=" + restrictedImageTtlMinutes
                    + ", hmacSecret='[REDACTED]'"
                    + '}';
        }
    }

    @Getter
    @Setter
    public static class EnrollmentProperties {
        @NotBlank
        private String activationCodeHmacSecret = "taleb_saidi_activation_code_hmac_secret_2026_v1";

        private int maxBatchQuantity = 10000;

        @NotBlank
        private String exportEncryptionSecret = "taleb_saidi_activation_export_aes_secret_2026_v1";

        private long exportTempTtlMinutes = 15;

        private String exportTempStoragePath = "./data/temp-code-exports";

        @Override
        public String toString() {
            return "EnrollmentProperties{"
                    + "activationCodeHmacSecret='[REDACTED]'"
                    + ", maxBatchQuantity=" + maxBatchQuantity
                    + ", exportEncryptionSecret='[REDACTED]'"
                    + ", exportTempTtlMinutes=" + exportTempTtlMinutes
                    + ", exportTempStoragePath='" + exportTempStoragePath + '\''
                    + '}';
        }
    }

    @Getter
    @Setter
    public static class AttachmentProperties {
        private long signedUrlExpirationMinutes = 5;
        private long maxSizeBytes = 52_428_800L; // 50MB
        @NotBlank
        private String hmacSecret = "taleb_saidi_attachment_download_hmac_secret_2026_v1";
        private String storagePath = "./data/attachments";

        @Override
        public String toString() {
            return "AttachmentProperties{"
                    + "signedUrlExpirationMinutes=" + signedUrlExpirationMinutes
                    + ", maxSizeBytes=" + maxSizeBytes
                    + ", hmacSecret='[REDACTED]'"
                    + ", storagePath='" + storagePath + '\''
                    + '}';
        }
    }

    @Getter
    @Setter
    public static class RateLimitProperties {
        private boolean enabled = true;
        private int otpPerPhonePerHour = 3;
        private int otpPerIpPerHour = 15;
        private int otpGlobalDailyCap = 5000;
        private boolean otpCircuitBreakerOpen = false;
        private int loginPerIpPerMinute = 30;
        private int registerPerIpPerHour = 20;
        private boolean captchaEnabled = false;
        private String captchaSecret = "";
        private List<String> trustedProxies = new ArrayList<>(List.of(
                "127.0.0.1/32",
                "::1/128",
                "10.0.0.0/8",
                "172.16.0.0/12",
                "192.168.0.0/16"
        ));
    }

    @Getter
    @Setter
    public static class AssessmentProperties {
        /**
         * Network grace period added to hard {@code deadline_at} on server-side autosave/submission checks (ASM-009, DB-010).
         */
        private int deadlineGraceSeconds = 5;

        /**
         * Reconnection window before disconnect auto-submission per D-014 / D-016.
         */
        private int disconnectTimeoutSeconds = 60;

        /**
         * Fallback server-side attempt duration (in hours) for untimed practice HOMEWORK without a due date.
         */
        private int defaultUntimedHomeworkHours = 168;

        /**
         * Recommended client-side debounce window (ms) before issuing an autosave patch (ASM-010: ~2s).
         */
        private int recommendedDebounceMs = 2000;

        /**
         * Recommended client-side periodic autosave / heartbeat interval (seconds) (ASM-010: 20-30s).
         */
        private int recommendedAutosaveIntervalSeconds = 25;

        /**
         * Enables the clustered background auto-submit scheduler for expired/disconnected attempts (ASM-012).
         */
        private boolean autoSubmitEnabled = true;

        /**
         * Polling cadence (ms) for the expired-attempt auto-submit scheduler (ASM-012).
         */
        private long autoSubmitIntervalMs = 15000;

        /**
         * Maximum attempts claimed per SKIP LOCKED batch tick (ASM-012, DB-010 Pattern 3).
         */
        private int autoSubmitBatchSize = 100;

        /**
         * ShedLock lease duration (seconds) protecting clustered auto-submit execution (ASM-012).
         */
        private int autoSubmitLockSeconds = 45;
    }

    @Getter
    @Setter
    public static class QuestionImportProperties {
        private String provider = "auto";
        private String visionEndpointUrl = "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions";
        private String visionApiKey = "";
        private String visionModel = "gemini-2.5-flash";
        private int maxFiles = 10;
        private long maxTotalBytes = 15_728_640L; // 15 MB
        private int maxPdfPages = 20;
        private int maxQuestionsPerBatch = 150;
        private int connectTimeoutMs = 5000;
        private int readTimeoutMs = 25000;
        private int extractionsPerTeacherPerHour = 30;

        @Override
        public String toString() {
            return "QuestionImportProperties{"
                    + "provider='" + provider + '\''
                    + ", visionEndpointUrl='" + visionEndpointUrl + '\''
                    + ", visionApiKey='[REDACTED]'"
                    + ", visionModel='" + visionModel + '\''
                    + ", maxFiles=" + maxFiles
                    + ", maxTotalBytes=" + maxTotalBytes
                    + ", maxPdfPages=" + maxPdfPages
                    + ", maxQuestionsPerBatch=" + maxQuestionsPerBatch
                    + ", connectTimeoutMs=" + connectTimeoutMs
                    + ", readTimeoutMs=" + readTimeoutMs
                    + ", extractionsPerTeacherPerHour=" + extractionsPerTeacherPerHour
                    + '}';
        }
    }

    @Getter
    @Setter
    public static class FlywayProperties {
        /**
         * Flyway execution mode: {@code migrate} (local/test/db-migrate job) or {@code validate-only}
         * (production/staging runtime replicas using least-privilege {@code lms_app}).
         */
        @NotBlank
        private String mode = "migrate";

        /**
         * Closes the Spring context immediately after Flyway migration & validation succeed
         * (enabled in {@code application-migrate.yml} for one-shot {@code db-migrate} jobs).
         */
        private boolean exitAfterMigrate = false;
    }

    @Getter
    @Setter
    public static class ObservabilityProperties {
        /**
         * Dedicated bearer token for Prometheus scraping of {@code /actuator/prometheus} (PROD-CFG-09).
         * Prefer {@link #prometheusScrapeTokenFile} backed by a read-only Docker Secret in production.
         */
        private String prometheusScrapeToken = "";

        /**
         * Path to a read-only secret file (e.g. {@code /run/secrets/prometheus_scrape_token}) containing
         * the Prometheus scraper bearer token. Reloaded dynamically on file modification for zero-downtime rotation.
         */
        private String prometheusScrapeTokenFile = "";

        @Override
        public String toString() {
            return "ObservabilityProperties{"
                    + "prometheusScrapeToken='[REDACTED]'"
                    + ", prometheusScrapeTokenFile='" + (prometheusScrapeTokenFile == null || prometheusScrapeTokenFile.isBlank() ? "" : "[CONFIGURED]") + '\''
                    + '}';
        }
    }
}
