package com.elsaidi.TalebSaidi.media.infrastructure.video;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.media.application.VideoProvider;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import java.util.ArrayList;
import java.util.List;

/**
 * Spring configuration selecting the active {@link VideoProvider} adapter based on {@code app.video.provider}
 * with fail-fast secret validation (MED-002, ADR-006).
 */
@Slf4j
@Configuration
public class VideoProviderConfig {

    @Bean
    @Primary
    public VideoProvider primaryVideoProvider(
            AppProperties appProperties,
            MockVideoProvider mockVideoProvider,
            BunnyStreamVideoProvider bunnyStreamVideoProvider
    ) {
        String configured = appProperties.getVideo().getProvider();
        if (BunnyStreamVideoProvider.PROVIDER_NAME.equalsIgnoreCase(configured)) {
            validateBunnyConfiguration(appProperties.getVideo().getBunny());
            log.info("[VIDEO_CONFIG] Active VideoProvider resolved to: bunny (libraryId={}, cdnHost={})",
                    appProperties.getVideo().getBunny().getLibraryId(),
                    appProperties.getVideo().getBunny().getCdnHostname());
            return bunnyStreamVideoProvider;
        }
        if (MockVideoProvider.PROVIDER_NAME.equalsIgnoreCase(configured)) {
            log.info("[VIDEO_CONFIG] Active VideoProvider resolved to: mock");
            return mockVideoProvider;
        }
        throw new IllegalStateException("Unsupported app.video.provider value: '" + configured
                + "'. Supported values are 'bunny' and 'mock'.");
    }

    static void validateBunnyConfiguration(AppProperties.VideoProperties.BunnyProperties bunny) {
        List<String> missing = new ArrayList<>();
        if (isBlank(bunny.getLibraryId())) {
            missing.add("app.video.bunny.library-id (BUNNY_STREAM_LIBRARY_ID)");
        }
        if (isBlank(bunny.getApiKey())) {
            missing.add("app.video.bunny.api-key (BUNNY_STREAM_API_KEY)");
        }
        if (isBlank(bunny.getTokenAuthKey())) {
            missing.add("app.video.bunny.token-auth-key (BUNNY_STREAM_TOKEN_KEY)");
        }
        if (isBlank(bunny.getCdnHostname())) {
            missing.add("app.video.bunny.cdn-hostname (BUNNY_STREAM_CDN_HOST)");
        }
        if (!missing.isEmpty()) {
            // Never log or embed any configured secret values in the failure message
            throw new IllegalStateException("Incomplete Bunny Stream configuration. Missing required properties: "
                    + String.join(", ", missing));
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
