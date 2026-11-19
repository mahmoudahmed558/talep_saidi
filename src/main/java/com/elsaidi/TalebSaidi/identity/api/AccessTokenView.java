package com.elsaidi.TalebSaidi.identity.api;

import java.time.Instant;

/**
 * Public access-token view returned to clients. The refresh token is never part of any response body
 * (it travels only in an HttpOnly cookie).
 */
public record AccessTokenView(
        String accessToken,
        String tokenType,
        Instant expiresAt,
        long expiresInSeconds
) {
    @Override
    public String toString() {
        return "AccessTokenView{accessToken='******', tokenType='" + tokenType + "', expiresAt=" + expiresAt + '}';
    }
}
