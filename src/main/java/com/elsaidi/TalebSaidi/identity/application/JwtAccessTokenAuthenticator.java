package com.elsaidi.TalebSaidi.identity.application;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.security.AccessTokenAuthenticator;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Optional;

/**
 * Identity-module implementation of the shared {@link AccessTokenAuthenticator} port (ID-008, ID-010).
 * Verifies both JWT cryptographic validity AND that {@code claims.sessionId()} matches the user's live
 * {@code active_session_id} (Redis read-through cache backed by PostgreSQL source of truth).
 */
@Component
@RequiredArgsConstructor
public class JwtAccessTokenAuthenticator implements AccessTokenAuthenticator {

    private final JwtTokenService jwtTokenService;
    private final ActiveSessionStore activeSessionStore;

    @Override
    public Optional<AuthenticatedUser> authenticate(String bearerToken) {
        try {
            JwtClaims claims = jwtTokenService.verify(bearerToken, Instant.now());
            if (!activeSessionStore.isSessionActive(claims.userId(), claims.sessionId())) {
                return Optional.empty();
            }
            return Optional.of(new AuthenticatedUser(claims.userId(), claims.role(), claims.sessionId()));
        } catch (BusinessException ex) {
            return Optional.empty();
        }
    }
}
