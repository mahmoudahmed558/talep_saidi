package com.elsaidi.TalebSaidi.identity.infrastructure;

import com.elsaidi.TalebSaidi.identity.application.StudentDataErasurePort;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.UUID;

/**
 * JDBC adapter executing immediate personal activity cleanup per D-012 when a student deletes their account.
 * Removes bound devices, lesson watch progress, and in-app notifications while preserving anonymized
 * user row foreign keys for enrollments and exam attempts.
 */
@Repository
@RequiredArgsConstructor
public class JdbcStudentDataErasureAdapter implements StudentDataErasurePort {

    private final JdbcClient jdbcClient;

    @Override
    public void erasePersonalActivityData(UUID studentId) {
        jdbcClient.sql("DELETE FROM devices WHERE user_id = :studentId")
                .param("studentId", studentId)
                .update();
        jdbcClient.sql("DELETE FROM lesson_progress WHERE student_id = :studentId")
                .param("studentId", studentId)
                .update();
        jdbcClient.sql("DELETE FROM notifications WHERE user_id = :studentId")
                .param("studentId", studentId)
                .update();
        jdbcClient.sql("""
                        UPDATE enrollments
                        SET status = 'EXPIRED'
                        WHERE student_id = :studentId
                          AND status IN ('ACTIVE', 'SUSPENDED')
                        """)
                .param("studentId", studentId)
                .update();
    }
}
