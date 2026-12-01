package com.elsaidi.TalebSaidi.identity.infrastructure;

import com.elsaidi.TalebSaidi.identity.domain.User;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.identity.domain.UserStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID>, JpaSpecificationExecutor<User> {

    Optional<User> findByPhone(String phone);

    long countByRoleAndStatus(UserRole role, UserStatus status);

    Optional<User> findByEmailIgnoreCase(String email);

    Optional<User> findByActiveSessionId(UUID activeSessionId);

    boolean existsByPhone(String phone);

    boolean existsByEmailIgnoreCase(String email);

    List<User> findAllByRoleAndStatus(UserRole role, UserStatus status);

    @EntityGraph(attributePaths = "studentProfile")
    Optional<User> findWithProfileById(UUID id);

    @EntityGraph(attributePaths = "studentProfile")
    Optional<User> findWithProfileByPhone(String phone);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE refresh_tokens SET revoked_at = :now WHERE user_id = :userId AND revoked_at IS NULL", nativeQuery = true)
    int revokeActiveRefreshTokens(@Param("userId") UUID userId, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE users SET active_session_id = NULL WHERE id = :userId", nativeQuery = true)
    int clearActiveSessionById(@Param("userId") UUID userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM User u WHERE u.id = :userId")
    Optional<User> findByIdForUpdate(@Param("userId") UUID userId);

    @Query("SELECT u.activeSessionId FROM User u WHERE u.id = :userId AND u.status = com.elsaidi.TalebSaidi.identity.domain.UserStatus.ACTIVE")
    Optional<UUID> findActiveSessionIdIfActive(@Param("userId") UUID userId);

    List<User> findAllByIdIn(Collection<UUID> ids);

    @Query("""
            SELECT u FROM User u
            WHERE u.id IN :ids
              AND (
                  LOWER(u.fullName) LIKE :namePattern
                  OR (:matchExactPhone = true AND u.phone = :normalizedPhone)
                  OR (:matchDigits = true AND u.phone LIKE :digitsPattern)
              )
            """)
    List<User> searchUsersByIdsAndTerm(
            @Param("ids") Collection<UUID> ids,
            @Param("namePattern") String namePattern,
            @Param("matchExactPhone") boolean matchExactPhone,
            @Param("normalizedPhone") String normalizedPhone,
            @Param("matchDigits") boolean matchDigits,
            @Param("digitsPattern") String digitsPattern);

    @EntityGraph(attributePaths = "studentProfile")
    @Query("""
            SELECT u FROM User u
            WHERE u.role = com.elsaidi.TalebSaidi.identity.domain.UserRole.STUDENT
              AND u.status <> com.elsaidi.TalebSaidi.identity.domain.UserStatus.DELETED
              AND (
                  LOWER(u.fullName) LIKE LOWER(CONCAT('%', :term, '%'))
                  OR u.phone = :normalizedPhone
                  OR u.phone LIKE CONCAT('%', :term, '%')
              )
            ORDER BY u.createdAt DESC
            """)
    List<User> searchStudents(
            @Param("term") String term,
            @Param("normalizedPhone") String normalizedPhone,
            Pageable pageable);
}
