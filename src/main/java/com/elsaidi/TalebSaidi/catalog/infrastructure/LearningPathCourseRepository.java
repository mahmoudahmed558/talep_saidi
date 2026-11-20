package com.elsaidi.TalebSaidi.catalog.infrastructure;

import com.elsaidi.TalebSaidi.catalog.domain.LearningPathCourse;
import com.elsaidi.TalebSaidi.catalog.domain.LearningPathCourseId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface LearningPathCourseRepository extends JpaRepository<LearningPathCourse, LearningPathCourseId> {

    @Query("SELECT lpc FROM LearningPathCourse lpc WHERE lpc.id.pathId = :pathId ORDER BY lpc.sortOrder ASC")
    List<LearningPathCourse> findAllByPathIdOrderBySortOrderAsc(@Param("pathId") UUID pathId);

    boolean existsByIdPathIdAndIdCourseId(UUID pathId, UUID courseId);

    int countByIdPathId(UUID pathId);

    @Modifying
    @Query("DELETE FROM LearningPathCourse lpc WHERE lpc.id.pathId = :pathId")
    void deleteAllByPathId(@Param("pathId") UUID pathId);

    @Modifying
    @Query("DELETE FROM LearningPathCourse lpc WHERE lpc.id.pathId = :pathId AND lpc.id.courseId = :courseId")
    void deleteByPathIdAndCourseId(@Param("pathId") UUID pathId, @Param("courseId") UUID courseId);
}
