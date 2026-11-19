package com.elsaidi.TalebSaidi.identity.api;

import java.util.UUID;

/**
 * Response of a successful token refresh. The rotated refresh token is delivered only via the HttpOnly cookie.
 */
public record RefreshResponse(
        UUID userId,
        UUID sessionId,
        AccessTokenView accessToken
) {
}
