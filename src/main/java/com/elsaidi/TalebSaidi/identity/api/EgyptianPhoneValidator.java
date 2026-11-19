package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.identity.domain.PhoneNormalizer;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

/**
 * Validator implementation for {@link EgyptianPhone}.
 */
public class EgyptianPhoneValidator implements ConstraintValidator<EgyptianPhone, String> {

    private boolean required;

    @Override
    public void initialize(EgyptianPhone constraintAnnotation) {
        this.required = constraintAnnotation.required();
    }

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        if (value == null || value.isBlank()) {
            return !required;
        }
        return PhoneNormalizer.isValid(value);
    }
}
