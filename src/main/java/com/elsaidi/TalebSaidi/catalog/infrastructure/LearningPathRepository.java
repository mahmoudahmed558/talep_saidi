package com.elsaidi.TalebSaidi.catalog.infrastructure;

import com.elsaidi.TalebSaidi.catalog.domain.CourseStatus;
import com.elsaidi.TalebSaidi.catalog.domain.LearningPath;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface LearningPathRepository extends JpaRepository<LearningPath, UUID> {

    Optional<LearningPath> findByIdAndTeacherId(UUID id, UUID teacherId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT lp FROM LearningPath lp WHERE lp.id = :id AND lp.teacherId = :teacherId")
    Optional<LearningPath> findByIdAndTeacherIdForUpdate(@Param("id") UUID id, @Param("teacherId") UUID teacherId);

    @Query("""
            SELECT lp FROM LearningPath lp
            WHERE lp.teacherId = :teacherId
              AND (:status IS NULL OR lp.status = :status)
            """)
    Page<LearningPath> findScopedPaths(
            @Param("teacherId") UUID teacherId,
            @Param("status") CourseStatus status,
            Pageable pageable);

    @Query("""
            SELECT lp FROM LearningPath lp
            WHERE lp.status = com.elsaidi.TalebSaidi.catalog.domain.CourseStatus.PUBLISHED
              AND (:teacherId IS NULL OR lp.teacherId = :teacherId)
              AND (lp.teacherId IN :allowedTeacherIds)
            """)
    Page<LearningPath> findPublicPublishedPaths(
            @Param("teacherId") UUID teacherId,
            @Param("allowedTeacherIds") Collection<UUID> allowedTeacherIds,
            Pageable pageable);

    Optional<LearningPath> findByIdAndStatus(UUID id, CourseStatus status);
}
