package com.elsaidi.TalebSaidi.identity.api;

import com.elsaidi.TalebSaidi.common.security.SupportPermission;

import java.util.Set;
import java.util.UUID;

/**
 * Exposes the bounded operational scope of an authenticated {@code SUPPORT} or {@code SUPER_ADMIN} actor (TEN-007).
 */
public record SupportScopeView(
        UUID actorUserId,
        String actorRole,
        Set<SupportPermission> grantedPermissions,
        Set<String> forbiddenAreas
) {
}
