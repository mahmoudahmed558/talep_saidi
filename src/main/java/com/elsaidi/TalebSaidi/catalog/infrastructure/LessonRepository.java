package com.elsaidi.TalebSaidi.catalog.infrastructure;

import com.elsaidi.TalebSaidi.catalog.domain.CourseStatus;
import com.elsaidi.TalebSaidi.catalog.domain.Lesson;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface LessonRepository extends JpaRepository<Lesson, UUID> {

    List<Lesson> findAllByCourseIdOrderBySectionIdAscSortOrderAscCreatedAtAsc(UUID courseId);

    List<Lesson> findAllByCourseIdAndSectionIdOrderBySortOrderAscCreatedAtAsc(UUID courseId, UUID sectionId);

    Optional<Lesson> findByIdAndCourseId(UUID id, UUID courseId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT l FROM Lesson l WHERE l.id = :id AND l.courseId = :courseId")
    Optional<Lesson> findByIdAndCourseIdForUpdate(@Param("id") UUID id, @Param("courseId") UUID courseId);

    List<Lesson> findAllByCourseIdAndStatusAndDeletedAtIsNullOrderBySortOrderAsc(UUID courseId, CourseStatus status);

    List<Lesson> findAllBySectionIdAndDeletedAtIsNullOrderBySortOrderAscCreatedAtAsc(UUID sectionId);

    long countBySectionId(UUID sectionId);
}
