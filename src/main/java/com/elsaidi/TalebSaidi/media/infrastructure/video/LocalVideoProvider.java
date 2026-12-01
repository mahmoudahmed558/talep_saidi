package com.elsaidi.TalebSaidi.media.infrastructure.video;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.media.application.CreatePlaybackCommand;
import com.elsaidi.TalebSaidi.media.application.CreateUploadCommand;
import com.elsaidi.TalebSaidi.media.application.LocalVideoBinaryGateway;
import com.elsaidi.TalebSaidi.media.application.MediaSessionRevocationResult;
import com.elsaidi.TalebSaidi.media.application.PlaybackInfo;
import com.elsaidi.TalebSaidi.media.application.UploadProtocol;
import com.elsaidi.TalebSaidi.media.application.UploadTicket;
import com.elsaidi.TalebSaidi.media.application.VideoArchiveResult;
import com.elsaidi.TalebSaidi.media.application.VideoContainerMetadata;
import com.elsaidi.TalebSaidi.media.application.VideoProcessingStatus;
import com.elsaidi.TalebSaidi.media.application.VideoProvider;
import com.elsaidi.TalebSaidi.media.application.VideoStatusInfo;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Production-grade local filesystem {@link VideoProvider} & {@link LocalVideoBinaryGateway}
 * when {@code app.video.provider=local} (Wave 04 — ISS-05B).
 *
 * <p>Guarantees:
 * <ul>
 *   <li>Stores video binaries outside public web root ({@code app.video.local-storage-path}) under UUID names.</li>
 *   <li>Streams upload bytes with hard size limit, path-traversal protection, and binary MP4/WebM validation.</li>
 *   <li>Mints configurable backend-hosted signed URLs (never {@code mock-cdn.local}) with unguessable HMAC-SHA256 tokens.</li>
 *   <li>Supports stateful viewer session revocation and RFC 9110 {@code HTTP 206 Partial Content} byte-range reads.</li>
 * </ul></p>
 */
@Slf4j
@Component("localVideoProvider")
public class LocalVideoProvider implements VideoProvider, LocalVideoBinaryGateway {

    public static final String PROVIDER_NAME = "local";
    private static final Pattern SAFE_VIDEO_ID = Pattern.compile("^loc-vid-[0-9a-fA-F\\-]{36}$");
    private static final HexFormat LOWER_HEX = HexFormat.of();

    private final AppProperties appProperties;
    private final Clock clock;
    private final Map<String, LocalAssetState> states = new ConcurrentHashMap<>();
    private final Map<String, Set<String>> viewerVideoTokens = new ConcurrentHashMap<>();
    private final Set<String> revokedTokens = ConcurrentHashMap.newKeySet();

    @Autowired
    public LocalVideoProvider(AppProperties appProperties) {
        this(appProperties, Clock.systemUTC());
    }

    public LocalVideoProvider(AppProperties appProperties, Clock clock) {
        this.appProperties = Objects.requireNonNull(appProperties, "appProperties must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public String getProviderName() {
        return PROVIDER_NAME;
    }

    @Override
    public UploadTicket createUpload(CreateUploadCommand command) {
        Objects.requireNonNull(command, "command must not be null");
        long maxBytes = appProperties.getVideo().getLocalMaxSizeBytes();
        if (command.expectedSizeBytes() != null && command.expectedSizeBytes() > maxBytes) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "Video size exceeds maximum allowed limit (" + maxBytes + " bytes)"
            );
        }

        String providerVideoId = "loc-vid-" + UUID.randomUUID();
        Duration ttl = command.ticketTtl() != null
                ? command.ticketTtl()
                : Duration.ofMinutes(Math.max(5, appProperties.getVideo().getUploadTicketExpirationMinutes()));
        Instant expiresAt = clock.instant().plus(ttl);
        long expiresUnix = expiresAt.getEpochSecond();

        String uploadSig = signHmac("UPLOAD|" + providerVideoId + "|" + expiresUnix);
        String baseUrl = trimTrailingSlash(appProperties.getVideo().getLocalBaseUrl());
        String uploadUrl = baseUrl + "/api/v1/public/media/videos/" + providerVideoId
                + "/upload?expires=" + expiresUnix + "&sig=" + uploadSig;

        states.put(providerVideoId, new LocalAssetState(
                providerVideoId,
                VideoProcessingStatus.UPLOADING,
                0,
                null,
                command.expectedSizeBytes(),
                "video/mp4",
                null
        ));

        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("X-Upload-Expires", String.valueOf(expiresUnix));
        headers.put("X-Upload-Signature", uploadSig);

        log.info("[VIDEO_LOCAL] Issued local direct PUT upload ticket: providerVideoId={} expiresAt={}",
                providerVideoId, expiresAt);

        return new UploadTicket(
                PROVIDER_NAME,
                providerVideoId,
                UploadProtocol.DIRECT_PUT,
                uploadUrl,
                expiresAt,
                headers
        );
    }

    @Override
    public boolean verifyUploadSignature(String providerVideoId, long expiresUnix, String signature) {
        validateSafeId(providerVideoId);
        if (signature == null || signature.isBlank()) {
            return false;
        }
        if (clock.instant().getEpochSecond() >= expiresUnix) {
            return false;
        }
        String expected = signHmac("UPLOAD|" + providerVideoId + "|" + expiresUnix);
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                signature.trim().toLowerCase().getBytes(StandardCharsets.UTF_8)
        );
    }

    @Override
    public VideoContainerMetadata storeAndValidateUpload(
            String providerVideoId,
            String declaredContentType,
            InputStream inputStream) {
        validateSafeId(providerVideoId);
        Objects.requireNonNull(inputStream, "inputStream must not be null");

        long maxBytes = appProperties.getVideo().getLocalMaxSizeBytes();
        Path storageDir = resolveStorageDirectory();
        Path tempFile = storageDir.resolve(providerVideoId + ".uploading.tmp").normalize();
        if (!tempFile.startsWith(storageDir)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid video storage path");
        }

        states.put(providerVideoId, new LocalAssetState(
                providerVideoId, VideoProcessingStatus.PROCESSING, 50, null, null, "video/mp4", null));

        long totalRead = 0L;
        try {
            Files.createDirectories(storageDir);
            try (OutputStream out = Files.newOutputStream(tempFile,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
                byte[] buffer = new byte[65536];
                int read;
                while ((read = inputStream.read(buffer)) != -1) {
                    totalRead += read;
                    if (totalRead > maxBytes) {
                        throw new BusinessException(
                                ErrorCode.VALIDATION_FAILED,
                                "Uploaded video exceeds maximum allowed size (" + maxBytes + " bytes)"
                        );
                    }
                    out.write(buffer, 0, read);
                }
            }

            if (totalRead == 0L) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Uploaded video stream is empty");
            }

            // Validate container magic bytes, structure, duration, and video codec BEFORE promoting to READY
            VideoContainerMetadata metadata = VideoContainerInspector.inspect(tempFile);
            String ext = "webm".equals(metadata.containerFormat()) ? ".webm" : ".mp4";
            Path finalPath = resolveExistingOrTargetFile(storageDir, providerVideoId, ext);
            // Clean any previous finalized container extension on retry without touching tempFile
            safeDelete(storageDir.resolve(providerVideoId + ".mp4").normalize());
            safeDelete(storageDir.resolve(providerVideoId + ".webm").normalize());
            Files.move(tempFile, finalPath, StandardCopyOption.REPLACE_EXISTING);

            states.put(providerVideoId, new LocalAssetState(
                    providerVideoId,
                    VideoProcessingStatus.READY,
                    100,
                    metadata.durationSec(),
                    metadata.sizeBytes(),
                    metadata.contentType(),
                    null
            ));

            log.info("[VIDEO_LOCAL] Validated and stored local video: providerVideoId={} format={} codec={} durationSec={} sizeBytes={}",
                    providerVideoId, metadata.containerFormat(), metadata.videoCodec(), metadata.durationSec(), metadata.sizeBytes());
            return metadata;
        } catch (BusinessException ex) {
            safeDelete(tempFile);
            states.put(providerVideoId, new LocalAssetState(
                    providerVideoId, VideoProcessingStatus.FAILED, 0, null, null, null, ex.getMessage()));
            throw ex;
        } catch (IOException ex) {
            safeDelete(tempFile);
            states.put(providerVideoId, new LocalAssetState(
                    providerVideoId, VideoProcessingStatus.FAILED, 0, null, null, null, "I/O failure while saving video"));
            throw new BusinessException(ErrorCode.VIDEO_PROVIDER_ERROR, "Failed to persist uploaded video bytes");
        }
    }

    @Override
    public StoredLocalVideoSlice openStoredVideoInfo(String providerVideoId) {
        validateSafeId(providerVideoId);
        Path file = findStoredFile(providerVideoId);
        try {
            long size = Files.size(file);
            String contentType = file.getFileName().toString().endsWith(".webm") ? "video/webm" : "video/mp4";
            return new StoredLocalVideoSlice(providerVideoId, size, contentType);
        } catch (IOException ex) {
            throw new BusinessException(ErrorCode.VIDEO_ASSET_NOT_FOUND, "Stored video file could not be accessed");
        }
    }

    @Override
    public byte[] readByteRange(String providerVideoId, long startInclusive, int length) {
        validateSafeId(providerVideoId);
        Path file = findStoredFile(providerVideoId);
        try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "r")) {
            long fileLen = raf.length();
            if (startInclusive < 0 || startInclusive >= fileLen || length <= 0) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid byte range requested");
            }
            int toRead = (int) Math.min(length, fileLen - startInclusive);
            byte[] data = new byte[toRead];
            raf.seek(startInclusive);
            raf.readFully(data);
            return data;
        } catch (BusinessException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new BusinessException(ErrorCode.VIDEO_PROVIDER_ERROR, "Failed to stream video byte range");
        }
    }

    @Override
    public void deleteStoredBinary(String providerVideoId) {
        validateSafeId(providerVideoId);
        Path dir = resolveStorageDirectory();
        safeDelete(dir.resolve(providerVideoId + ".mp4").normalize());
        safeDelete(dir.resolve(providerVideoId + ".webm").normalize());
        safeDelete(dir.resolve(providerVideoId + ".uploading.tmp").normalize());
    }

    @Override
    public VideoStatusInfo getStatus(String providerVideoId) {
        validateSafeId(providerVideoId);
        LocalAssetState state = states.get(providerVideoId);
        if (state != null) {
            return new VideoStatusInfo(
                    PROVIDER_NAME,
                    providerVideoId,
                    state.status(),
                    state.progress(),
                    state.durationSec(),
                    state.sizeBytes(),
                    state.status() == VideoProcessingStatus.READY ? List.of("original") : List.of(),
                    state.failureReason()
            );
        }
        // Fallback across restarts: inspect disk if file exists
        Path dir = resolveStorageDirectory();
        for (String ext : List.of(".mp4", ".webm")) {
            Path candidate = dir.resolve(providerVideoId + ext).normalize();
            if (candidate.startsWith(dir) && Files.isRegularFile(candidate)) {
                VideoContainerMetadata meta = VideoContainerInspector.inspect(candidate);
                return new VideoStatusInfo(
                        PROVIDER_NAME,
                        providerVideoId,
                        VideoProcessingStatus.READY,
                        100,
                        meta.durationSec(),
                        meta.sizeBytes(),
                        List.of("original"),
                        null
                );
            }
        }
        throw new BusinessException(ErrorCode.VIDEO_ASSET_NOT_FOUND, "Local video asset not found");
    }

    @Override
    public PlaybackInfo createPlayback(CreatePlaybackCommand command) {
        Objects.requireNonNull(command, "command must not be null");
        String id = command.providerVideoId();
        validateSafeId(id);

        AppProperties.VideoProperties vp = appProperties.getVideo();
        Duration minTtl = Duration.ofMinutes(Math.max(1, vp.getSignedUrlMinMinutes()));
        Duration maxTtl = Duration.ofMinutes(Math.max(vp.getSignedUrlMinMinutes(), vp.getSignedUrlMaxMinutes()));
        Duration target = command.requestedTtl() != null
                ? command.requestedTtl()
                : Duration.ofMinutes(Math.max(1, vp.getSignedUrlExpirationMinutes()));
        if (target.compareTo(minTtl) < 0) {
            target = minTtl;
        } else if (target.compareTo(maxTtl) > 0) {
            target = maxTtl;
        }

        Instant now = clock.instant();
        Instant expiresAt = now.plus(target);
        if (command.hardMaxExpiresAt() != null && command.hardMaxExpiresAt().isBefore(expiresAt)) {
            if (!command.hardMaxExpiresAt().isAfter(now)) {
                throw new BusinessException(ErrorCode.ENROLLMENT_REQUIRED, "Enrollment has already expired");
            }
            expiresAt = command.hardMaxExpiresAt();
        }
        long expiresUnix = expiresAt.getEpochSecond();
        String country = command.allowedCountryCode() != null
                ? command.allowedCountryCode()
                : vp.getDefaultAllowedCountries();
        String normalizedCountry = (country != null && !country.isBlank()) ? country.trim().toUpperCase() : "";
        String token = signPlayback(id, expiresUnix, normalizedCountry);

        String baseUrl = trimTrailingSlash(vp.getLocalBaseUrl());
        String streamUrl = baseUrl + "/api/v1/public/media/videos/" + id + "/stream"
                + "?token=" + token
                + "&expires=" + expiresUnix
                + (!normalizedCountry.isEmpty() ? "&country=" + normalizedCountry : "");

        String viewerVideoKey = viewerVideoKey(command.viewerRef(), id);
        viewerVideoTokens.computeIfAbsent(viewerVideoKey, k -> ConcurrentHashMap.newKeySet()).add(token);
        revokedTokens.remove(token);

        return new PlaybackInfo(PROVIDER_NAME, id, streamUrl, expiresAt, true);
    }

    @Override
    public boolean verifyPlaybackUrl(String streamUrl, String expectedProviderVideoId, Instant atTime) {
        if (streamUrl == null || streamUrl.isBlank()
                || expectedProviderVideoId == null || expectedProviderVideoId.isBlank()
                || atTime == null) {
            return false;
        }
        try {
            URI uri = URI.create(streamUrl.trim());
            String expectedSuffix = "/api/v1/public/media/videos/" + expectedProviderVideoId.trim() + "/stream";
            if (uri.getPath() == null || !uri.getPath().endsWith(expectedSuffix)) {
                return false;
            }
            String query = uri.getRawQuery();
            if (query == null || query.isBlank()) {
                return false;
            }
            String token = null;
            String expiresRaw = null;
            String country = "";
            for (String pair : query.split("&")) {
                int eq = pair.indexOf('=');
                if (eq <= 0) return false;
                String k = pair.substring(0, eq);
                String v = pair.substring(eq + 1);
                if ("token".equals(k)) token = v;
                else if ("expires".equals(k)) expiresRaw = v;
                else if ("country".equals(k)) country = v.trim().toUpperCase();
            }
            return verifyPlaybackToken(expectedProviderVideoId.trim(), token, expiresRaw, country, atTime);
        } catch (Exception ex) {
            return false;
        }
    }

    public boolean verifyPlaybackToken(
            String providerVideoId,
            String token,
            String expiresRaw,
            String country,
            Instant atTime) {
        if (token == null || token.isBlank() || expiresRaw == null || expiresRaw.isBlank() || atTime == null) {
            return false;
        }
        try {
            validateSafeId(providerVideoId);
            long expiresUnix = Long.parseLong(expiresRaw);
            if (atTime.getEpochSecond() >= expiresUnix) {
                return false;
            }
            String normalizedCountry = country != null ? country.trim().toUpperCase() : "";
            String expectedToken = signPlayback(providerVideoId, expiresUnix, normalizedCountry);
            String normalizedToken = token.trim().toLowerCase();
            if (revokedTokens.contains(normalizedToken)) {
                return false;
            }
            return MessageDigest.isEqual(
                    expectedToken.getBytes(StandardCharsets.UTF_8),
                    normalizedToken.getBytes(StandardCharsets.UTF_8)
            );
        } catch (Exception ex) {
            return false;
        }
    }

    @Override
    public MediaSessionRevocationResult revokeViewerSessions(String viewerRef, Collection<String> providerVideoIds) {
        if (viewerRef == null || viewerRef.isBlank() || providerVideoIds == null || providerVideoIds.isEmpty()) {
            return new MediaSessionRevocationResult(PROVIDER_NAME, true, 0, "No active local playback sessions to revoke");
        }
        int count = 0;
        for (String videoId : providerVideoIds) {
            if (videoId == null || videoId.isBlank()) continue;
            Set<String> tokens = viewerVideoTokens.remove(viewerVideoKey(viewerRef.trim(), videoId.trim()));
            if (tokens != null && !tokens.isEmpty()) {
                revokedTokens.addAll(tokens);
                count += tokens.size();
            }
        }
        return new MediaSessionRevocationResult(
                PROVIDER_NAME,
                true,
                count,
                "Local video provider immediately revoked " + count + " signed playback token(s)"
        );
    }

    @Override
    public void delete(String providerVideoId) {
        validateSafeId(providerVideoId);
        states.remove(providerVideoId);
        deleteStoredBinary(providerVideoId);
    }

    @Override
    public VideoArchiveResult archive(String providerVideoId) {
        validateSafeId(providerVideoId);
        LocalAssetState current = states.get(providerVideoId);
        if (current != null) {
            states.put(providerVideoId, new LocalAssetState(
                    providerVideoId,
                    VideoProcessingStatus.ARCHIVED,
                    current.progress(),
                    current.durationSec(),
                    current.sizeBytes(),
                    current.contentType(),
                    current.failureReason()
            ));
        }
        return new VideoArchiveResult(PROVIDER_NAME, providerVideoId, true, clock.instant(), "Archived in local storage");
    }

    @Override
    public boolean verifyWebhookSignature(byte[] rawPayload, String signatureHeader) {
        if (rawPayload == null || rawPayload.length == 0 || signatureHeader == null || signatureHeader.isBlank()) {
            return false;
        }
        String expected = signBytesHmac(rawPayload);
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                signatureHeader.trim().toLowerCase().getBytes(StandardCharsets.UTF_8)
        );
    }

    private Path findStoredFile(String providerVideoId) {
        Path dir = resolveStorageDirectory();
        for (String ext : List.of(".mp4", ".webm")) {
            Path p = dir.resolve(providerVideoId + ext).normalize();
            if (p.startsWith(dir) && Files.isRegularFile(p)) {
                return p;
            }
        }
        throw new BusinessException(ErrorCode.VIDEO_ASSET_NOT_FOUND, "Local video binary file not found");
    }

    private Path resolveStorageDirectory() {
        return Paths.get(appProperties.getVideo().getLocalStoragePath()).toAbsolutePath().normalize();
    }

    private static Path resolveExistingOrTargetFile(Path dir, String providerVideoId, String ext) {
        Path p = dir.resolve(providerVideoId + ext).normalize();
        if (!p.startsWith(dir)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Video storage path escapes root boundary");
        }
        return p;
    }

    private static void validateSafeId(String providerVideoId) {
        if (providerVideoId == null || !SAFE_VIDEO_ID.matcher(providerVideoId.trim()).matches()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid local providerVideoId format");
        }
    }

    private static void safeDelete(Path p) {
        try {
            Files.deleteIfExists(p);
        } catch (IOException ignored) {
        }
    }

    private static String viewerVideoKey(String viewerRef, String providerVideoId) {
        return viewerRef + "|" + providerVideoId;
    }

    private static String trimTrailingSlash(String url) {
        if (url == null || url.isBlank()) {
            return "http://localhost:8080";
        }
        String t = url.trim();
        while (t.endsWith("/")) {
            t = t.substring(0, t.length() - 1);
        }
        return t;
    }

    private String signPlayback(String providerVideoId, long expiresUnix, String country) {
        return signHmac("PLAYBACK|" + providerVideoId + "|" + expiresUnix + "|" + country);
    }

    private String signHmac(String message) {
        return signBytesHmac(message.getBytes(StandardCharsets.UTF_8));
    }

    private String signBytesHmac(byte[] rawBytes) {
        try {
            String secret = appProperties.getVideo().getLocalHmacSecret();
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return LOWER_HEX.formatHex(mac.doFinal(rawBytes));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", ex);
        }
    }

    private record LocalAssetState(
            String providerVideoId,
            VideoProcessingStatus status,
            Integer progress,
            Integer durationSec,
            Long sizeBytes,
            String contentType,
            String failureReason
    ) {
    }
}
