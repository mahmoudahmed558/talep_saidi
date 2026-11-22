package com.elsaidi.TalebSaidi.enrollment.infrastructure;

import com.elsaidi.TalebSaidi.enrollment.domain.Enrollment;
import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface EnrollmentRepository extends JpaRepository<Enrollment, UUID> {

    Optional<Enrollment> findByStudentIdAndCourseId(UUID studentId, UUID courseId);

    List<Enrollment> findAllByStudentIdOrderByCreatedAtDesc(UUID studentId);

    Page<Enrollment> findAllByStudentIdOrderByCreatedAtDesc(UUID studentId, Pageable pageable);

    Page<Enrollment> findAllByCourseIdOrderByCreatedAtDesc(UUID courseId, Pageable pageable);

    boolean existsByStudentIdAndCourseId(UUID studentId, UUID courseId);

    boolean existsByStudentIdAndCourseIdAndStatus(UUID studentId, UUID courseId, EnrollmentStatus status);

    long countByCourseId(UUID courseId);

    long countByCourseIdAndStatus(UUID courseId, EnrollmentStatus status);

    @Query("SELECT e FROM Enrollment e WHERE e.studentId = :studentId AND e.courseId = :courseId " +
            "AND e.status = 'ACTIVE' AND e.startsAt <= :now AND (e.expiresAt IS NULL OR e.expiresAt >= :now)")
    Optional<Enrollment> findActiveEnrollment(
            @Param("studentId") UUID studentId,
            @Param("courseId") UUID courseId,
            @Param("now") Instant now
    );

    @Query("""
            SELECT DISTINCT e.studentId FROM Enrollment e
            WHERE e.courseId IN :courseIds
              AND (:status IS NULL OR e.status = :status)
            """)
    List<UUID> findDistinctStudentIdsByCourseIdsAndStatus(
            @Param("courseIds") Collection<UUID> courseIds,
            @Param("status") EnrollmentStatus status
    );

    @Query("""
            SELECT e FROM Enrollment e
            WHERE e.courseId IN :courseIds
              AND (:status IS NULL OR e.status = :status)
            ORDER BY e.createdAt DESC
            """)
    Page<Enrollment> findScopedEnrollments(
            @Param("courseIds") Collection<UUID> courseIds,
            @Param("status") EnrollmentStatus status,
            Pageable pageable
    );

    @Query("""
            SELECT e FROM Enrollment e
            WHERE e.courseId IN :courseIds
              AND e.studentId IN :studentIds
              AND (:status IS NULL OR e.status = :status)
            ORDER BY e.createdAt DESC
            """)
    Page<Enrollment> findScopedEnrollmentsForStudents(
            @Param("courseIds") Collection<UUID> courseIds,
            @Param("studentIds") Collection<UUID> studentIds,
            @Param("status") EnrollmentStatus status,
            Pageable pageable
    );
}
