package com.elsaidi.TalebSaidi.identity.api;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Jakarta Bean Validation constraint validating that a target string is a valid Egyptian mobile phone number.
 * <p>
 * Enforces Egyptian NTRA numbering rules:
 * <ul>
 *     <li>Vodafone Egypt: {@code 010} / {@code +2010}</li>
 *     <li>Etisalat Misr: {@code 011} / {@code +2011}</li>
 *     <li>Orange Egypt: {@code 012} / {@code +2012}</li>
 *     <li>WE (Telecom Egypt): {@code 015} / {@code +2015}</li>
 * </ul>
 * Rejects non-Egyptian numbers, landlines (e.g. {@code 02...}, {@code 03...}), invalid mobile prefixes (e.g. {@code 013...}),
 * and incorrect digit counts.
 */
@Documented
@Constraint(validatedBy = EgyptianPhoneValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.METHOD, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface EgyptianPhone {

    String message() default "رقم الهاتف غير صالح. يجب أن يكون رقم هاتف محمول مصري صحيح تابع للشبكات المعتمدة (010, 011, 012, 015)";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    /**
     * When {@code false}, {@code null} or blank strings pass validation (useful for optional parent phone numbers).
     * Defaults to {@code true}.
     */
    boolean required() default true;
}
