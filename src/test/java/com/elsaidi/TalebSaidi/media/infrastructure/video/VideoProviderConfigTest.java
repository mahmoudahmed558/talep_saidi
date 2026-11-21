package com.elsaidi.TalebSaidi.media.infrastructure.video;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.media.application.VideoProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("VideoProviderConfig Resolution & Secret Protection Tests (MED-002)")
class VideoProviderConfigTest {

    @Test
    @DisplayName("MED-002: Resolves MockVideoProvider when app.video.provider=mock")
    void resolvesMockProviderByDefault() {
        AppProperties props = new AppProperties();
        props.getVideo().setProvider("mock");

        MockVideoProvider mock = new MockVideoProvider(props);
        BunnyStreamVideoProvider bunny = new BunnyStreamVideoProvider(props);
        VideoProviderConfig config = new VideoProviderConfig();

        VideoProvider resolved = config.primaryVideoProvider(props, mock, bunny);
        assertThat(resolved).isSameAs(mock);
        assertThat(resolved.getProviderName()).isEqualTo("mock");
    }

    @Test
    @DisplayName("MED-002: Resolves BunnyStreamVideoProvider when app.video.provider=bunny with complete config")
    void resolvesBunnyProviderWhenConfigured() {
        AppProperties props = new AppProperties();
        props.getVideo().setProvider("bunny");
        props.getVideo().getBunny().setLibraryId("816383");
        props.getVideo().getBunny().setApiKey("secret-api-1");
        props.getVideo().getBunny().setReadOnlyApiKey("secret-ro-2");
        props.getVideo().getBunny().setTokenAuthKey("secret-tok-3");
        props.getVideo().getBunny().setCdnHostname("vz-test.b-cdn.net");

        MockVideoProvider mock = new MockVideoProvider(props);
        BunnyStreamVideoProvider bunny = new BunnyStreamVideoProvider(props);
        VideoProviderConfig config = new VideoProviderConfig();

        VideoProvider resolved = config.primaryVideoProvider(props, mock, bunny);
        assertThat(resolved).isSameAs(bunny);
        assertThat(resolved.getProviderName()).isEqualTo("bunny");
    }

    @Test
    @DisplayName("MED-002: Fails fast on incomplete Bunny config without leaking other configured secrets")
    void failsFastWhenBunnyConfigIncompleteWithoutLeakingSecrets() {
        AppProperties props = new AppProperties();
        props.getVideo().setProvider("bunny");
        props.getVideo().getBunny().setLibraryId("816383");
        props.getVideo().getBunny().setApiKey("already-set-secret-value");
        // Missing tokenAuthKey and cdnHostname

        MockVideoProvider mock = new MockVideoProvider(props);
        BunnyStreamVideoProvider bunny = new BunnyStreamVideoProvider(props);
        VideoProviderConfig config = new VideoProviderConfig();

        assertThatThrownBy(() -> config.primaryVideoProvider(props, mock, bunny))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("BUNNY_STREAM_TOKEN_KEY")
                .hasMessageContaining("BUNNY_STREAM_CDN_HOST")
                .hasMessageNotContaining("already-set-secret-value");
    }

    @Test
    @DisplayName("MED-002: Fails fast on unknown app.video.provider value")
    void failsFastOnUnknownProvider() {
        AppProperties props = new AppProperties();
        props.getVideo().setProvider("unknown-vendor");

        VideoProviderConfig config = new VideoProviderConfig();
        assertThatThrownBy(() -> config.primaryVideoProvider(props, new MockVideoProvider(props), new BunnyStreamVideoProvider(props)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Unsupported app.video.provider");
    }

    @Test
    @DisplayName("MED-002: BunnyProperties.toString() masks all secret keys")
    void bunnyPropertiesToStringRedactsAllSecrets() {
        AppProperties.VideoProperties.BunnyProperties bunny = new AppProperties.VideoProperties.BunnyProperties();
        bunny.setLibraryId("816383");
        bunny.setApiKey("raw-rw-key-999");
        bunny.setReadOnlyApiKey("raw-ro-key-888");
        bunny.setTokenAuthKey("raw-tok-key-777");
        bunny.setCdnHostname("vz-test.b-cdn.net");

        String rendered = bunny.toString();
        assertThat(rendered)
                .contains("816383")
                .contains("[REDACTED]")
                .doesNotContain("raw-rw-key-999")
                .doesNotContain("raw-ro-key-888")
                .doesNotContain("raw-tok-key-777");
    }
}
