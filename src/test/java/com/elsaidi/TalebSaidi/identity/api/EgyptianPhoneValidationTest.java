package com.elsaidi.TalebSaidi.identity.api;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class EgyptianPhoneValidationTest {

    private static Validator validator;

    @BeforeAll
    static void setUpValidator() {
        ValidatorFactory factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    record SampleRegistrationRequest(
            @EgyptianPhone
            String studentPhone,

            @EgyptianPhone(required = false)
            String parentPhone
    ) {
    }

    @Test
    @DisplayName("ID-002: Valid required student phone and valid parent phone pass validation")
    void validPhonesPassValidation() {
        SampleRegistrationRequest request = new SampleRegistrationRequest(
                "01012345678",
                "01123456789"
        );

        Set<ConstraintViolation<SampleRegistrationRequest>> violations = validator.validate(request);
        assertThat(violations).isEmpty();
    }

    @Test
    @DisplayName("ID-002: Formatted and Arabic-Indic numerals pass Bean Validation")
    void formattedAndArabicNumeralsPassValidation() {
        SampleRegistrationRequest request = new SampleRegistrationRequest(
                " +20 (12) 3456-7890 ",
                "٠١٥١٢٣٤٥٦٧٨"
        );

        Set<ConstraintViolation<SampleRegistrationRequest>> violations = validator.validate(request);
        assertThat(violations).isEmpty();
    }

    @Test
    @DisplayName("ID-002: Optional phone field permits null or blank values")
    void optionalPhonePermitsNullOrBlank() {
        SampleRegistrationRequest requestWithNullParent = new SampleRegistrationRequest(
                "01012345678",
                null
        );
        assertThat(validator.validate(requestWithNullParent)).isEmpty();

        SampleRegistrationRequest requestWithBlankParent = new SampleRegistrationRequest(
                "01012345678",
                "   "
        );
        assertThat(validator.validate(requestWithBlankParent)).isEmpty();
    }

    @Test
    @DisplayName("ID-002: Invalid required student phone fails validation with descriptive Arabic error")
    void invalidRequiredPhoneFailsValidation() {
        SampleRegistrationRequest invalidCarrier = new SampleRegistrationRequest(
                "01312345678", // Invalid carrier 013
                null
        );

        Set<ConstraintViolation<SampleRegistrationRequest>> violations = validator.validate(invalidCarrier);
        assertThat(violations).hasSize(1);
        ConstraintViolation<SampleRegistrationRequest> violation = violations.iterator().next();
        assertThat(violation.getPropertyPath().toString()).isEqualTo("studentPhone");
        assertThat(violation.getMessage()).contains("010, 011, 012, 015");
    }

    @Test
    @DisplayName("ID-002: Null or blank required student phone fails validation")
    void nullOrBlankRequiredPhoneFailsValidation() {
        SampleRegistrationRequest nullPhone = new SampleRegistrationRequest(null, null);
        Set<ConstraintViolation<SampleRegistrationRequest>> nullViolations = validator.validate(nullPhone);
        assertThat(nullViolations).hasSize(1);
        assertThat(nullViolations.iterator().next().getPropertyPath().toString()).isEqualTo("studentPhone");

        SampleRegistrationRequest blankPhone = new SampleRegistrationRequest("   ", null);
        Set<ConstraintViolation<SampleRegistrationRequest>> blankViolations = validator.validate(blankPhone);
        assertThat(blankViolations).hasSize(1);
    }

    @Test
    @DisplayName("ID-002: Invalid optional parent phone fails validation if a non-blank invalid value is provided")
    void invalidOptionalPhoneFailsValidationWhenProvided() {
        SampleRegistrationRequest invalidParent = new SampleRegistrationRequest(
                "01012345678",
                "0223456789" // Landline not allowed
        );

        Set<ConstraintViolation<SampleRegistrationRequest>> violations = validator.validate(invalidParent);
        assertThat(violations).hasSize(1);
        assertThat(violations.iterator().next().getPropertyPath().toString()).isEqualTo("parentPhone");
    }
}
