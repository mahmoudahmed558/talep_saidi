package com.elsaidi.TalebSaidi.catalog.infrastructure;

import com.elsaidi.TalebSaidi.catalog.domain.Course;
import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.catalog.domain.CourseStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface CourseRepository extends JpaRepository<Course, UUID> {

    Optional<Course> findByIdAndTeacherId(UUID id, UUID teacherId);

    java.util.List<Course> findAllByTeacherId(UUID teacherId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Course c WHERE c.id = :id AND c.teacherId = :teacherId")
    Optional<Course> findByIdAndTeacherIdForUpdate(@Param("id") UUID id, @Param("teacherId") UUID teacherId);

    boolean existsByTeacherIdAndSlug(UUID teacherId, String slug);

    boolean existsByTeacherIdAndSlugAndIdNot(UUID teacherId, String slug, UUID id);

    @Query("""
            SELECT c FROM Course c
            WHERE c.teacherId = :teacherId
              AND (:status IS NULL OR c.status = :status)
              AND (:gradeLevel IS NULL OR c.gradeLevel = :gradeLevel)
            ORDER BY c.createdAt DESC
            """)
    Page<Course> findScopedCourses(
            @Param("teacherId") UUID teacherId,
            @Param("status") CourseStatus status,
            @Param("gradeLevel") CourseGradeLevel gradeLevel,
            Pageable pageable);

    @Query("""
            SELECT c FROM Course c
            WHERE c.status = com.elsaidi.TalebSaidi.catalog.domain.CourseStatus.PUBLISHED
              AND c.adminSuspendedAt IS NULL
              AND (:gradeLevel IS NULL OR c.gradeLevel = :gradeLevel)
              AND (:teacherId IS NULL OR c.teacherId = :teacherId)
              AND (c.teacherId IN :allowedTeacherIds)
            """)
    Page<Course> findPublicCourses(
            @Param("gradeLevel") CourseGradeLevel gradeLevel,
            @Param("teacherId") UUID teacherId,
            @Param("allowedTeacherIds") java.util.Collection<UUID> allowedTeacherIds,
            Pageable pageable);

    @Query("""
            SELECT c FROM Course c
            WHERE c.status = com.elsaidi.TalebSaidi.catalog.domain.CourseStatus.PUBLISHED
              AND c.adminSuspendedAt IS NULL
              AND (:gradeLevel IS NULL OR c.gradeLevel = :gradeLevel)
              AND (:teacherId IS NULL OR c.teacherId = :teacherId)
              AND (c.teacherId IN :allowedTeacherIds)
              AND (LOWER(c.title) LIKE LOWER(CONCAT('%', :query, '%')) OR LOWER(c.description) LIKE LOWER(CONCAT('%', :query, '%')))
            """)
    Page<Course> findPublicCoursesWithQuery(
            @Param("gradeLevel") CourseGradeLevel gradeLevel,
            @Param("teacherId") UUID teacherId,
            @Param("allowedTeacherIds") java.util.Collection<UUID> allowedTeacherIds,
            @Param("query") String query,
            Pageable pageable);

    Optional<Course> findByIdAndStatus(UUID id, CourseStatus status);

    Optional<Course> findByIdAndStatusAndAdminSuspendedAtIsNull(UUID id, CourseStatus status);
}
