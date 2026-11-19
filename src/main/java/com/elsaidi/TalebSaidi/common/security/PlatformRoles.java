package com.elsaidi.TalebSaidi.common.security;

/**
 * Canonical role names shared across Spring Security matchers and method-level RBAC annotations (ID-011).
 * Kept in {@code common.security} so all business modules can enforce RBAC without coupling to {@code identity}.
 */
public final class PlatformRoles {

    public static final String SUPER_ADMIN = "SUPER_ADMIN";
    public static final String SUPPORT = "SUPPORT";
    public static final String TEACHER = "TEACHER";
    public static final String MODERATOR = "MODERATOR";
    public static final String STUDENT = "STUDENT";
    public static final String PARENT = "PARENT";

    private PlatformRoles() {
    }
}
