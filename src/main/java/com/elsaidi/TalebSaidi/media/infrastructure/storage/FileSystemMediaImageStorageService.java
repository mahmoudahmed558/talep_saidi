package com.elsaidi.TalebSaidi.media.infrastructure.storage;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.media.application.MediaImageStorageService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Filesystem-backed implementation of {@link MediaImageStorageService} (Wave 04 — ISS-08, ISS-11.7).
 *
 * <p>Security invariants:
 * <ul>
 *   <li>Strictly validates magic bytes for JPEG, PNG, and WebP; explicitly rejects SVG/XML/HTML/executables.</li>
 *   <li>Enforces byte-size ceiling and pixel dimension ceiling ({@code <= maxImageDimension}) against image bombs.</li>
 *   <li>Re-encodes JPEG and PNG rasters onto fresh {@link BufferedImage} instances, stripping 100% of EXIF/GPS/XMP metadata;
 *       strips non-image RIFF metadata chunks (EXIF/XMP) from WebP files while verifying VP8/VP8L/VP8X dimensions.</li>
 *   <li>Separates {@code public/} media from {@code private/questions/} media enforced by HMAC-SHA256 short-TTL signatures.</li>
 * </ul></p>
 */
@Slf4j
@Service
public class FileSystemMediaImageStorageService implements MediaImageStorageService {

    private static final Pattern SAFE_FILE_NAME = Pattern.compile("^[0-9a-fA-F\\-]{36}\\.(jpg|png|webp)$");
    private static final HexFormat LOWER_HEX = HexFormat.of();

    private final AppProperties appProperties;
    private final Clock clock;

    @Autowired
    public FileSystemMediaImageStorageService(AppProperties appProperties) {
        this(appProperties, Clock.systemUTC());
    }

    public FileSystemMediaImageStorageService(AppProperties appProperties, Clock clock) {
        this.appProperties = Objects.requireNonNull(appProperties, "appProperties must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public StoredImageInfo storePublicImage(
            PublicImageCategory category,
            UUID ownerId,
            byte[] rawBytes,
            String declaredContentType) {
        Objects.requireNonNull(category, "category must not be null");
        Objects.requireNonNull(ownerId, "ownerId must not be null");

        SanitizedImage sanitized = validateAndSanitizeImage(rawBytes, declaredContentType);
        String fileName = UUID.randomUUID() + "." + sanitized.extension;
        String storageKey = "public/" + category.folder() + "/" + ownerId + "/" + fileName;

        writeToDisk(storageKey, sanitized.bytes);
        String publicUrl = "/api/v1/public/media/images/" + category.folder() + "/" + ownerId + "/" + fileName;

        return new StoredImageInfo(
                storageKey,
                sanitized.contentType,
                sanitized.width,
                sanitized.height,
                sanitized.bytes.length,
                publicUrl
        );
    }

    @Override
    public StoredImageInfo storeRestrictedQuestionImage(
            UUID teacherId,
            byte[] rawBytes,
            String declaredContentType) {
        Objects.requireNonNull(teacherId, "teacherId must not be null");

        SanitizedImage sanitized = validateAndSanitizeImage(rawBytes, declaredContentType);
        String fileName = UUID.randomUUID() + "." + sanitized.extension;
        String storageKey = "private/questions/" + teacherId + "/" + fileName;

        writeToDisk(storageKey, sanitized.bytes);
        String signedUrl = signQuestionImageUrl(teacherId, fileName);

        return new StoredImageInfo(
                storageKey,
                sanitized.contentType,
                sanitized.width,
                sanitized.height,
                sanitized.bytes.length,
                signedUrl
        );
    }

    @Override
    public LoadedImageBinary loadPublicImage(String categoryFolder, UUID ownerId, String fileName) {
        PublicImageCategory cat = PublicImageCategory.fromFolder(categoryFolder);
        if (cat == null || ownerId == null || fileName == null || !SAFE_FILE_NAME.matcher(fileName).matches()) {
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Public image not found");
        }
        String key = "public/" + cat.folder() + "/" + ownerId + "/" + fileName;
        return readFromDisk(key, fileName);
    }

    @Override
    public LoadedImageBinary loadRestrictedQuestionImage(
            UUID teacherId,
            String fileName,
            long expiresUnix,
            String signature,
            Instant now) {
        if (teacherId == null || fileName == null || !SAFE_FILE_NAME.matcher(fileName).matches()) {
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Restricted image not found");
        }
        if (signature == null || signature.isBlank()) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED, "Missing restricted media signature");
        }
        Instant checkTime = now != null ? now : clock.instant();
        if (checkTime.getEpochSecond() >= expiresUnix) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED, "Restricted media link has expired");
        }
        String expected = computeQuestionHmac(teacherId, fileName, expiresUnix);
        if (!MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                signature.trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8))) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED, "Invalid restricted media signature");
        }

        String key = "private/questions/" + teacherId + "/" + fileName;
        return readFromDisk(key, fileName);
    }

    @Override
    public String resolveImageUrl(String storageKey) {
        if (storageKey == null || storageKey.isBlank()) {
            return null;
        }
        String trimmed = storageKey.trim();
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://") || trimmed.startsWith("/api/")) {
            return trimmed;
        }
        if (trimmed.startsWith("public/")) {
            // public/{category}/{ownerId}/{fileName}
            String rest = trimmed.substring("public/".length());
            return "/api/v1/public/media/images/" + rest;
        }
        if (trimmed.startsWith("private/questions/")) {
            String rest = trimmed.substring("private/questions/".length());
            int slash = rest.indexOf('/');
            if (slash > 0 && slash + 1 < rest.length()) {
                try {
                    UUID teacherId = UUID.fromString(rest.substring(0, slash));
                    String fileName = rest.substring(slash + 1);
                    if (SAFE_FILE_NAME.matcher(fileName).matches()) {
                        return signQuestionImageUrl(teacherId, fileName);
                    }
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        // Legacy fallback for pre-existing demo/test keys without path traversal
        if (!trimmed.contains("..") && !trimmed.contains("\\")) {
            return "/api/v1/public/media/images/" + trimmed;
        }
        return null;
    }

    @Override
    public void deleteByKeyIfExists(String storageKey) {
        if (storageKey == null || storageKey.isBlank() || storageKey.contains("..") || storageKey.contains("\\")) {
            return;
        }
        try {
            Path p = resolveSafePath(storageKey.trim());
            Files.deleteIfExists(p);
        } catch (Exception ignored) {
        }
    }

    private SanitizedImage validateAndSanitizeImage(byte[] rawBytes, String declaredContentType) {
        if (rawBytes == null || rawBytes.length == 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Image file must not be empty");
        }
        long maxBytes = appProperties.getMedia().getMaxImageSizeBytes();
        if (rawBytes.length > maxBytes) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "Image file exceeds maximum allowed size (" + maxBytes + " bytes)"
            );
        }

        // Explicit SVG rejection on both declared MIME and leading text content
        if (declaredContentType != null && declaredContentType.toLowerCase(Locale.ROOT).contains("svg")) {
            throw new BusinessException(
                    ErrorCode.ATTACHMENT_MIME_SPOOFED,
                    "SVG images are strictly prohibited for security reasons; upload JPEG, PNG, or WebP"
            );
        }
        int headLen = Math.min(rawBytes.length, 256);
        String headAscii = new String(rawBytes, 0, headLen, StandardCharsets.ISO_8859_1).trim().toLowerCase(Locale.ROOT);
        if (headAscii.startsWith("<svg") || headAscii.startsWith("<?xml") || headAscii.contains("<svg")) {
            throw new BusinessException(
                    ErrorCode.ATTACHMENT_MIME_SPOOFED,
                    "SVG/XML payloads are strictly prohibited; upload raster JPEG, PNG, or WebP"
            );
        }

        int maxDim = appProperties.getMedia().getMaxImageDimension();

        // 1. PNG: 89 50 4E 47 0D 0A 1A 0A
        if (rawBytes.length >= 24
                && (rawBytes[0] & 0xFF) == 0x89
                && rawBytes[1] == 0x50
                && rawBytes[2] == 0x4E
                && rawBytes[3] == 0x47
                && rawBytes[4] == 0x0D
                && rawBytes[5] == 0x0A
                && rawBytes[6] == 0x1A
                && rawBytes[7] == 0x0A) {
            return reencodeRaster(rawBytes, "png", "image/png", true, maxDim);
        }

        // 2. JPEG: FF D8 FF
        if (rawBytes.length >= 4
                && (rawBytes[0] & 0xFF) == 0xFF
                && (rawBytes[1] & 0xFF) == 0xD8
                && (rawBytes[2] & 0xFF) == 0xFF) {
            return reencodeRaster(rawBytes, "jpg", "image/jpeg", false, maxDim);
        }

        // 3. WebP: RIFF....WEBP
        if (rawBytes.length >= 30
                && rawBytes[0] == 'R' && rawBytes[1] == 'I' && rawBytes[2] == 'F' && rawBytes[3] == 'F'
                && rawBytes[8] == 'W' && rawBytes[9] == 'E' && rawBytes[10] == 'B' && rawBytes[11] == 'P') {
            return validateAndStripWebp(rawBytes, maxDim);
        }

        throw new BusinessException(
                ErrorCode.ATTACHMENT_MIME_SPOOFED,
                "Unsupported or spoofed image format; only valid JPEG, PNG, and WebP images are allowed"
        );
    }

    private static SanitizedImage reencodeRaster(
            byte[] rawBytes,
            String ext,
            String contentType,
            boolean preserveAlpha,
            int maxDim) {
        try {
            BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(rawBytes));
            if (decoded == null || decoded.getWidth() <= 0 || decoded.getHeight() <= 0) {
                throw new BusinessException(ErrorCode.ATTACHMENT_MIME_SPOOFED, "Corrupted or unreadable raster image");
            }
            if (decoded.getWidth() > maxDim || decoded.getHeight() > maxDim) {
                throw new BusinessException(
                        ErrorCode.VALIDATION_FAILED,
                        "Image dimensions (" + decoded.getWidth() + "x" + decoded.getHeight()
                                + ") exceed maximum allowed " + maxDim + "x" + maxDim
                );
            }
            // Copy pixels onto a clean BufferedImage to strip 100% of EXIF/GPS/XMP/ICC metadata
            int imageType = preserveAlpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
            BufferedImage clean = new BufferedImage(decoded.getWidth(), decoded.getHeight(), imageType);
            Graphics2D g = clean.createGraphics();
            try {
                if (!preserveAlpha) {
                    g.setColor(java.awt.Color.WHITE);
                    g.fillRect(0, 0, decoded.getWidth(), decoded.getHeight());
                }
                g.drawImage(decoded, 0, 0, null);
            } finally {
                g.dispose();
            }

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            String writerFormat = "jpg".equals(ext) ? "jpeg" : "png";
            if (!ImageIO.write(clean, writerFormat, out)) {
                throw new BusinessException(ErrorCode.INTERNAL_SERVER_ERROR, "Image encoder unavailable for " + writerFormat);
            }
            return new SanitizedImage(out.toByteArray(), ext, contentType, clean.getWidth(), clean.getHeight());
        } catch (BusinessException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new BusinessException(ErrorCode.ATTACHMENT_MIME_SPOOFED, "Invalid or corrupted image payload");
        }
    }

    private static SanitizedImage validateAndStripWebp(byte[] rawBytes, int maxDim) {
        String chunkType = new String(rawBytes, 12, 4, StandardCharsets.ISO_8859_1);
        int width;
        int height;
        if ("VP8X".equals(chunkType) && rawBytes.length >= 30) {
            width = 1 + ((rawBytes[24] & 0xFF) | ((rawBytes[25] & 0xFF) << 8) | ((rawBytes[26] & 0xFF) << 16));
            height = 1 + ((rawBytes[27] & 0xFF) | ((rawBytes[28] & 0xFF) << 8) | ((rawBytes[29] & 0xFF) << 16));
        } else if ("VP8 ".equals(chunkType) && rawBytes.length >= 30) {
            if ((rawBytes[23] & 0xFF) != 0x9D || (rawBytes[24] & 0xFF) != 0x01 || (rawBytes[25] & 0xFF) != 0x2A) {
                throw new BusinessException(ErrorCode.ATTACHMENT_MIME_SPOOFED, "Invalid WebP VP8 frame header");
            }
            width = ((rawBytes[26] & 0xFF) | ((rawBytes[27] & 0xFF) << 8)) & 0x3FFF;
            height = ((rawBytes[28] & 0xFF) | ((rawBytes[29] & 0xFF) << 8)) & 0x3FFF;
        } else if ("VP8L".equals(chunkType) && rawBytes.length >= 25) {
            if ((rawBytes[20] & 0xFF) != 0x2F) {
                throw new BusinessException(ErrorCode.ATTACHMENT_MIME_SPOOFED, "Invalid WebP VP8L signature");
            }
            int bits = ByteBuffer.wrap(rawBytes, 21, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
            width = (bits & 0x3FFF) + 1;
            height = ((bits >>> 14) & 0x3FFF) + 1;
        } else {
            throw new BusinessException(ErrorCode.ATTACHMENT_MIME_SPOOFED, "Unsupported or malformed WebP bitstream");
        }

        if (width <= 0 || height <= 0 || width > maxDim || height > maxDim) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_FAILED,
                    "WebP image dimensions (" + width + "x" + height + ") are out of bounds (max " + maxDim + ")"
            );
        }

        // Strip EXIF and XMP RIFF chunks if present
        byte[] stripped = stripWebpMetadataChunks(rawBytes);
        return new SanitizedImage(stripped, "webp", "image/webp", width, height);
    }

    private static byte[] stripWebpMetadataChunks(byte[] rawBytes) {
        ByteArrayOutputStream chunksOut = new ByteArrayOutputStream();
        int offset = 12;
        while (offset + 8 <= rawBytes.length) {
            String fourCc = new String(rawBytes, offset, 4, StandardCharsets.ISO_8859_1);
            int chunkSize = ByteBuffer.wrap(rawBytes, offset + 4, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
            if (chunkSize < 0 || offset + 8L + chunkSize > rawBytes.length) {
                break;
            }
            int padded = chunkSize + (chunkSize % 2);
            if (!"EXIF".equals(fourCc) && !"XMP ".equals(fourCc)) {
                int copyLen = Math.min(8 + padded, rawBytes.length - offset);
                chunksOut.write(rawBytes, offset, copyLen);
            }
            offset += 8 + padded;
        }
        byte[] body = chunksOut.toByteArray();
        ByteBuffer out = ByteBuffer.allocate(12 + body.length).order(ByteOrder.LITTLE_ENDIAN);
        out.put("RIFF".getBytes(StandardCharsets.ISO_8859_1));
        out.putInt(4 + body.length);
        out.put("WEBP".getBytes(StandardCharsets.ISO_8859_1));
        out.put(body);
        return out.array();
    }

    private String signQuestionImageUrl(UUID teacherId, String fileName) {
        long ttlMin = Math.max(1L, appProperties.getMedia().getRestrictedImageTtlMinutes());
        long exp = clock.instant().plus(Duration.ofMinutes(ttlMin)).getEpochSecond();
        String sig = computeQuestionHmac(teacherId, fileName, exp);
        return "/api/v1/public/media/restricted/questions/" + teacherId + "/" + fileName
                + "?expires=" + exp + "&sig=" + sig;
    }

    private String computeQuestionHmac(UUID teacherId, String fileName, long expiresUnix) {
        try {
            String secret = appProperties.getMedia().getHmacSecret();
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String payload = "QIMG|" + teacherId + "|" + fileName + "|" + expiresUnix;
            return LOWER_HEX.formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", ex);
        }
    }

    private void writeToDisk(String relativeKey, byte[] data) {
        Path target = resolveSafePath(relativeKey);
        try {
            Path parent = target.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.write(target, data, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
        } catch (IOException ex) {
            log.error("Failed to store image key '{}': {}", relativeKey, ex.getMessage());
            throw new BusinessException(ErrorCode.INTERNAL_SERVER_ERROR, "Failed to persist uploaded image");
        }
    }

    private LoadedImageBinary readFromDisk(String relativeKey, String fileName) {
        Path target = resolveSafePath(relativeKey);
        if (!Files.isRegularFile(target)) {
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Requested image was not found");
        }
        try {
            byte[] bytes = Files.readAllBytes(target);
            String ct = fileName.endsWith(".png")
                    ? "image/png"
                    : fileName.endsWith(".webp") ? "image/webp" : "image/jpeg";
            return new LoadedImageBinary(bytes, ct);
        } catch (IOException ex) {
            throw new BusinessException(ErrorCode.INTERNAL_SERVER_ERROR, "Failed to read image file");
        }
    }

    private Path resolveSafePath(String relativeKey) {
        if (relativeKey.contains("..") || relativeKey.contains("\\")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid media storage key");
        }
        Path root = Paths.get(appProperties.getMedia().getStoragePath()).toAbsolutePath().normalize();
        Path resolved = root.resolve(relativeKey).normalize();
        if (!resolved.startsWith(root)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Media key escapes storage root");
        }
        return resolved;
    }

    private record SanitizedImage(
            byte[] bytes,
            String extension,
            String contentType,
            int width,
            int height
    ) {
    }
}
