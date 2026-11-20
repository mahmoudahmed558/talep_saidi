package com.elsaidi.TalebSaidi.catalog.infrastructure;

import com.elsaidi.TalebSaidi.catalog.domain.CourseSection;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface CourseSectionRepository extends JpaRepository<CourseSection, UUID> {

    List<CourseSection> findAllByCourseIdOrderBySortOrderAscCreatedAtAsc(UUID courseId);

    Optional<CourseSection> findByIdAndCourseId(UUID id, UUID courseId);

    long countByCourseId(UUID courseId);

    @Query(value = "SELECT EXISTS (SELECT 1 FROM lessons WHERE section_id = :sectionId AND course_id = :courseId)", nativeQuery = true)
    boolean hasLinkedLessons(@Param("sectionId") UUID sectionId, @Param("courseId") UUID courseId);
}
