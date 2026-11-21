package com.elsaidi.TalebSaidi.media.api;

import com.elsaidi.TalebSaidi.common.api.ApiResponse;
import com.elsaidi.TalebSaidi.media.application.VideoWebhookProcessingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public inbound webhook callback endpoint for video transcode and encoding status notifications (MED-004).
 *
 * <p><strong>Security invariant:</strong> Public unauthenticated endpoint in Spring Security, strictly
 * verified at the application level via constant-time HMAC-SHA256 signature checking over the exact
 * raw request payload bytes.</p>
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/webhooks/video")
@RequiredArgsConstructor
@Tag(name = "Video Webhook Callback", description = "Asynchronous transcoding status webhooks from video provider")
public class VideoWebhookController {

    private final VideoWebhookProcessingService webhookProcessingService;

    @PostMapping
    @Operation(summary = "Receive transcoding progress/completion status callback from video provider")
    public ResponseEntity<ApiResponse<VideoWebhookProcessingService.WebhookOutcome>> handleVideoWebhook(
            @RequestBody(required = false) byte[] rawPayload,
            @RequestHeader(value = "X-BunnyStream-Signature", required = false) String bunnySignature,
            @RequestHeader(value = "Signature", required = false) String genericSignature,
            @RequestParam(value = "signature", required = false) String querySignature,
            HttpServletRequest request
    ) {
        String effectiveSignature = (bunnySignature != null && !bunnySignature.isBlank())
                ? bunnySignature
                : ((genericSignature != null && !genericSignature.isBlank()) ? genericSignature : querySignature);

        log.debug("Received video webhook from IP={} length={} hasSignature={}",
                request.getRemoteAddr(),
                rawPayload != null ? rawPayload.length : 0,
                effectiveSignature != null);

        VideoWebhookProcessingService.WebhookOutcome outcome =
                webhookProcessingService.processWebhook(rawPayload, effectiveSignature);

        return ResponseEntity.ok(ApiResponse.success("Video webhook processed successfully", outcome));
    }
}
