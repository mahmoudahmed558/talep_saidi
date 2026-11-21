package com.elsaidi.TalebSaidi.learning.infrastructure;

import com.elsaidi.TalebSaidi.learning.domain.LessonProgress;
import com.elsaidi.TalebSaidi.learning.domain.LessonProgressId;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface LessonProgressRepository extends JpaRepository<LessonProgress, LessonProgressId> {

    /**
     * Race-free PostgreSQL upsert skeleton guaranteeing composite PK {@code (student_id, lesson_id)}
     * never fails under concurrent first progress updates (LRN-001).
     */
    @Modifying
    @Query(value = """
            INSERT INTO lesson_progress (student_id, lesson_id, last_position_sec, watched_sec, views_used, updated_at)
            VALUES (:studentId, :lessonId, 0, 0, 0, :now)
            ON CONFLICT (student_id, lesson_id) DO NOTHING
            """, nativeQuery = true)
    void ensureRowExists(
            @Param("studentId") UUID studentId,
            @Param("lessonId") UUID lessonId,
            @Param("now") Instant now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT lp FROM LessonProgress lp WHERE lp.id.studentId = :studentId AND lp.id.lessonId = :lessonId")
    Optional<LessonProgress> findByStudentIdAndLessonIdForUpdate(
            @Param("studentId") UUID studentId,
            @Param("lessonId") UUID lessonId);

    Optional<LessonProgress> findByIdStudentIdAndIdLessonId(UUID studentId, UUID lessonId);

    List<LessonProgress> findAllByIdStudentIdAndIdLessonIdIn(UUID studentId, Collection<UUID> lessonIds);
}
