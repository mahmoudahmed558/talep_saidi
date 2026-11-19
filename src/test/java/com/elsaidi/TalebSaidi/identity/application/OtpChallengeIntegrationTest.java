package com.elsaidi.TalebSaidi.identity.application;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.api.OtpIssueResult;
import com.elsaidi.TalebSaidi.identity.api.OtpVerificationView;
import com.elsaidi.TalebSaidi.identity.domain.OtpChallenge;
import com.elsaidi.TalebSaidi.identity.domain.OtpPurpose;
import com.elsaidi.TalebSaidi.identity.infrastructure.OtpChallengeRepository;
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

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@EnabledIf("isPostgres18Available")
class OtpChallengeIntegrationTest {

    private static Postgres18TestServer postgres;

    @Autowired
    private OtpChallengeService otpChallengeService;

    @Autowired
    private OtpChallengeRepository otpChallengeRepository;

    private Instant baseTime;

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
    void resetClock() {
        baseTime = Instant.parse("2026-11-19T15:00:00Z");
        otpChallengeService.setClock(Clock.fixed(baseTime, ZoneOffset.UTC));
    }

    private void advanceClock(Duration duration) {
        baseTime = baseTime.plus(duration);
        otpChallengeService.setClock(Clock.fixed(baseTime, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("ID-003: Stores HMAC-SHA256 hash (never plaintext) in PostgreSQL and consumes challenge on verification")
    void storesHashAndConsumesOnValidVerification() {
        OtpIssueResult issued = otpChallengeService.issueChallenge("01012340101", OtpPurpose.REGISTER);

        assertThat(issued.challengeId()).isNotNull();
        assertThat(issued.normalizedPhone()).isEqualTo("+201012340101");
        assertThat(issued.plainCode()).matches("^[0-9]{6}$");
        assertThat(issued.expiresAt()).isEqualTo(baseTime.plus(Duration.ofMinutes(5)));

        // Inspect persisted entity in PostgreSQL 18.6
        OtpChallenge persisted = otpChallengeRepository.findById(issued.challengeId()).orElseThrow();
        assertThat(persisted.getCodeHash())
                .hasSize(64)
                .matches("^[0-9a-f]{64}$")
                .isNotEqualTo(issued.plainCode());
        assertThat(persisted.getAttempts()).isZero();
        assertThat(persisted.getConsumedAt()).isNull();

        advanceClock(Duration.ofSeconds(25));

        // Verify using formatted local phone
        OtpVerificationView verified = otpChallengeService.verifyChallenge(
                " 010-1234-0101 ",
                OtpPurpose.REGISTER,
                issued.plainCode()
        );

        assertThat(verified.challengeId()).isEqualTo(issued.challengeId());
        assertThat(verified.consumedAt()).isEqualTo(baseTime);

        OtpChallenge afterConsume = otpChallengeRepository.findById(issued.challengeId()).orElseThrow();
        assertThat(afterConsume.isConsumed()).isTrue();
        assertThat(afterConsume.getConsumedAt()).isEqualTo(baseTime);
    }

    @Test
    @DisplayName("ID-003: Expired OTP challenge is rejected even when the correct code is submitted")
    void expiredChallengeIsRejected() {
        OtpIssueResult issued = otpChallengeService.issueChallenge("01112340102", OtpPurpose.RESET_PASSWORD);

        // Advance clock past the 5-minute expiration window
        advanceClock(Duration.ofMinutes(5).plusSeconds(1));

        assertThatThrownBy(() -> otpChallengeService.verifyChallenge(
                "01112340102",
                OtpPurpose.RESET_PASSWORD,
                issued.plainCode()
        ))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.OTP_INVALID_OR_EXPIRED);

        OtpChallenge unconsumed = otpChallengeRepository.findById(issued.challengeId()).orElseThrow();
        assertThat(unconsumed.isConsumed()).isFalse();
    }

    @Test
    @DisplayName("ID-003: Resend enforces 60s cooldown and supersedes prior unconsumed challenge")
    void resendCooldownAndSupersedingPriorChallenge() {
        OtpIssueResult first = otpChallengeService.issueChallenge("01212340103", OtpPurpose.REGISTER);

        // Attempt resend within 60s cooldown (after 20s) -> rejected with OTP_RATE_LIMITED
        advanceClock(Duration.ofSeconds(20));
        assertThatThrownBy(() -> otpChallengeService.issueChallenge("+201212340103", OtpPurpose.REGISTER))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.OTP_RATE_LIMITED);

        // Advance past 60s total cooldown -> resend allowed
        advanceClock(Duration.ofSeconds(41));
        OtpIssueResult second = otpChallengeService.issueChallenge("01212340103", OtpPurpose.REGISTER);
        assertThat(second.challengeId()).isNotEqualTo(first.challengeId());

        // First challenge must be expired in PostgreSQL
        OtpChallenge firstAfterResend = otpChallengeRepository.findById(first.challengeId()).orElseThrow();
        assertThat(firstAfterResend.isExpired(baseTime)).isTrue();

        // If second happened to generate a different code, verify first code fails; then verify second succeeds
        if (!first.plainCode().equals(second.plainCode())) {
            assertThatThrownBy(() -> otpChallengeService.verifyChallenge(
                    "01212340103",
                    OtpPurpose.REGISTER,
                    first.plainCode()
            ))
                    .isInstanceOf(BusinessException.class);
        }

        OtpVerificationView verifiedSecond = otpChallengeService.verifyChallenge(
                "01212340103",
                OtpPurpose.REGISTER,
                second.plainCode()
        );
        assertThat(verifiedSecond.challengeId()).isEqualTo(second.challengeId());
    }

    @Test
    @DisplayName("ID-003: Brute-force repeated guessing increments attempts in PostgreSQL and locks challenge after 5 failures")
    void repeatedGuessingIncrementsAttemptsAndLocksOutEvenValidCode() {
        OtpIssueResult issued = otpChallengeService.issueChallenge("01512340104", OtpPurpose.REGISTER);
        String wrongCode = issued.plainCode().equals("000000") ? "999999" : "000000";

        // Attempts 1..4 fail with OTP_INVALID_OR_EXPIRED and durably increment attempts in PostgreSQL
        for (int attempt = 1; attempt <= 4; attempt++) {
            assertThatThrownBy(() -> otpChallengeService.verifyChallenge("01512340104", OtpPurpose.REGISTER, wrongCode))
                    .isInstanceOf(BusinessException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.OTP_INVALID_OR_EXPIRED);

            OtpChallenge current = otpChallengeRepository.findById(issued.challengeId()).orElseThrow();
            assertThat(current.getAttempts()).isEqualTo(attempt);
        }

        // Attempt 5 reaches maxAttempts (5) and fails with OTP_RATE_LIMITED
        assertThatThrownBy(() -> otpChallengeService.verifyChallenge("01512340104", OtpPurpose.REGISTER, wrongCode))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.OTP_RATE_LIMITED);

        OtpChallenge exhausted = otpChallengeRepository.findById(issued.challengeId()).orElseThrow();
        assertThat(exhausted.getAttempts()).isEqualTo(5);
        assertThat(exhausted.isConsumed()).isFalse();

        // Attempt 6 with the ACTUAL VALID CODE must STILL be rejected because the challenge is exhausted!
        assertThatThrownBy(() -> otpChallengeService.verifyChallenge("01512340104", OtpPurpose.REGISTER, issued.plainCode()))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.OTP_RATE_LIMITED);

        OtpChallenge stillUnconsumed = otpChallengeRepository.findById(issued.challengeId()).orElseThrow();
        assertThat(stillUnconsumed.isConsumed()).isFalse();
    }

    @Test
    @DisplayName("ID-003: Single-use atomic guarantee under sequential and 10-thread concurrent double-submit on PostgreSQL 18.6")
    void preventsSequentialAndConcurrentDoubleUse() throws Exception {
        OtpIssueResult issued = otpChallengeService.issueChallenge("01012340105", OtpPurpose.REGISTER);

        int threads = 10;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger rejectedCount = new AtomicInteger(0);
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    otpChallengeService.verifyChallenge("01012340105", OtpPurpose.REGISTER, issued.plainCode());
                    successCount.incrementAndGet();
                } catch (BusinessException ex) {
                    if (ex.getErrorCode() == ErrorCode.OTP_INVALID_OR_EXPIRED) {
                        rejectedCount.incrementAndGet();
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }));
        }

        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        for (Future<?> future : futures) {
            future.get(15, TimeUnit.SECONDS);
        }
        pool.shutdownNow();

        // Exactly 1 thread must consume the OTP; all other 9 concurrent threads must be rejected!
        assertThat(successCount.get()).isEqualTo(1);
        assertThat(rejectedCount.get()).isEqualTo(9);

        // Subsequent sequential attempt also rejected
        assertThatThrownBy(() -> otpChallengeService.verifyChallenge("01012340105", OtpPurpose.REGISTER, issued.plainCode()))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.OTP_INVALID_OR_EXPIRED);
    }
}
