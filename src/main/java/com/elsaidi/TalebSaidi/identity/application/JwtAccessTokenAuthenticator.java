package com.elsaidi.TalebSaidi.identity.application;

import com.elsaidi.TalebSaidi.common.exception.BusinessException;
import com.elsaidi.TalebSaidi.common.security.AccessTokenAuthenticator;
import com.elsaidi.TalebSaidi.common.security.AuthenticatedUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Optional;

/**
 * Identity-module implementation of the shared {@link AccessTokenAuthenticator} port.
 */
@Component
@RequiredArgsConstructor
public class JwtAccessTokenAuthenticator implements AccessTokenAuthenticator {

    private final JwtTokenService jwtTokenService;

    @Override
    public Optional<AuthenticatedUser> authenticate(String bearerToken) {
        try {
            JwtClaims claims = jwtTokenService.verify(bearerToken, Instant.now());
            return Optional.of(new AuthenticatedUser(claims.userId(), claims.role(), claims.sessionId()));
        } catch (BusinessException ex) {
            return Optional.empty();
        }
    }
}
