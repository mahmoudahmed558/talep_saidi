package com.elsaidi.TalebSaidi.enrollment.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.enrollment.api.CreatedActivationCodeBatchView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Activation Code Generation, Entropy, HMAC Hashing & Batch Domain Tests (ENR-002)")
class ActivationCodeBatchDomainTest {

    private static final Pattern FORMATTED_CODE_PATTERN =
            Pattern.compile("^[23456789ABCDEFGHJKLMNPQRSTUVWXYZ]{4}(-[23456789ABCDEFGHJKLMNPQRSTUVWXYZ]{4}){3}$");
    private static final String SECRET_A = "test-activation-hmac-secret-alpha-2026";
    private static final String SECRET_B = "test-activation-hmac-secret-beta-2026";

    @Test
    @DisplayName("Generated batch of 2,000 codes is 100% unique, unambiguous Crockford Base32, and covers full alphabet")
    void generatesUniqueHighEntropyCodes() {
        List<String> codes = ActivationCodeGenerator.generateBatch(2000);
        assertThat(codes).hasSize(2000);
        assertThat(new HashSet<>(codes)).hasSize(2000);

        Set<Character> observedChars = new HashSet<>();
        for (String code : codes) {
            assertThat(code).matches(FORMATTED_CODE_PATTERN);
            // Ambiguous chars 0, O, 1, I must never appear
            assertThat(code).doesNotContain("0", "O", "1", "I");
            for (char c : code.replace("-", "").toCharArray()) {
                observedChars.add(c);
            }
        }
        // Over 32,000 random Base32 characters, all 32 alphabet symbols must appear
        assertThat(observedChars).hasSize(ActivationCodeGenerator.ALPHABET.length());
    }

    @Test
    @DisplayName("Normalization handles lowercase, spaces, hyphens, Arabic-Indic numerals, and rejects invalid chars")
    void normalizationRules() {
        String code = "23ab-cd45-ef67-gh89";
        assertThat(ActivationCodeGenerator.normalize(code)).isEqualTo("23ABCD45EF67GH89");
        assertThat(ActivationCodeGenerator.normalize("  23AB  CD45  EF67  GH89 ")).isEqualTo("23ABCD45EF67GH89");
        assertThat(ActivationCodeGenerator.normalize("٢٣AB-CD٤٥-EF٦٧-GH٨٩")).isEqualTo("23ABCD45EF67GH89");

        assertThatThrownBy(() -> ActivationCodeGenerator.normalize("SHORT-CODE"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.ACTIVATION_CODE_INVALID);

        // Ambiguous character 'O' or '0' rejected
        assertThatThrownBy(() -> ActivationCodeGenerator.normalize("0000-AAAA-BBBB-CCCC"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.ACTIVATION_CODE_INVALID);
    }

    @Test
    @DisplayName("HMAC-SHA256 hashing is deterministic, secret-keyed, 64-char hex, and matches normalized variants")
    void hmacHashingIsKeyedAndDeterministic() {
        String code = ActivationCodeGenerator.generateSingle();
        String hash1 = ActivationCodeHasher.hash(code, SECRET_A);
        String hash2 = ActivationCodeHasher.hash(code.toLowerCase().replace("-", " "), SECRET_A);
        String hashDifferentSecret = ActivationCodeHasher.hash(code, SECRET_B);

        assertThat(hash1).hasSize(64).matches("^[0-9a-f]{64}$");
        assertThat(hash1).isEqualTo(hash2);
        assertThat(hash1).isNotEqualTo(hashDifferentSecret);
        assertThat(hash1).doesNotContain(code.replace("-", ""));

        assertThat(ActivationCodeHasher.matches(code, hash1, SECRET_A)).isTrue();
        assertThat(ActivationCodeHasher.matches(code.toLowerCase(), hash1, SECRET_A)).isTrue();
        assertThat(ActivationCodeHasher.matches(code, hash1, SECRET_B)).isFalse();
        assertThat(ActivationCodeHasher.matches(ActivationCodeGenerator.generateSingle(), hash1, SECRET_A)).isFalse();
    }

    @Test
    @DisplayName("ActivationCodeBatch enforces quantity bounds (1..10000), future expiresAt, and note length <= 200")
    void batchInvariants() {
        UUID teacherId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        Instant now = Instant.now();

        ActivationCodeBatch valid = ActivationCodeBatch.create(
                teacherId, courseId, 50, now.plus(30, ChronoUnit.DAYS), "دفعة سنتر أسيوط", teacherId, now);
        assertThat(valid.getQuantity()).isEqualTo(50);
        assertThat(valid.isExpired(now)).isFalse();
        assertThat(valid.isExpired(now.plus(31, ChronoUnit.DAYS))).isTrue();

        assertThatThrownBy(() -> ActivationCodeBatch.create(teacherId, courseId, 0, null, null, teacherId, now))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> ActivationCodeBatch.create(teacherId, courseId, 10001, null, null, teacherId, now))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> ActivationCodeBatch.create(
                teacherId, courseId, 10, now.minus(1, ChronoUnit.MINUTES), null, teacherId, now))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> ActivationCodeBatch.create(
                teacherId, courseId, 10, null, "x".repeat(201), teacherId, now))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    @DisplayName("CreatedActivationCodeBatchView.toString() redacts plaintext codes to prevent log leaks")
    void createdBatchViewRedactsCodesInToString() {
        String sampleCode = ActivationCodeGenerator.generateSingle();
        CreatedActivationCodeBatchView view = new CreatedActivationCodeBatchView(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "فيزياء",
                1, null, null, Instant.now(), true, List.of(sampleCode));

        assertThat(view.toString())
                .contains("[REDACTED count=1]")
                .doesNotContain(sampleCode);
    }
}
