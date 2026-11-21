package com.elsaidi.TalebSaidi.common.security;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.exception.ErrorCode;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Central multi-tenant isolation & granular permission guard exposed as Spring bean {@code "scope"}
 * for both declarative {@code @PreAuthorize("@scope.canManage(#teacherId, 'CONTENT_WRITE')")}
 * and programmatic defense-in-depth checks inside Application Services (TEN-003, TEN-004, final.pdf §9.4 p. 64).
 *
 * <p><strong>Trust boundary:</strong> Never accepts a {@code teacherId} from client headers, query params,
 * or request bodies without validating it strictly against the server-resolved {@code effectiveTeacherId}
 * derived from the verified {@link AuthenticatedUser} principal and live database state.</p>
 */
@Component("scope")
public class TeacherScope {

    private final TeacherScopeResolver resolver;

    public TeacherScope(TeacherScopeResolver resolver) {
        this.resolver = Objects.requireNonNull(resolver, "resolver must not be null");
    }

    /**
     * Evaluates 3-layer authorization (RBAC + Tenant Ownership + Live Granular Permission) for {@code teacherId}.
     * Used directly in {@code @PreAuthorize("@scope.canManage(#teacherId, 'CONTENT_WRITE')")}.
     *
     * <p>Fail-closed: an invalid or misspelled permission key throws {@link BusinessException}
     * ({@link ErrorCode#INVALID_PERMISSION_KEY}) instead of silently failing or granting.</p>
     */
    public boolean canManage(UUID teacherId, String permission) {
        StaffPermission perm = StaffPermission.fromKey(permission);
        if (teacherId == null) {
            return false;
        }
        return currentAuthenticatedUser()
                .map(user -> resolver.canManage(user, teacherId, perm))
                .orElse(false);
    }

    /**
     * Evaluates whether the caller has {@code permission} inside their own active effective teacher space.
     * Convenient for {@code /api/v1/teacher/**} endpoints where {@code teacherId} is derived server-side.
     */
    public boolean canManageCurrentSpace(String permission) {
        StaffPermission perm = StaffPermission.fromKey(permission);
        return currentAuthenticatedUser()
                .flatMap(user -> resolver.resolveActiveEffectiveTeacherId(user)
                        .map(tid -> resolver.canManage(user, tid, perm)))
                .orElse(false);
    }

    /**
     * Evaluates whether the caller is the active owner {@code TEACHER} or an active bound {@code MODERATOR}
     * of their own active effective teacher space.
     */
    public boolean canAccessCurrentSpace() {
        return currentAuthenticatedUser()
                .flatMap(user -> resolver.resolveActiveEffectiveTeacherId(user)
                        .map(tid -> resolver.canAccessSpace(user, tid)))
                .orElse(false);
    }

    /**
     * Evaluates whether the caller is the active owner {@code TEACHER} or an active bound {@code MODERATOR}
     * of {@code teacherId}'s space.
     */
    public boolean canAccessSpace(UUID teacherId) {
        if (teacherId == null) {
            return false;
        }
        return currentAuthenticatedUser()
                .map(user -> resolver.canAccessSpace(user, teacherId))
                .orElse(false);
    }

    /**
     * Returns the trusted, active {@code effectiveTeacherId} for the current request, strictly derived
     * from {@link TenantContext} (populated by {@link TeacherScopeFilter}) with live fallback to
     * {@link SecurityContextHolder}. Throws {@code 403 TENANT_ACCESS_DENIED} if absent or suspended.
     */
    public UUID requireEffectiveTeacherId() {
        UUID fromContext = TenantContext.getTenantId();
        if (fromContext != null) {
            return fromContext;
        }
        return currentAuthenticatedUser()
                .flatMap(resolver::resolveActiveEffectiveTeacherId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.TENANT_ACCESS_DENIED,
                        "Active teacher space scope is required for this operation"));
    }

    /**
     * Returns the current authenticated {@link AuthenticatedUser} if present in {@link SecurityContextHolder}.
     */
    public Optional<AuthenticatedUser> currentAuthenticatedUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) {
            return Optional.empty();
        }
        if (auth.getPrincipal() instanceof AuthenticatedUser user) {
            return Optional.of(user);
        }
        return Optional.empty();
    }

    /**
     * Defense-in-depth assertion verifying that a loaded resource's {@code teacherId} matches the caller's
     * trusted {@code effectiveTeacherId}. Throws {@code 403 TENANT_ACCESS_DENIED (SEC-003)} on mismatch.
     */
    public void assertSameTenant(UUID resourceTeacherId) {
        UUID effectiveTeacherId = requireEffectiveTeacherId();
        if (resourceTeacherId == null || !effectiveTeacherId.equals(resourceTeacherId)) {
            throw new BusinessException(
                    ErrorCode.TENANT_ACCESS_DENIED,
                    "Cross-tenant access to another teacher's resource is strictly prohibited");
        }
    }

    /**
     * Anti-IDOR stealth assertion (final.pdf §9.4 p. 65): verifies resource ownership and throws
     * {@code 404 RESOURCE_NOT_FOUND} when a caller attempts to access another teacher's resource ID,
     * preventing existence disclosure across tenants.
     */
    public void assertOwnedOrNotFound(UUID resourceTeacherId, String notFoundMessage) {
        UUID effectiveTeacherId = requireEffectiveTeacherId();
        if (resourceTeacherId == null || !effectiveTeacherId.equals(resourceTeacherId)) {
            throw new BusinessException(
                    ErrorCode.RESOURCE_NOT_FOUND,
                    notFoundMessage != null ? notFoundMessage : ErrorCode.RESOURCE_NOT_FOUND.getDefaultMessage());
        }
    }

    /**
     * Defense-in-depth guard rejecting any client-supplied {@code teacherId} (from path, query, or body)
     * that does not strictly match the server-resolved {@code effectiveTeacherId}.
     */
    public void assertRequestTeacherIdMatches(UUID clientSuppliedTeacherId) {
        if (clientSuppliedTeacherId == null) {
            return;
        }
        UUID effectiveTeacherId = requireEffectiveTeacherId();
        if (!effectiveTeacherId.equals(clientSuppliedTeacherId)) {
            throw new BusinessException(
                    ErrorCode.TENANT_ACCESS_DENIED,
                    "Supplied teacherId does not match the authenticated tenant scope");
        }
    }

    /**
     * Programmatic service-layer permission check within the caller's own active teacher space.
     * Throws {@code 403 TENANT_ACCESS_DENIED} if no active space, or {@code 403 STAFF_PERMISSION_DENIED}
     * if the moderator lacks {@code permission}.
     */
    public UUID requirePermission(StaffPermission permission) {
        Objects.requireNonNull(permission, "permission must not be null");
        UUID effectiveTeacherId = requireEffectiveTeacherId();
        requirePermission(effectiveTeacherId, permission);
        return effectiveTeacherId;
    }

    /**
     * Programmatic service-layer permission check for a specific {@code teacherId}.
     */
    public void requirePermission(UUID teacherId, StaffPermission permission) {
        Objects.requireNonNull(permission, "permission must not be null");
        assertSameTenant(teacherId);
        AuthenticatedUser user = currentAuthenticatedUser()
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        if (!resolver.canManage(user, teacherId, permission)) {
            throw new BusinessException(
                    ErrorCode.STAFF_PERMISSION_DENIED,
                    "Missing required permission: " + permission.name());
        }
    }

    /**
     * Returns the live effective permission set for the currently authenticated actor.
     */
    public Set<StaffPermission> getEffectivePermissions() {
        return currentAuthenticatedUser()
                .map(resolver::resolveEffectivePermissions)
                .orElse(Collections.emptySet());
    }
}
