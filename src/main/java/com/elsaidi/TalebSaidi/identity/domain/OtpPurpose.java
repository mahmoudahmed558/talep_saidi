package com.elsaidi.TalebSaidi.identity.domain;

/**
 * Supported OTP challenge purposes aligned with {@code ck_otp_purpose} in {@code V001__identity.sql}.
 */
public enum OtpPurpose {
    REGISTER,
    RESET_PASSWORD
}
