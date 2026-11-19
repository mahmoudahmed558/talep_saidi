package com.elsaidi.TalebSaidi.common.security.rbac;

import org.springframework.security.access.prepost.PreAuthorize;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Restricts access strictly to {@code TEACHER} (e.g., content publication and teacher-owned billing/settings) (ID-011).
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@PreAuthorize("hasRole('TEACHER')")
public @interface TeacherOnly {
}
