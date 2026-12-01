package com.elsaidi.TalebSaidi.media.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.media.application.LocalVideoStreamingService;
import com.elsaidi.TalebSaidi.media.application.MediaImageStorageService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Signed local video upload/Range-streaming and segregated public vs restricted image delivery controller
 * (Wave 04 — ISS-05B, ISS-08, ISS-11.7).
 */
@RestController
@RequestMapping("/api/v1/public/media")
@RequiredArgsConstructor
@Tag(name = "Media Delivery & Local Video Streaming", description = "Signed HTTP 206 video streaming, signed local uploads, and image delivery")
public class PublicMediaController {

    private final LocalVideoStreamingService localVideoStreamingService;
    private final MediaImageStorageService mediaImageStorageService;

    @PutMapping("/videos/{providerVideoId}/upload")
    @Operation(summary = "Stream raw video bytes for a signed local direct-PUT upload ticket")
    public ResponseEntity<ApiResponse<VideoAssetView>> uploadLocalVideoBinary(
            @PathVariable String providerVideoId,
            @RequestParam("expires") long expires,
            @RequestParam("sig") String signature,
            @RequestHeader(value = HttpHeaders.CONTENT_TYPE, required = false) String contentType,
            HttpServletRequest request) throws IOException {
        VideoAssetView view = localVideoStreamingService.receiveBinaryUpload(
                providerVideoId,
                expires,
                signature,
                contentType,
                request.getInputStream()
        );
        return ResponseEntity.ok(ApiResponse.success("Video uploaded and validated successfully", view));
    }

    @RequestMapping(value = "/videos/{providerVideoId}/stream", method = {RequestMethod.GET, RequestMethod.HEAD})
    @Operation(summary = "Stream local video with short-lived token verification and RFC 9110 HTTP 206 Range support")
    public ResponseEntity<byte[]> streamLocalVideo(
            @PathVariable String providerVideoId,
            @RequestParam("token") String token,
            @RequestParam("expires") String expires,
            @RequestParam(value = "country", required = false, defaultValue = "") String country,
            @RequestHeader(value = HttpHeaders.RANGE, required = false) String rangeHeader,
            HttpServletRequest request) {
        boolean headOnly = "HEAD".equalsIgnoreCase(request.getMethod());
        LocalVideoStreamingService.StreamSliceResponse slice = localVideoStreamingService.resolveStreamSlice(
                providerVideoId, token, expires, country, rangeHeader, headOnly);

        if (slice.unsatisfiableRange()) {
            return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
                    .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                    .header(HttpHeaders.CONTENT_RANGE, "bytes */" + slice.totalSizeBytes())
                    .cacheControl(CacheControl.noStore().mustRevalidate())
                    .build();
        }

        HttpStatus status = slice.partialContent() ? HttpStatus.PARTIAL_CONTENT : HttpStatus.OK;
        long contentLength = slice.endInclusive() - slice.startInclusive() + 1L;
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore().mustRevalidate())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.parseMediaType(slice.contentType()))
                .contentLength(contentLength);

        if (slice.partialContent()) {
            builder.header(
                    HttpHeaders.CONTENT_RANGE,
                    "bytes " + slice.startInclusive() + "-" + slice.endInclusive() + "/" + slice.totalSizeBytes()
            );
        }

        return builder.body(headOnly ? null : slice.data());
    }

    @GetMapping("/images/{category}/{ownerId}/{fileName:.+}")
    @Operation(summary = "Serve sanitized public images (avatars, course-covers, lesson-thumbnails only)")
    public ResponseEntity<byte[]> getPublicImage(
            @PathVariable String category,
            @PathVariable UUID ownerId,
            @PathVariable String fileName) {
        MediaImageStorageService.LoadedImageBinary img =
                mediaImageStorageService.loadPublicImage(category, ownerId, fileName);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofHours(24)).cachePublic())
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "default-src 'none'; img-src 'self'")
                .contentType(MediaType.parseMediaType(img.contentType()))
                .contentLength(img.data().length)
                .body(img.data());
    }

    @GetMapping("/restricted/questions/{teacherId}/{fileName:.+}")
    @Operation(summary = "Serve restricted question image strictly gated by short-lived HMAC signature")
    public ResponseEntity<byte[]> getRestrictedQuestionImage(
            @PathVariable UUID teacherId,
            @PathVariable String fileName,
            @RequestParam("expires") long expires,
            @RequestParam("sig") String signature) {
        MediaImageStorageService.LoadedImageBinary img =
                mediaImageStorageService.loadRestrictedQuestionImage(teacherId, fileName, expires, signature, Instant.now());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore().mustRevalidate())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "default-src 'none'; img-src 'self'")
                .contentType(MediaType.parseMediaType(img.contentType()))
                .contentLength(img.data().length)
                .body(img.data());
    }
}
