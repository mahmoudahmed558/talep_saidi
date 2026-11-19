package com.elsaidi.TalebSaidi.identity.application;

import com.elsaidi.TalebSaidi.identity.domain.OtpPurpose;

/**
 * Outbound port for swappable SMS/OTP providers (ID-004, D-004).
 * Implementations include local mock logger, generic HTTP/REST provider, or third-party gateways.
 */
public interface SmsProvider {

    /**
     * Unique identifier of this provider implementation (e.g. "mock", "http").
     */
    String getProviderName();

    /**
     * Dispatches an OTP verification code to the target Egyptian phone number.
     *
     * @param normalizedPhone canonical E.164 Egyptian phone number (e.g., {@code +201012345678})
     * @param plainCode       plain numeric verification code
     * @param purpose         the challenge purpose ({@link OtpPurpose#REGISTER} or {@link OtpPurpose#RESET_PASSWORD})
     * @return structured {@link SmsSendResult} detailing delivery outcome
     */
    SmsSendResult sendOtp(String normalizedPhone, String plainCode, OtpPurpose purpose);
}
