package com.elsaidi.TalebSaidi.identity.infrastructure;

import com.elsaidi.TalebSaidi.identity.domain.RefreshToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    /**
     * Atomic single-use claim: exactly one concurrent caller can flip {@code used_at} for an active token.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE refresh_tokens SET used_at = :now "
            + "WHERE token_hash = :hash AND used_at IS NULL AND revoked_at IS NULL AND expires_at > :now",
            nativeQuery = true)
    int markUsedIfActive(@Param("hash") String hash, @Param("now") Instant now);

    /**
     * Revokes the still-live (unused, unrevoked) tokens of a rotation family; the returned count tells
     * whether the family was live.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE refresh_tokens SET revoked_at = :now "
            + "WHERE family_id = :familyId AND revoked_at IS NULL AND used_at IS NULL", nativeQuery = true)
    int revokeLiveTokensInFamily(@Param("familyId") UUID familyId, @Param("now") Instant now);
}
