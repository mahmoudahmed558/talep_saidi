package com.elsaidi.TalebSaidi.identity.infrastructure.sms;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.identity.application.SmsProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * Spring configuration resolving the active {@link SmsProvider} based on {@code app.otp.provider}.
 */
@Configuration
public class SmsProviderConfig {

    @Bean
    @Primary
    public SmsProvider primarySmsProvider(
            AppProperties appProperties,
            MockLoggingSmsProvider mockLoggingSmsProvider,
            HttpSmsProvider httpSmsProvider
    ) {
        String configured = appProperties.getOtp().getProvider();
        if ("http".equalsIgnoreCase(configured)) {
            return httpSmsProvider;
        }
        return mockLoggingSmsProvider;
    }
}
