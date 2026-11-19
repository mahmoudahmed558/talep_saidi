package com.elsaidi.TalebSaidi.identity.infrastructure;

import com.elsaidi.TalebSaidi.identity.domain.OtpChallenge;
import com.elsaidi.TalebSaidi.identity.domain.OtpPurpose;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface OtpChallengeRepository extends JpaRepository<OtpChallenge, UUID> {

    Optional<OtpChallenge> findFirstByPhoneAndPurposeOrderByCreatedAtDescIdDesc(String phone, OtpPurpose purpose);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM OtpChallenge c WHERE c.phone = :phone AND c.purpose = :purpose ORDER BY c.createdAt DESC, c.id DESC LIMIT 1")
    Optional<OtpChallenge> findLatestForUpdate(
            @Param("phone") String phone,
            @Param("purpose") OtpPurpose purpose
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE OtpChallenge c SET c.expiresAt = :now WHERE c.phone = :phone AND c.purpose = :purpose AND c.consumedAt IS NULL AND c.expiresAt > :now")
    int expireActiveChallenges(
            @Param("phone") String phone,
            @Param("purpose") OtpPurpose purpose,
            @Param("now") Instant now
    );
}
