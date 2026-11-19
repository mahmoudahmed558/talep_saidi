package com.elsaidi.TalebSaidi.identity.domain;

/**
 * Primary platform roles mapped directly to {@code users.role} in V001__identity.sql.
 * Note: {@link #PARENT} is reserved in schema and functionally deferred to M2 (D-011).
 */
public enum UserRole {
    SUPER_ADMIN,
    SUPPORT,
    TEACHER,
    MODERATOR,
    STUDENT,
    PARENT
}
