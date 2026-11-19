package com.elsaidi.TalebSaidi.identity.application;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import com.elsaidi.TalebSaidi.identity.infrastructure.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PasswordHashingTest {

    private PasswordHashService passwordHashService;

    @BeforeEach
    void setUp() {
        AppProperties appProperties = new AppProperties();
        appProperties.getSecurity().getPassword().setBcryptStrength(12);
        UserRepository mockRepo = Mockito.mock(UserRepository.class);
        passwordHashService = new PasswordHashService(new BCryptPasswordEncoder(12), appProperties, mockRepo);
    }

    @Test
    @DisplayName("ID-007: Hashes passwords with BCrypt cost >= 12, unique salts, and 60-char output")
    void hashesWithBcryptCost12AndUniqueSalts() {
        String raw = "SaidiStudent#2026";
        String hash1 = passwordHashService.hash(raw);
        String hash2 = passwordHashService.hash(raw);

        assertThat(hash1)
                .hasSize(60)
                .startsWith("$2a$12$")
                .doesNotContain(raw)
                .isNotEqualTo(hash2);

        assertThat(passwordHashService.matches(raw, hash1)).isTrue();
        assertThat(passwordHashService.matches(raw, hash2)).isTrue();
        assertThat(passwordHashService.matches("WrongPass#2026", hash1)).isFalse();
        assertThat(passwordHashService.matches(raw, "!DELETED!")).isFalse();
    }

    @Test
    @DisplayName("ID-007: Detects lower-cost hashes (e.g. cost 10) for transparent rehash while maintaining verification compatibility")
    void detectsLowerCostHashForRehash() {
        BCryptPasswordEncoder legacyCost10 = new BCryptPasswordEncoder(10);
        String legacyHash = legacyCost10.encode("LegacyPassword123");

        // Verification still works for legacy hash
        assertThat(passwordHashService.matches("LegacyPassword123", legacyHash)).isTrue();
        // Needs rehash to upgrade to cost 12
        assertThat(passwordHashService.needsRehash(legacyHash)).isTrue();

        // Cost-12 hash does NOT need rehash
        String currentHash = passwordHashService.hash("LegacyPassword123");
        assertThat(passwordHashService.needsRehash(currentHash)).isFalse();
    }

    @Test
    @DisplayName("ID-007: Enforces password length (8..72 chars) and 72-byte UTF-8 boundary")
    void enforcesPasswordPolicyAnd72ByteLimit() {
        assertThatThrownBy(() -> passwordHashService.hash(null))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> passwordHashService.hash("short7"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> passwordHashService.hash("a".repeat(73)))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);

        // 40 Arabic characters = 80 UTF-8 bytes (> 72-byte BCrypt limit despite length <= 72 chars)
        String multiByteOverflow = "أ".repeat(40);
        assertThatThrownBy(() -> passwordHashService.hash(multiByteOverflow))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);
    }
}
