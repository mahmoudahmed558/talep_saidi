package com.elsaidi.TalebSaidi.common.security;

import java.util.Optional;

/**
 * Port allowing the shared security layer to authenticate bearer access tokens without
 * depending on any business module (implemented by the identity module).
 */
public interface AccessTokenAuthenticator {

    /**
     * @return the authenticated principal, or empty when the token is invalid, tampered or expired
     */
    Optional<AuthenticatedUser> authenticate(String bearerToken);
}
