package com.elsaidi.TalebSaidi.media.application;

import java.time.Instant;
import java.util.UUID;

/**
 * Application-layer SPI for validated image uploads (JPEG/PNG/WebP only — SVG strictly forbidden),
 * metadata stripping, public vs restricted storage isolation, and signed URL resolution (Wave 04 — ISS-08, ISS-11.7).
 */
public interface MediaImageStorageService {

    enum PublicImageCategory {
        AVATARS("avatars"),
        COURSE_COVERS("course-covers"),
        LESSON_THUMBNAILS("lesson-thumbnails");

        private final String folder;

        PublicImageCategory(String folder) {
            this.folder = folder;
        }

        public String folder() {
            return folder;
        }

        public static PublicImageCategory fromFolder(String raw) {
            if (raw == null) return null;
            for (PublicImageCategory c : values()) {
                if (c.folder.equalsIgnoreCase(raw.trim())) {
                    return c;
                }
            }
            return null;
        }
    }

    record StoredImageInfo(
            String storageKey,
            String contentType,
            int width,
            int height,
            long sizeBytes,
            String url
    ) {
    }

    record LoadedImageBinary(
            byte[] data,
            String contentType
    ) {
    }

    /**
     * Validates magic bytes (JPEG/PNG/WebP; rejects SVG & spoofed files), enforces max size & pixel dimensions,
     * strips EXIF/metadata via clean raster re-encoding where supported, and stores under {@code public/{category}/{ownerId}/{uuid}.{ext}}.
     */
    StoredImageInfo storePublicImage(PublicImageCategory category, UUID ownerId, byte[] rawBytes, String declaredContentType);

    /**
     * Validates and stores a tenant-scoped restricted question image under {@code private/questions/{teacherId}/{uuid}.{ext}},
     * returning both the opaque storage key and a short-lived HMAC-signed URL.
     */
    StoredImageInfo storeRestrictedQuestionImage(UUID teacherId, byte[] rawBytes, String declaredContentType);

    /**
     * Loads a public image strictly within {@code avatars}, {@code course-covers}, or {@code lesson-thumbnails}.
     */
    LoadedImageBinary loadPublicImage(String categoryFolder, UUID ownerId, String fileName);

    /**
     * Loads a restricted question image ONLY after verifying its short-lived HMAC signature and expiration.
     */
    LoadedImageBinary loadRestrictedQuestionImage(UUID teacherId, String fileName, long expiresUnix, String signature, Instant now);

    /**
     * Builds a short-lived signed relative API URL for a restricted {@code private/questions/...} key,
     * or returns a public relative API URL for a {@code public/...} key (returns {@code null} if blank).
     */
    String resolveImageUrl(String storageKey);

    /**
     * Deletes an existing stored image if present (idempotent).
     */
    void deleteByKeyIfExists(String storageKey);
}
