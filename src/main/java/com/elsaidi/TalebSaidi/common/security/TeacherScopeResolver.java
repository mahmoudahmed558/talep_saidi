package com.elsaidi.TalebSaidi.common.security;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * SPI port in {@code common.security} implemented by the {@code teacherspace} module to keep
 * {@code common} completely decoupled from business modules while enabling cross-module tenant
 * isolation and live permission evaluation (TEN-003, TEN-004).
 */
public interface TeacherScopeResolver {

    /**
     * Resolves the active {@code effectiveTeacherId} for an authenticated {@code TEACHER} or {@code MODERATOR}.
     * Returns empty if the role does not own/belong to a teacher space, or if the teacher space or staff
     * membership is suspended/missing.
     */
    Optional<UUID> resolveActiveEffectiveTeacherId(AuthenticatedUser user);

    /**
     * Evaluates in real-time against persistent storage whether {@code user} may perform {@code permission}
     * within {@code teacherId}'s active tenant space.
     */
    boolean canManage(AuthenticatedUser user, UUID teacherId, StaffPermission permission);

    /**
     * Evaluates whether {@code user} belongs to {@code teacherId}'s active tenant space (either as owner
     * {@code TEACHER} or as an active bound {@code MODERATOR}).
     */
    boolean canAccessSpace(AuthenticatedUser user, UUID teacherId);

    /**
     * Returns the live set of {@link StaffPermission} held by {@code user} in their active teacher space
     * (all 7 for an active {@code TEACHER}, granted rows for an active {@code MODERATOR}, empty otherwise).
     */
    Set<StaffPermission> resolveEffectivePermissions(AuthenticatedUser user);
}
