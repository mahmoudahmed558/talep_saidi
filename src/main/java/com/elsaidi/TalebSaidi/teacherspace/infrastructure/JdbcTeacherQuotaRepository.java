package com.elsaidi.TalebSaidi.teacherspace.infrastructure;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.UUID;

/**
 * Read-optimized native SQL repository computing live tenant quota consumption across
 * staff seats, active distinct enrolled students, and uploaded video assets (TEN-006).
 * Uses parameterized SQL queries strictly scoped by {@code teacherId} without importing
 * entities or repositories from sibling modules.
 */
@Repository
@RequiredArgsConstructor
public class JdbcTeacherQuotaRepository {

    private final JdbcClient jdbcClient;

    public long countStaff(UUID teacherId) {
        return jdbcClient.sql("""
                        SELECT COUNT(*)
                        FROM teacher_staff
                        WHERE teacher_id = :teacherId
                        """)
                .param("teacherId", teacherId)
                .query(Long.class)
                .single();
    }

    public long countDistinctEnrolledStudents(UUID teacherId) {
        return jdbcClient.sql("""
                        SELECT COUNT(DISTINCT e.student_id)
                        FROM enrollments e
                        JOIN courses c ON c.id = e.course_id
                        WHERE c.teacher_id = :teacherId
                          AND e.status IN ('ACTIVE', 'SUSPENDED')
                        """)
                .param("teacherId", teacherId)
                .query(Long.class)
                .single();
    }

    public boolean isStudentAlreadyCountedInTeacherSpace(UUID teacherId, UUID studentId) {
        if (studentId == null) {
            return false;
        }
        return Boolean.TRUE.equals(jdbcClient.sql("""
                        SELECT EXISTS (
                            SELECT 1
                            FROM enrollments e
                            JOIN courses c ON c.id = e.course_id
                            WHERE c.teacher_id = :teacherId
                              AND e.student_id = :studentId
                              AND e.status IN ('ACTIVE', 'SUSPENDED')
                        )
                        """)
                .param("teacherId", teacherId)
                .param("studentId", studentId)
                .query(Boolean.class)
                .single());
    }

    public VideoUsageSnapshot summarizeVideoUsage(UUID teacherId) {
        return jdbcClient.sql("""
                        SELECT
                            COUNT(*) AS asset_count,
                            COALESCE(SUM(COALESCE(duration_sec, 0)), 0) AS total_seconds
                        FROM video_assets
                        WHERE teacher_id = :teacherId
                          AND status <> 'FAILED'
                        """)
                .param("teacherId", teacherId)
                .query((rs, rowNum) -> new VideoUsageSnapshot(
                        rs.getLong("asset_count"),
                        rs.getLong("total_seconds")
                ))
                .single();
    }

    public record VideoUsageSnapshot(long assetCount, long totalSeconds) {
    }
}
