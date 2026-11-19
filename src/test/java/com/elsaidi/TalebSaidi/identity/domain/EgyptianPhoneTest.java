package com.elsaidi.TalebSaidi.identity.domain;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EgyptianPhoneTest {

    @Test
    @DisplayName("ID-002: Normalizes all 4 Egyptian carriers across national and international formats")
    void normalizesAllFourCarriers() {
        // Vodafone (010 / +2010)
        assertThat(PhoneNormalizer.normalize("01012345678")).isEqualTo("+201012345678");
        assertThat(PhoneNormalizer.normalize("+201012345678")).isEqualTo("+201012345678");
        assertThat(PhoneNormalizer.normalize("201012345678")).isEqualTo("+201012345678");
        assertThat(PhoneNormalizer.normalize("00201012345678")).isEqualTo("+201012345678");

        // Etisalat Misr (011 / +2011)
        assertThat(PhoneNormalizer.normalize("01123456789")).isEqualTo("+201123456789");
        assertThat(PhoneNormalizer.normalize("+201123456789")).isEqualTo("+201123456789");
        assertThat(PhoneNormalizer.normalize("201123456789")).isEqualTo("+201123456789");
        assertThat(PhoneNormalizer.normalize("00201123456789")).isEqualTo("+201123456789");

        // Orange Egypt (012 / +2012)
        assertThat(PhoneNormalizer.normalize("01234567890")).isEqualTo("+201234567890");
        assertThat(PhoneNormalizer.normalize("+201234567890")).isEqualTo("+201234567890");
        assertThat(PhoneNormalizer.normalize("201234567890")).isEqualTo("+201234567890");
        assertThat(PhoneNormalizer.normalize("00201234567890")).isEqualTo("+201234567890");

        // WE / Telecom Egypt (015 / +2015)
        assertThat(PhoneNormalizer.normalize("01512345678")).isEqualTo("+201512345678");
        assertThat(PhoneNormalizer.normalize("+201512345678")).isEqualTo("+201512345678");
        assertThat(PhoneNormalizer.normalize("201512345678")).isEqualTo("+201512345678");
        assertThat(PhoneNormalizer.normalize("00201512345678")).isEqualTo("+201512345678");
    }

    @Test
    @DisplayName("ID-002: Strips whitespace, hyphens, periods, and parentheses")
    void stripsSeparatorsAndFormatting() {
        assertThat(PhoneNormalizer.normalize(" 010-1234-5678 ")).isEqualTo("+201012345678");
        assertThat(PhoneNormalizer.normalize("(010) 1234 5678")).isEqualTo("+201012345678");
        assertThat(PhoneNormalizer.normalize("+20 10 1234 5678")).isEqualTo("+201012345678");
        assertThat(PhoneNormalizer.normalize("012.3456.7890")).isEqualTo("+201234567890");
        assertThat(PhoneNormalizer.normalize(" +20 (11) 2345-6789 ")).isEqualTo("+201123456789");
    }

    @Test
    @DisplayName("ID-002: Converts Eastern Arabic-Indic (٠-٩) and Persian (۰-۹) numerals to ASCII")
    void convertsArabicAndPersianDigits() {
        assertThat(PhoneNormalizer.normalize("٠١٠١٢٣٤٥٦٧٨")).isEqualTo("+201012345678");
        assertThat(PhoneNormalizer.normalize("+٢٠١١١٢٣٤٥٦٧٨")).isEqualTo("+201112345678");
        assertThat(PhoneNormalizer.normalize("۰۱۰۱۲۳۴۵۶۷۸")).isEqualTo("+201012345678");
        assertThat(PhoneNormalizer.normalize(" ٠١٥-١٢٣٤-٥٦٧٨ ")).isEqualTo("+201512345678");
    }

    @Test
    @DisplayName("ID-002: Definition of Done - All equivalent representations normalize to the identical canonical string")
    void allEquivalentRepresentationsStoreIdentically() {
        String canonical = "+201012345678";
        String[] variations = {
                "01012345678",
                "+201012345678",
                "201012345678",
                "00201012345678",
                " 010 1234 5678 ",
                "010-1234-5678",
                "(010) 1234 5678",
                "+20 10 1234 5678",
                "٠١٠١٢٣٤٥٦٧٨",
                "+٢٠١٠١٢٣٤٥٦٧٨",
                "۰۱۰۱۲۳۴۵۶۷۸"
        };

        for (String input : variations) {
            assertThat(PhoneNormalizer.normalize(input))
                    .as("Representation '%s' must resolve to canonical '%s'", input, canonical)
                    .isEqualTo(canonical);
        }
    }

    @Test
    @DisplayName("ID-002: Extracts 11-digit national format (01[0125]xxxxxxxx)")
    void normalizeToNationalFormat() {
        assertThat(PhoneNormalizer.normalizeToNational("+201012345678")).isEqualTo("01012345678");
        assertThat(PhoneNormalizer.normalizeToNational("01123456789")).isEqualTo("01123456789");
        assertThat(PhoneNormalizer.normalizeToNational("00201234567890")).isEqualTo("01234567890");
        assertThat(PhoneNormalizer.normalizeToNational("٠١٥١٢٣٤٥٦٧٨")).isEqualTo("01512345678");
    }

    @Test
    @DisplayName("ID-002: Accurately detects Egyptian mobile network operators (MNOs)")
    void detectsCarriersCorrectly() {
        assertThat(PhoneNormalizer.detectCarrier("01012345678")).isEqualTo(EgyptianCarrier.VODAFONE);
        assertThat(PhoneNormalizer.detectCarrier("+201123456789")).isEqualTo(EgyptianCarrier.ETISALAT);
        assertThat(PhoneNormalizer.detectCarrier("201234567890")).isEqualTo(EgyptianCarrier.ORANGE);
        assertThat(PhoneNormalizer.detectCarrier("00201512345678")).isEqualTo(EgyptianCarrier.WE);

        assertThat(PhoneNormalizer.findCarrier("01012345678")).contains(EgyptianCarrier.VODAFONE);
        assertThat(PhoneNormalizer.findCarrier("invalid-number")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "01312345678", // Non-existent mobile carrier 013
            "01412345678", // Non-existent mobile carrier 014
            "01612345678", // Non-existent mobile carrier 016
            "01712345678", // Non-existent mobile carrier 017
            "01812345678", // Non-existent mobile carrier 018
            "01912345678", // Non-existent mobile carrier 019
            "0223456789",  // Cairo Landline (10 digits)
            "035432109",   // Alex Landline (9 digits)
            "0882345678",  // Assiut Landline
            "+12025550123", // US International number
            "+447911123456", // UK International number
            "+966501234567", // KSA International number
            "0101234567",   // Too short (10 digits)
            "010123456789", // Too long (12 digits)
            "0101234abcd",  // Contains alphabet letters
            "0101234@#$%",  // Contains invalid special characters
            "1234567",      // Short arbitrary digits
            "",             // Empty
            "   "           // Whitespace only
    })
    @DisplayName("ID-002: Rejects invalid carriers, landlines, foreign numbers, wrong lengths, and non-digits")
    void rejectsInvalidNumbers(String invalidPhone) {
        assertThat(PhoneNormalizer.isValid(invalidPhone)).isFalse();

        assertThatThrownBy(() -> PhoneNormalizer.normalize(invalidPhone))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    @DisplayName("ID-002: Rejects null phone input with VALIDATION_FAILED")
    void rejectsNullInput() {
        assertThat(PhoneNormalizer.isValid(null)).isFalse();

        assertThatThrownBy(() -> PhoneNormalizer.normalize(null))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    @DisplayName("ID-002: Masks middle 4 digits in logs for PII privacy protection (D-012, D-018)")
    void masksMiddleDigitsForPrivacy() {
        // E.164
        assertThat(PhoneNormalizer.mask("+201012345678")).isEqualTo("+2010****5678");
        assertThat(PhoneNormalizer.mask("+201199998888")).isEqualTo("+2011****8888");

        // National
        assertThat(PhoneNormalizer.mask("01012345678")).isEqualTo("010****5678");
        assertThat(PhoneNormalizer.mask("01234567890")).isEqualTo("012****7890");

        // Arabic-Indic
        assertThat(PhoneNormalizer.mask("٠١٠١٢٣٤٥٦٧٨")).isEqualTo("010****5678");

        // International without plus
        assertThat(PhoneNormalizer.mask("201012345678")).isEqualTo("2010****5678");

        // International with 00
        assertThat(PhoneNormalizer.mask("00201012345678")).isEqualTo("002010****5678");

        // Safe null/blank handling
        assertThat(PhoneNormalizer.mask(null)).isEqualTo("***");
        assertThat(PhoneNormalizer.mask("")).isEqualTo("***");
        assertThat(PhoneNormalizer.mask("   ")).isEqualTo("***");
        assertThat(PhoneNormalizer.maskSafe(null)).isEqualTo("***");
    }

    @Test
    @DisplayName("ID-002: PhoneNumber Value Object guarantees toString() masking and carrier properties")
    void phoneNumberValueObjectEnforcesMaskingAndIntegrity() {
        PhoneNumber phone = PhoneNumber.of("01012345678");

        assertThat(phone.e164()).isEqualTo("+201012345678");
        assertThat(phone.national()).isEqualTo("01012345678");
        assertThat(phone.carrier()).isEqualTo(EgyptianCarrier.VODAFONE);
        assertThat(phone.carrier().getDisplayName()).isEqualTo("Vodafone Egypt");
        assertThat(phone.masked()).isEqualTo("+2010****5678");

        // Crucial security test: toString() MUST NOT leak cleartext phone in loggers!
        assertThat(phone.toString())
                .isEqualTo("+2010****5678")
                .doesNotContain("1234");
    }
}
