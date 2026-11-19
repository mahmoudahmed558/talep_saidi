package com.elsaidi.TalebSaidi.identity.infrastructure.sms;

import com.elsaidi.TalebSaidi.identity.application.SmsSendResult;
import com.elsaidi.TalebSaidi.identity.domain.OtpPurpose;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MockLoggingSmsProviderTest {

    private MockLoggingSmsProvider provider;

    @BeforeEach
    void setUp() {
        provider = new MockLoggingSmsProvider();
    }

    @Test
    @DisplayName("ID-004: Mock provider dispatches OTP successfully and records in memory for test assertions")
    void dispatchesOtpSuccessfully() {
        String phone = "+201012345678";
        String code = "123456";

        SmsSendResult result = provider.sendOtp(phone, code, OtpPurpose.REGISTER);

        assertThat(result.success()).isTrue();
        assertThat(result.providerName()).isEqualTo("mock");
        assertThat(result.status()).isEqualTo("DELIVERED");
        assertThat(result.maskedPhone()).isEqualTo("+2010****5678");
        assertThat(result.providerMessageId()).startsWith("mock-");

        assertThat(provider.getDispatchCount(phone)).isEqualTo(1);
        assertThat(provider.getLatestCode(phone)).contains("123456");

        // Verify result toString() masks phone and does not leak plain code
        assertThat(result.toString())
                .contains("+2010****5678")
                .doesNotContain("123456");
    }

    @Test
    @DisplayName("ID-004: Simulates provider failure globally and per-phone without raising uncaught exceptions")
    void simulatesProviderFailure() {
        String phone1 = "01012340001";
        String phone2 = "01112340002";

        // Per-phone failure
        provider.setSimulateFailureForPhone(phone1, true);

        SmsSendResult failedResult = provider.sendOtp(phone1, "654321", OtpPurpose.REGISTER);
        assertThat(failedResult.success()).isFalse();
        assertThat(failedResult.status()).isEqualTo("SIMULATED_FAILURE");

        // Other phone continues working
        SmsSendResult successResult = provider.sendOtp(phone2, "112233", OtpPurpose.REGISTER);
        assertThat(successResult.success()).isTrue();

        // Global failure
        provider.setGlobalSimulateFailure(true);
        SmsSendResult globallyFailed = provider.sendOtp(phone2, "445566", OtpPurpose.REGISTER);
        assertThat(globallyFailed.success()).isFalse();

        // Reset
        provider.clear();
        assertThat(provider.sendOtp(phone1, "778899", OtpPurpose.REGISTER).success()).isTrue();
    }
}
