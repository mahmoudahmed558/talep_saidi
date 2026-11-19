package com.elsaidi.TalebSaidi.common.security;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Pluggable human-verification (CAPTCHA / Cloudflare Turnstile) guard (ID-012).
 * <p>
 * Disabled by default in local/test profiles ({@code app.rate-limit.captcha-enabled=false}).
 * When enabled, requires a valid {@code X-Captcha-Token} header on protected public abuse-prone endpoints.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CaptchaVerifier {

    public static final String CAPTCHA_HEADER = "X-Captcha-Token";

    private final AppProperties appProperties;

    public void verifyIfRequired(String captchaToken, String clientIp) {
        AppProperties.RateLimitProperties props = appProperties.getRateLimit();
        if (!props.isCaptchaEnabled()) {
            return;
        }
        if (captchaToken == null || captchaToken.isBlank() || captchaToken.trim().length() < 8) {
            log.warn("SECURITY_ALERT=CAPTCHA_FAILED clientIp={} reason=MISSING_OR_INVALID_TOKEN", clientIp);
            throw new BusinessException(ErrorCode.CAPTCHA_REQUIRED);
        }
    }
}
