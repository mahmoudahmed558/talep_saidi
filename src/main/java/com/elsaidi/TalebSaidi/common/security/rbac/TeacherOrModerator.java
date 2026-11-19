package com.elsaidi.TalebSaidi.common.security.rbac;

import org.springframework.security.access.prepost.PreAuthorize;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Allows {@code TEACHER} and {@code MODERATOR} roles operating within a teacher space (ID-011).
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@PreAuthorize("hasAnyRole('TEACHER', 'MODERATOR')")
public @interface TeacherOrModerator {
}
