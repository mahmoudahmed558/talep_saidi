package com.elsaidi.TalebSaidi.teacherspace.infrastructure;

import com.elsaidi.TalebSaidi.teacherspace.domain.TeacherProfile;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface TeacherProfileRepository extends JpaRepository<TeacherProfile, UUID> {

    Optional<TeacherProfile> findBySlug(String slug);

    boolean existsBySlug(String slug);

    boolean existsByUserId(UUID userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM TeacherProfile t WHERE t.userId = :userId")
    Optional<TeacherProfile> findByUserIdForUpdate(@Param("userId") UUID userId);

    @Query("SELECT t.userId FROM TeacherProfile t WHERE t.status = com.elsaidi.TalebSaidi.teacherspace.domain.TeacherStatus.ACTIVE AND LOWER(t.subject) LIKE LOWER(CONCAT('%', :subject, '%'))")
    java.util.List<UUID> findActiveTeacherIdsBySubject(@Param("subject") String subject);

    @Query("SELECT t.userId FROM TeacherProfile t WHERE t.status = com.elsaidi.TalebSaidi.teacherspace.domain.TeacherStatus.ACTIVE")
    java.util.List<UUID> findAllActiveTeacherIds();

    @Query("SELECT t FROM TeacherProfile t WHERE t.userId IN :userIds AND t.status = com.elsaidi.TalebSaidi.teacherspace.domain.TeacherStatus.ACTIVE")
    java.util.List<TeacherProfile> findActiveTeachersByIds(@Param("userIds") java.util.Collection<UUID> userIds);
}
