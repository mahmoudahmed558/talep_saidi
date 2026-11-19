package com.elsaidi.TalebSaidi.identity.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.identity.api.OtpIssueResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OtpChallengeDomainTest {

    private static final String SECRET = "test_hmac_secret_key_for_otp_2026";

    @Test
    @DisplayName("ID-003: OtpCodeHasher generates numeric codes and context-bound 64-char HMAC-SHA256 digests")
    void codeHasherGeneratesAndVerifiesContextBoundHmac() {
        String code = OtpCodeHasher.generateNumericCode(6);
        assertThat(code).matches("^[0-9]{6}$");

        String phone = "+201012345678";
        String hash = OtpCodeHasher.hash(phone, OtpPurpose.REGISTER, "482910", SECRET);

        assertThat(hash)
                .hasSize(64)
                .matches("^[0-9a-f]{64}$")
                .doesNotContain("482910");

        // Matches exact code and Arabic-Indic equivalent
        assertThat(OtpCodeHasher.matches(hash, phone, OtpPurpose.REGISTER, "482910", SECRET)).isTrue();
        assertThat(OtpCodeHasher.matches(hash, phone, OtpPurpose.REGISTER, " ٤٨٢٩١٠ ", SECRET)).isTrue();

        // Context-binding: fails if wrong code, wrong phone, or wrong purpose
        assertThat(OtpCodeHasher.matches(hash, phone, OtpPurpose.REGISTER, "482911", SECRET)).isFalse();
        assertThat(OtpCodeHasher.matches(hash, "+201112345678", OtpPurpose.REGISTER, "482910", SECRET)).isFalse();
        assertThat(OtpCodeHasher.matches(hash, phone, OtpPurpose.RESET_PASSWORD, "482910", SECRET)).isFalse();
        assertThat(OtpCodeHasher.matches(hash, phone, OtpPurpose.REGISTER, "invalid", SECRET)).isFalse();
    }

    @Test
    @DisplayName("ID-003: OtpCodeHasher rejects blank or non-numeric candidate codes")
    void codeHasherRejectsInvalidCandidateFormat() {
        assertThatThrownBy(() -> OtpCodeHasher.normalizeCandidateCode(null))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.OTP_INVALID_OR_EXPIRED);

        assertThatThrownBy(() -> OtpCodeHasher.normalizeCandidateCode("12ab56"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.OTP_INVALID_OR_EXPIRED);
    }

    @Test
    @DisplayName("ID-003: OtpChallenge domain invariants enforce expiry, attempt exhaustion, and single consumption")
    void challengeDomainStateInvariants() {
        Instant t0 = Instant.parse("2026-11-19T12:00:00Z");
        Instant expiresAt = t0.plusSeconds(300);
        String hash = OtpCodeHasher.hash("+201012345678", OtpPurpose.REGISTER, "123456", SECRET);

        OtpChallenge challenge = OtpChallenge.create("01012345678", OtpPurpose.REGISTER, hash, t0, expiresAt);

        assertThat(challenge.getPhone()).isEqualTo("+201012345678");
        assertThat(challenge.isConsumed()).isFalse();
        assertThat(challenge.isExpired(t0.plusSeconds(299))).isFalse();
        assertThat(challenge.isExpired(expiresAt)).isTrue();
        assertThat(challenge.isExpired(expiresAt.plusSeconds(1))).isTrue();

        for (int i = 1; i <= 4; i++) {
            assertThat(challenge.incrementAttempts()).isEqualTo(i);
            assertThat(challenge.isExhausted(5)).isFalse();
        }
        assertThat(challenge.incrementAttempts()).isEqualTo(5);
        assertThat(challenge.isExhausted(5)).isTrue();

        Instant consumedAt = t0.plusSeconds(30);
        challenge.markConsumed(consumedAt);
        assertThat(challenge.isConsumed()).isTrue();
        assertThat(challenge.getConsumedAt()).isEqualTo(consumedAt);

        assertThatThrownBy(() -> challenge.markConsumed(consumedAt.plusSeconds(5)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("ID-003: OtpChallenge and OtpIssueResult toString() never leak plaintext OTP or full phone in logs")
    void toStringMasksPhoneAndNeverLeaksCode() {
        Instant t0 = Instant.parse("2026-11-19T12:00:00Z");
        String secretCode = "918273";
        String hash = OtpCodeHasher.hash("+201012345678", OtpPurpose.REGISTER, secretCode, SECRET);

        OtpChallenge challenge = OtpChallenge.create("01012345678", OtpPurpose.REGISTER, hash, t0, t0.plusSeconds(300));
        OtpIssueResult result = new OtpIssueResult(
                UUID.randomUUID(),
                "+201012345678",
                OtpPurpose.REGISTER,
                secretCode,
                t0,
                t0.plusSeconds(300),
                60
        );

        assertThat(challenge.toString())
                .contains("+2010****5678")
                .doesNotContain("12345678")
                .doesNotContain(secretCode)
                .doesNotContain(hash);

        assertThat(result.toString())
                .contains("+2010****5678")
                .contains("plainCode='******'")
                .doesNotContain("12345678")
                .doesNotContain(secretCode);
    }
}
