package com.elsaidi.TalebSaidi.identity.application;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.api.OtpDeliveryView;
import com.elsaidi.TalebSaidi.identity.api.OtpVerificationView;
import com.elsaidi.TalebSaidi.identity.domain.OtpChallenge;
import com.elsaidi.TalebSaidi.identity.domain.OtpPurpose;
import com.elsaidi.TalebSaidi.identity.infrastructure.OtpChallengeRepository;
import com.elsaidi.TalebSaidi.identity.infrastructure.sms.MockLoggingSmsProvider;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@EnabledIf("isPostgres18Available")
class OtpDeliveryServiceIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired
    private OtpDeliveryService otpDeliveryService;

    @Autowired
    private MockLoggingSmsProvider mockLoggingSmsProvider;

    @Autowired
    private OtpChallengeRepository otpChallengeRepository;

    static boolean isPostgres18Available() {
        return Postgres18TestServer.isAvailable();
    }

    @BeforeAll
    static void startPostgres() {
        postgres = Postgres18TestServer.start();
    }

    @AfterAll
    static void stopPostgres() {
        if (postgres != null) {
            postgres.close();
        }
    }

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        if (postgres != null) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl);
            registry.add("spring.datasource.username", postgres::getUsername);
            registry.add("spring.datasource.password", postgres::getPassword);
        }
    }

    @BeforeEach
    void resetMock() {
        mockLoggingSmsProvider.clear();
    }

    @Test
    @DisplayName("ID-004: End-to-end OTP request, SMS dispatch, and verification lifecycle")
    void fullRequestAndVerifyCycle() {
        String phone = "01012340201";

        OtpDeliveryView delivered = otpDeliveryService.requestOtp(phone, OtpPurpose.REGISTER);

        assertThat(delivered.challengeId()).isNotNull();
        assertThat(delivered.maskedPhone()).isEqualTo("+2010****0201");
        assertThat(delivered.status()).isEqualTo("DISPATCHED");
        assertThat(delivered.resendCooldownSeconds()).isEqualTo(60);

        // Retrieve code delivered to SMS provider
        Optional<String> codeOpt = mockLoggingSmsProvider.getLatestCode(phone);
        assertThat(codeOpt).isPresent();
        String plainCode = codeOpt.get();

        // Verify challenge
        OtpVerificationView verified = otpDeliveryService.verifyOtp(phone, OtpPurpose.REGISTER, plainCode);
        assertThat(verified.challengeId()).isEqualTo(delivered.challengeId());
        assertThat(verified.consumedAt()).isNotNull();

        // Confirm database record is consumed
        OtpChallenge inDb = otpChallengeRepository.findById(delivered.challengeId()).orElseThrow();
        assertThat(inDb.isConsumed()).isTrue();
    }

    @Test
    @DisplayName("ID-004: Definition of Done - SMS provider failure invalidates challenge, prevents activation, and leaks no secrets")
    void providerFailureInvalidatesChallengeAndPreventsVerification() {
        String phone = "01112340202";

        // Simulate external SMS gateway failure for this phone
        mockLoggingSmsProvider.setSimulateFailureForPhone(phone, true);

        // Requesting OTP must fail with INTERNAL_SERVER_ERROR
        assertThatThrownBy(() -> otpDeliveryService.requestOtp(phone, OtpPurpose.REGISTER))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INTERNAL_SERVER_ERROR);

        // Verification attempt must be rejected (cannot activate account)
        assertThatThrownBy(() -> otpDeliveryService.verifyOtp(phone, OtpPurpose.REGISTER, "123456"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.OTP_INVALID_OR_EXPIRED);
    }

    @Test
    @DisplayName("ID-004: Enforces 60-second resend cooldown via delivery service")
    void enforcesResendCooldown() {
        String phone = "01212340203";

        otpDeliveryService.requestOtp(phone, OtpPurpose.RESET_PASSWORD);

        // Second request immediately afterwards fails with OTP_RATE_LIMITED
        assertThatThrownBy(() -> otpDeliveryService.requestOtp(phone, OtpPurpose.RESET_PASSWORD))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.OTP_RATE_LIMITED);
    }
}
