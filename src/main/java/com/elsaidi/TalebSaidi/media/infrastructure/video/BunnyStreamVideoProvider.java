package com.elsaidi.TalebSaidi.media.infrastructure.video;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.media.application.CreatePlaybackCommand;
import com.elsaidi.TalebSaidi.media.application.CreateUploadCommand;
import com.elsaidi.TalebSaidi.media.application.MediaSessionRevocationResult;
import com.elsaidi.TalebSaidi.media.application.PlaybackInfo;
import com.elsaidi.TalebSaidi.media.application.UploadProtocol;
import com.elsaidi.TalebSaidi.media.application.UploadTicket;
import com.elsaidi.TalebSaidi.media.application.VideoArchiveResult;
import com.elsaidi.TalebSaidi.media.application.VideoProcessingStatus;
import com.elsaidi.TalebSaidi.media.application.VideoProvider;
import com.elsaidi.TalebSaidi.media.application.VideoStatusInfo;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Isolated Bunny Stream adapter implementing {@link VideoProvider} (MED-002, ADR-006 / D-027).
 * <p>
 * Security and operational invariants verified live in MED-001:
 * <ul>
 *     <li>TUS direct uploads use short-lived {@code AuthorizationSignature = SHA256(libraryId + apiKey + exp + guid)}
 *         without ever exposing raw API keys to browsers.</li>
 *     <li>Playback URLs use Bunny CDN Path/Directory Token Auth V2 ({@code /bcdn_token=...&expires=...&token_path=/guid/})
 *         protecting master manifest, media playlists, and every HLS segment.</li>
 *     <li>Status mapping matches Bunny Stream REST semantics: {@code 0/1 -> UPLOADING}, {@code 2/3 -> PROCESSING},
 *         {@code 4 (100%) -> READY}, {@code 5/6 -> FAILED}.</li>
 *     <li>Webhook verification computes constant-time HMAC-SHA256 over raw body bytes using Library Read-Only Key.</li>
 *     <li>Zero secrets or signed URLs are ever written to logs, API responses, or exception messages.</li>
 * </ul>
 */
@Slf4j
@Component("bunnyStreamVideoProvider")
public class BunnyStreamVideoProvider implements VideoProvider {

    public static final String PROVIDER_NAME = "bunny";

    private static final Pattern SAFE_VIDEO_ID_PATTERN = Pattern.compile("^[a-zA-Z0-9_-]{1,100}$");
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final HexFormat LOWER_HEX = HexFormat.of();

    private final AppProperties appProperties;
    private final HttpClient httpClient;
    private final Clock clock;

    @Autowired
    public BunnyStreamVideoProvider(AppProperties appProperties) {
        this(appProperties, createDefaultHttpClient(appProperties), Clock.systemUTC());
    }

    public BunnyStreamVideoProvider(AppProperties appProperties, HttpClient httpClient, Clock clock) {
        this.appProperties = Objects.requireNonNull(appProperties, "appProperties must not be null");
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    private static HttpClient createDefaultHttpClient(AppProperties appProperties) {
        int connectTimeoutMs = appProperties.getVideo().getBunny().getConnectTimeoutMs();
        int effectiveTimeout = connectTimeoutMs > 0 ? connectTimeoutMs : 5000;
        return HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(effectiveTimeout))
                .build();
    }

    @Override
    public String getProviderName() {
        return PROVIDER_NAME;
    }

    @Override
    public UploadTicket createUpload(CreateUploadCommand command) {
        Objects.requireNonNull(command, "command must not be null");
        AppProperties.VideoProperties.BunnyProperties cfg = requireCoreConfig();

        String createUrl = normalizeBaseUrl(cfg.getApiBaseUrl()) + "/library/" + cfg.getLibraryId().trim() + "/videos";
        String requestJson = serializeJson(Map.of("title", command.title()));

        HttpResponse<String> response = executeWithRetry("createUpload", "POST", createUrl, cfg.getApiKey(), requestJson, cfg);
        ensureSuccess("createUpload", response.statusCode());

        String providerVideoId = parseCreatedVideoGuid(response.body());
        Duration ttl = command.ticketTtl() != null
                ? command.ticketTtl()
                : Duration.ofMinutes(Math.max(5, appProperties.getVideo().getUploadTicketExpirationMinutes()));
        Instant expiresAt = clock.instant().plus(ttl);
        long expiresUnix = expiresAt.getEpochSecond();

        String signature = sha256Hex(cfg.getLibraryId().trim() + cfg.getApiKey() + expiresUnix + providerVideoId);

        Map<String, String> tusHeaders = new LinkedHashMap<>();
        tusHeaders.put("AuthorizationSignature", signature);
        tusHeaders.put("AuthorizationExpire", String.valueOf(expiresUnix));
        tusHeaders.put("LibraryId", cfg.getLibraryId().trim());
        tusHeaders.put("VideoId", providerVideoId);

        log.info("[VIDEO_BUNNY] Created direct TUS upload ticket: providerVideoId={} expiresAt={}",
                providerVideoId, expiresAt);

        return new UploadTicket(
                PROVIDER_NAME,
                providerVideoId,
                UploadProtocol.TUS,
                cfg.getTusUploadUrl(),
                expiresAt,
                tusHeaders
        );
    }

    @Override
    public VideoStatusInfo getStatus(String providerVideoId) {
        String safeId = validateProviderVideoId(providerVideoId);
        AppProperties.VideoProperties.BunnyProperties cfg = requireCoreConfig();

        String readKey = isNotBlank(cfg.getReadOnlyApiKey()) ? cfg.getReadOnlyApiKey() : cfg.getApiKey();
        String url = normalizeBaseUrl(cfg.getApiBaseUrl()) + "/library/" + cfg.getLibraryId().trim() + "/videos/" + safeId;

        HttpResponse<String> response = executeWithRetry("getStatus", "GET", url, readKey, null, cfg);
        ensureSuccess("getStatus", response.statusCode());

        return parseVideoStatus(safeId, response.body());
    }

    @Override
    public PlaybackInfo createPlayback(CreatePlaybackCommand command) {
        Objects.requireNonNull(command, "command must not be null");
        String safeId = validateProviderVideoId(command.providerVideoId());
        AppProperties.VideoProperties.BunnyProperties cfg = requirePlaybackConfig();

        Duration effectiveTtl = clampPlaybackTtl(command.requestedTtl());
        Instant now = clock.instant();
        Instant expiresAt = now.plus(effectiveTtl);
        if (command.hardMaxExpiresAt() != null && command.hardMaxExpiresAt().isBefore(expiresAt)) {
            if (!command.hardMaxExpiresAt().isAfter(now)) {
                throw new BusinessException(ErrorCode.ENROLLMENT_REQUIRED, "Enrollment has already expired");
            }
            expiresAt = command.hardMaxExpiresAt();
        }
        long expiresUnix = expiresAt.getEpochSecond();

        String tokenPath = "/" + safeId + "/";
        String countryCode = command.allowedCountryCode() != null
                ? command.allowedCountryCode()
                : normalizeOptionalCountry(appProperties.getVideo().getDefaultAllowedCountries());

        TreeMap<String, String> sortedParams = new TreeMap<>();
        sortedParams.put("token_path", tokenPath);
        if (countryCode != null) {
            sortedParams.put("token_countries", countryCode);
        }

        String rawParamString = joinParams(sortedParams, false);
        String encodedParamString = joinParams(sortedParams, true);
        String hashableBase = cfg.getTokenAuthKey() + tokenPath + expiresUnix + rawParamString;
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(sha256Bytes(hashableBase));

        String cleanHost = stripSchemeAndTrailingSlash(cfg.getCdnHostname());
        String hlsUrl = "https://" + cleanHost
                + "/bcdn_token=" + token
                + "&expires=" + expiresUnix
                + "&" + encodedParamString
                + "/" + safeId + "/playlist.m3u8";

        log.debug("[VIDEO_BUNNY] Minted signed HLS playback URL: providerVideoId={} expiresAt={} countryRestricted={}",
                safeId, expiresAt, countryCode != null);

        // Transparently report that Bunny edge validates path/expiry/geo/referer, NOT internal app session per segment
        return new PlaybackInfo(PROVIDER_NAME, safeId, hlsUrl, expiresAt, false);
    }

    @Override
    public boolean verifyPlaybackUrl(String hlsUrl, String expectedProviderVideoId, Instant atTime) {
        if (!isNotBlank(hlsUrl) || !isNotBlank(expectedProviderVideoId) || atTime == null) {
            return false;
        }
        String safeId;
        try {
            safeId = validateProviderVideoId(expectedProviderVideoId);
        } catch (IllegalArgumentException ex) {
            return false;
        }

        AppProperties.VideoProperties.BunnyProperties cfg = appProperties.getVideo().getBunny();
        if (!isNotBlank(cfg.getCdnHostname()) || !isNotBlank(cfg.getTokenAuthKey())) {
            return false;
        }

        try {
            URI uri = URI.create(hlsUrl.trim());
            if (!"https".equalsIgnoreCase(uri.getScheme())) {
                return false;
            }
            String expectedHost = stripSchemeAndTrailingSlash(cfg.getCdnHostname());
            if (!expectedHost.equalsIgnoreCase(uri.getHost())) {
                return false;
            }

            String rawPath = uri.getRawPath();
            if (rawPath == null || !rawPath.startsWith("/bcdn_token=")) {
                return false;
            }
            int secondSlash = rawPath.indexOf('/', 1);
            if (secondSlash < 0) {
                return false;
            }
            String tokenSegment = rawPath.substring(1, secondSlash);
            String remainingPath = rawPath.substring(secondSlash);
            if (!remainingPath.equals("/" + safeId + "/playlist.m3u8")) {
                return false;
            }

            String providedToken = null;
            String expiresRaw = null;
            TreeMap<String, String> sortedParams = new TreeMap<>();
            for (String pair : tokenSegment.split("&")) {
                int eq = pair.indexOf('=');
                if (eq <= 0) {
                    return false;
                }
                String key = pair.substring(0, eq);
                String val = URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
                if ("bcdn_token".equals(key)) {
                    providedToken = val;
                } else if ("expires".equals(key)) {
                    expiresRaw = val;
                } else {
                    sortedParams.put(key, val);
                }
            }

            if (!isNotBlank(providedToken) || !isNotBlank(expiresRaw)) {
                return false;
            }
            long expiresUnix = Long.parseLong(expiresRaw);
            if (atTime.getEpochSecond() >= expiresUnix) {
                return false;
            }

            String expectedTokenPath = "/" + safeId + "/";
            if (!expectedTokenPath.equals(sortedParams.get("token_path"))) {
                return false;
            }

            String rawParamString = joinParams(sortedParams, false);
            String hashableBase = cfg.getTokenAuthKey() + expectedTokenPath + expiresUnix + rawParamString;
            String expectedToken = Base64.getUrlEncoder().withoutPadding().encodeToString(sha256Bytes(hashableBase));

            return MessageDigest.isEqual(
                    expectedToken.getBytes(StandardCharsets.UTF_8),
                    providedToken.getBytes(StandardCharsets.UTF_8)
            );
        } catch (Exception ex) {
            return false;
        }
    }

    @Override
    public MediaSessionRevocationResult revokeViewerSessions(
            String viewerRef,
            java.util.Collection<String> providerVideoIds) {
        log.info("[VIDEO_BUNNY] Mid-stream session revocation requested for viewerRef={} videosCount={} (supported=false; stateless CDN edge tokens per D-027)",
                viewerRef, providerVideoIds != null ? providerVideoIds.size() : 0);
        return new MediaSessionRevocationResult(
                PROVIDER_NAME,
                false,
                0,
                "Bunny Stream Token Auth V2 uses stateless HMAC edge tokens without per-viewer mid-stream revocation API; access revocation is enforced via bounded TTL, Redis cache invalidation, and live enrollment re-checks on every playback/heartbeat/attachment request (D-027, LRN-004)"
        );
    }

    @Override
    public void delete(String providerVideoId) {
        String safeId = validateProviderVideoId(providerVideoId);
        AppProperties.VideoProperties.BunnyProperties cfg = requireCoreConfig();

        String url = normalizeBaseUrl(cfg.getApiBaseUrl()) + "/library/" + cfg.getLibraryId().trim() + "/videos/" + safeId;
        HttpResponse<String> response = executeWithRetry("delete", "DELETE", url, cfg.getApiKey(), null, cfg);

        if (response.statusCode() == 404) {
            log.info("[VIDEO_BUNNY] Delete treated as idempotent success (already absent): providerVideoId={}", safeId);
            return;
        }
        ensureSuccess("delete", response.statusCode());
        log.info("[VIDEO_BUNNY] Deleted remote video asset: providerVideoId={}", safeId);
    }

    @Override
    public VideoArchiveResult archive(String providerVideoId) {
        String safeId = validateProviderVideoId(providerVideoId);
        AppProperties.VideoProperties.BunnyProperties cfg = requireCoreConfig();

        String url = normalizeBaseUrl(cfg.getApiBaseUrl()) + "/library/" + cfg.getLibraryId().trim() + "/videos/" + safeId;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("metaTags", List.of(Map.of("property", "archived", "value", "true")));
        if (isNotBlank(cfg.getArchiveCollectionId())) {
            body.put("collectionId", cfg.getArchiveCollectionId().trim());
        }

        HttpResponse<String> response = executeWithRetry("archive", "POST", url, cfg.getApiKey(), serializeJson(body), cfg);
        ensureSuccess("archive", response.statusCode());

        Instant archivedAt = clock.instant();
        String detail = isNotBlank(cfg.getArchiveCollectionId())
                ? "Moved to archive collection and tagged archived=true"
                : "Tagged archived=true at provider";
        log.info("[VIDEO_BUNNY] Archived remote video asset: providerVideoId={}", safeId);

        return new VideoArchiveResult(PROVIDER_NAME, safeId, true, archivedAt, detail);
    }

    @Override
    public boolean verifyWebhookSignature(byte[] rawPayload, String signatureHeader) {
        if (rawPayload == null || rawPayload.length == 0 || signatureHeader == null || signatureHeader.isBlank()) {
            return false;
        }
        AppProperties.VideoProperties.BunnyProperties cfg = appProperties.getVideo().getBunny();
        String signingSecret = isNotBlank(cfg.getReadOnlyApiKey()) ? cfg.getReadOnlyApiKey() : cfg.getApiKey();
        if (!isNotBlank(signingSecret)) {
            return false;
        }

        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(signingSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] expectedBytes = mac.doFinal(rawPayload);
            String expectedHex = LOWER_HEX.formatHex(expectedBytes);
            String providedHex = signatureHeader.trim().toLowerCase();

            return MessageDigest.isEqual(
                    expectedHex.getBytes(StandardCharsets.UTF_8),
                    providedHex.getBytes(StandardCharsets.UTF_8)
            );
        } catch (GeneralSecurityException ex) {
            log.error("[VIDEO_BUNNY] HMAC-SHA256 verification initialization error: {}", ex.getClass().getSimpleName());
            return false;
        }
    }

    private HttpResponse<String> executeWithRetry(
            String operation,
            String method,
            String url,
            String accessKey,
            String jsonBody,
            AppProperties.VideoProperties.BunnyProperties cfg
    ) {
        int maxRetries = Math.max(0, cfg.getMaxRetries());
        int readTimeoutMs = cfg.getReadTimeoutMs() > 0 ? cfg.getReadTimeoutMs() : 10000;
        int backoffMs = Math.max(50, cfg.getRetryBackoffMs());
        int totalAttempts = maxRetries + 1;

        for (int attempt = 1; attempt <= totalAttempts; attempt++) {
            try {
                HttpRequest.Builder builder = HttpRequest.newBuilder()
                        .uri(URI.create(url))
                        .timeout(Duration.ofMillis(readTimeoutMs))
                        .header("AccessKey", accessKey)
                        .header("Accept", "application/json")
                        .header("User-Agent", "TalebSaidi-LMS/1.0");

                if (jsonBody != null) {
                    builder.header("Content-Type", "application/json; charset=UTF-8");
                    builder.method(method, HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8));
                } else {
                    builder.method(method, HttpRequest.BodyPublishers.noBody());
                }

                HttpResponse<String> response = httpClient.send(
                        builder.build(),
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
                );
                int status = response.statusCode();

                if ((status >= 500 || status == 429) && attempt < totalAttempts) {
                    log.warn("[VIDEO_BUNNY] Transient HTTP {} on {} (attempt {}/{})", status, operation, attempt, totalAttempts);
                    sleepBackoff(backoffMs, attempt);
                    continue;
                }
                return response;
            } catch (HttpTimeoutException ex) {
                log.warn("[VIDEO_BUNNY] Timeout on {} (attempt {}/{})", operation, attempt, totalAttempts);
                if (attempt == totalAttempts) {
                    throw new BusinessException(ErrorCode.VIDEO_PROVIDER_UNAVAILABLE,
                            "Video provider timed out during " + operation);
                }
                sleepBackoff(backoffMs, attempt);
            } catch (IOException ex) {
                log.warn("[VIDEO_BUNNY] Network I/O failure on {} ({}, attempt {}/{})",
                        operation, ex.getClass().getSimpleName(), attempt, totalAttempts);
                if (attempt == totalAttempts) {
                    throw new BusinessException(ErrorCode.VIDEO_PROVIDER_UNAVAILABLE,
                            "Video provider network failure during " + operation);
                }
                sleepBackoff(backoffMs, attempt);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new BusinessException(ErrorCode.VIDEO_PROVIDER_UNAVAILABLE,
                        "Video provider request interrupted during " + operation);
            }
        }

        throw new BusinessException(ErrorCode.VIDEO_PROVIDER_UNAVAILABLE,
                "Video provider unavailable after retries during " + operation);
    }

    private void ensureSuccess(String operation, int statusCode) {
        if (statusCode >= 200 && statusCode < 300) {
            return;
        }
        log.warn("[VIDEO_BUNNY] Non-2xx response from provider on {}: HTTP {}", operation, statusCode);
        if (statusCode == 404) {
            throw new BusinessException(ErrorCode.VIDEO_ASSET_NOT_FOUND,
                    "Video asset was not found at the video provider");
        }
        if (statusCode == 401 || statusCode == 403) {
            throw new BusinessException(ErrorCode.VIDEO_PROVIDER_MISCONFIGURED,
                    "Video provider authentication or authorization failed");
        }
        if (statusCode == 429 || statusCode >= 500) {
            throw new BusinessException(ErrorCode.VIDEO_PROVIDER_UNAVAILABLE,
                    "Video provider is temporarily unavailable (HTTP " + statusCode + ")");
        }
        throw new BusinessException(ErrorCode.VIDEO_PROVIDER_ERROR,
                "Video provider rejected " + operation + " request (HTTP " + statusCode + ")");
    }

    private String parseCreatedVideoGuid(String responseBody) {
        try {
            JsonNode root = OBJECT_MAPPER.readTree(responseBody);
            String guid = root.path("guid").asText(null);
            if (!isNotBlank(guid)) {
                throw new BusinessException(ErrorCode.VIDEO_PROVIDER_ERROR,
                        "Video provider returned empty video identifier");
            }
            return validateProviderVideoId(guid);
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BusinessException(ErrorCode.VIDEO_PROVIDER_ERROR,
                    "Failed to parse video creation response from provider");
        }
    }

    private VideoStatusInfo parseVideoStatus(String providerVideoId, String responseBody) {
        try {
            JsonNode root = OBJECT_MAPPER.readTree(responseBody);
            int rawStatus = root.path("status").asInt(-1);
            Integer encodeProgress = root.hasNonNull("encodeProgress") ? root.get("encodeProgress").asInt() : null;
            Integer durationSec = root.hasNonNull("length") ? Math.max(0, root.get("length").asInt()) : null;
            Long storageSizeBytes = root.hasNonNull("storageSize") ? Math.max(0L, root.get("storageSize").asLong()) : null;

            VideoProcessingStatus mappedStatus = mapBunnyStatus(rawStatus, encodeProgress);
            List<String> resolutions = parseResolutions(root.path("availableResolutions").asText(""));
            String failureReason = mappedStatus == VideoProcessingStatus.FAILED
                    ? extractFailureReason(root.path("transcodingMessages"))
                    : null;

            return new VideoStatusInfo(
                    PROVIDER_NAME,
                    providerVideoId,
                    mappedStatus,
                    encodeProgress,
                    durationSec,
                    storageSizeBytes,
                    resolutions,
                    failureReason
            );
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BusinessException(ErrorCode.VIDEO_PROVIDER_ERROR,
                    "Failed to parse video status payload from provider");
        }
    }

    /**
     * Exact live-verified Bunny Stream REST API status mapping (MED-001):
     * 0=Queued, 1=Uploaded -> UPLOADING;
     * 2=Processing, 3=Transcoding -> PROCESSING;
     * 4=Finished -> READY (when encodeProgress is 100 or omitted, otherwise PROCESSING);
     * 5=Error, 6=UploadFailed -> FAILED.
     */
    static VideoProcessingStatus mapBunnyStatus(int rawStatus, Integer encodeProgress) {
        return switch (rawStatus) {
            case 0, 1 -> VideoProcessingStatus.UPLOADING;
            case 2, 3 -> VideoProcessingStatus.PROCESSING;
            case 4 -> (encodeProgress != null && encodeProgress < 100)
                    ? VideoProcessingStatus.PROCESSING
                    : VideoProcessingStatus.READY;
            case 5, 6 -> VideoProcessingStatus.FAILED;
            default -> VideoProcessingStatus.PROCESSING;
        };
    }

    private static List<String> parseResolutions(String csv) {
        if (!isNotBlank(csv)) {
            return List.of();
        }
        return Arrays.stream(csv.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    private static String extractFailureReason(JsonNode messagesNode) {
        if (messagesNode != null && messagesNode.isArray()) {
            for (JsonNode item : messagesNode) {
                int level = item.path("level").asInt(0);
                String msg = item.path("message").asText("");
                if (level >= 3 && isNotBlank(msg)) {
                    return truncateSafe(msg, 200);
                }
            }
            for (JsonNode item : messagesNode) {
                String msg = item.path("message").asText("");
                if (isNotBlank(msg)) {
                    return truncateSafe(msg, 200);
                }
            }
        }
        return "Video transcoding failed at provider";
    }

    private Duration clampPlaybackTtl(Duration requestedTtl) {
        AppProperties.VideoProperties vp = appProperties.getVideo();
        Duration minTtl = Duration.ofMinutes(Math.max(1, vp.getSignedUrlMinMinutes()));
        Duration maxTtl = Duration.ofMinutes(Math.max(vp.getSignedUrlMinMinutes(), vp.getSignedUrlMaxMinutes()));
        Duration target = requestedTtl != null
                ? requestedTtl
                : Duration.ofMinutes(Math.max(1, vp.getSignedUrlExpirationMinutes()));

        if (target.compareTo(minTtl) < 0) {
            return minTtl;
        }
        if (target.compareTo(maxTtl) > 0) {
            return maxTtl;
        }
        return target;
    }

    private AppProperties.VideoProperties.BunnyProperties requireCoreConfig() {
        AppProperties.VideoProperties.BunnyProperties cfg = appProperties.getVideo().getBunny();
        if (!isNotBlank(cfg.getLibraryId()) || !isNotBlank(cfg.getApiKey()) || !isNotBlank(cfg.getApiBaseUrl())) {
            throw new BusinessException(ErrorCode.VIDEO_PROVIDER_MISCONFIGURED,
                    "Video provider core configuration is incomplete");
        }
        return cfg;
    }

    private AppProperties.VideoProperties.BunnyProperties requirePlaybackConfig() {
        AppProperties.VideoProperties.BunnyProperties cfg = appProperties.getVideo().getBunny();
        if (!isNotBlank(cfg.getCdnHostname()) || !isNotBlank(cfg.getTokenAuthKey())) {
            throw new BusinessException(ErrorCode.VIDEO_PROVIDER_MISCONFIGURED,
                    "Video provider playback signing configuration is incomplete");
        }
        return cfg;
    }

    private static String validateProviderVideoId(String providerVideoId) {
        if (providerVideoId == null || !SAFE_VIDEO_ID_PATTERN.matcher(providerVideoId.trim()).matches()) {
            throw new IllegalArgumentException("Invalid providerVideoId format");
        }
        return providerVideoId.trim();
    }

    private static String serializeJson(Object payload) {
        try {
            return OBJECT_MAPPER.writeValueAsString(payload);
        } catch (Exception ex) {
            throw new BusinessException(ErrorCode.VIDEO_PROVIDER_ERROR, "Failed to serialize video provider request");
        }
    }

    private static String joinParams(TreeMap<String, String> params, boolean urlEncodeValues) {
        List<String> parts = new ArrayList<>(params.size());
        for (Map.Entry<String, String> entry : params.entrySet()) {
            String value = urlEncodeValues
                    ? URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8)
                    : entry.getValue();
            parts.add(entry.getKey() + "=" + value);
        }
        return String.join("&", parts);
    }

    private static byte[] sha256Bytes(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return md.digest(input.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }

    private static String sha256Hex(String input) {
        return LOWER_HEX.formatHex(sha256Bytes(input));
    }

    private static String normalizeBaseUrl(String baseUrl) {
        String trimmed = baseUrl.trim();
        return trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }

    private static String stripSchemeAndTrailingSlash(String host) {
        String clean = host.trim();
        if (clean.startsWith("https://")) {
            clean = clean.substring("https://".length());
        } else if (clean.startsWith("http://")) {
            clean = clean.substring("http://".length());
        }
        return clean.endsWith("/") ? clean.substring(0, clean.length() - 1) : clean;
    }

    private static String normalizeOptionalCountry(String countries) {
        if (!isNotBlank(countries)) {
            return null;
        }
        return countries.trim().toUpperCase();
    }

    private static boolean isNotBlank(String value) {
        return value != null && !value.isBlank();
    }

    private static String truncateSafe(String text, int maxLen) {
        String clean = text.replace('\r', ' ').replace('\n', ' ').trim();
        return clean.length() <= maxLen ? clean : clean.substring(0, maxLen);
    }

    private static void sleepBackoff(int backoffMs, int attempt) {
        try {
            Thread.sleep((long) backoffMs * attempt);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }
}
