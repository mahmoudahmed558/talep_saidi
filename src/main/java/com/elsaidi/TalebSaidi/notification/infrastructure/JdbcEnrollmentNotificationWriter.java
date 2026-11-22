package com.elsaidi.TalebSaidi.notification.infrastructure;

import com.elsaidi.TalebSaidi.enrollment.api.EnrollmentStatusChangedEvent;
import com.elsaidi.TalebSaidi.notification.application.EnrollmentNotificationWriter;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;

/**
 * PostgreSQL JDBC writer for student enrollment lifecycle notifications stored in {@code notifications} (V005, ENR-005).
 */
@Repository
@RequiredArgsConstructor
public class JdbcEnrollmentNotificationWriter implements EnrollmentNotificationWriter {

    private static final String INSERT_SQL = """
            INSERT INTO notifications (user_id, type, title, body, payload, created_at)
            VALUES (?, ?, ?, ?, CAST(? AS jsonb), ?)
            """;

    private final JdbcTemplate jdbcTemplate;

    @Override
    public void recordEnrollmentNotification(EnrollmentStatusChangedEvent event) {
        String courseLabel = (event.courseTitle() != null && !event.courseTitle().isBlank())
                ? event.courseTitle()
                : "الكورس";
        String type;
        String title;
        String body;

        switch (event.action()) {
            case GRANTED -> {
                type = "ENROLLMENT_GRANTED";
                title = "تم تفعيل اشتراكك في الكورس";
                body = "تم منحك صلاحية الوصول إلى كورس \"" + courseLabel + "\". السبب: " + event.reason();
            }
            case SUSPENDED -> {
                type = "ENROLLMENT_SUSPENDED";
                title = "تم إيقاف اشتراكك مؤقتاً";
                body = "تم تعليق اشتراكك في كورس \"" + courseLabel + "\" مؤقتاً. السبب: " + event.reason();
            }
            case REACTIVATED -> {
                type = "ENROLLMENT_REACTIVATED";
                title = "تمت إعادة تفعيل اشتراكك";
                body = "تمت إعادة تفعيل اشتراكك في كورس \"" + courseLabel + "\". السبب: " + event.reason();
            }
            case REVOKED -> {
                type = "ENROLLMENT_REVOKED";
                title = "تم إلغاء اشتراكك في الكورس";
                body = "تم سحب اشتراكك وإيقاف الوصول إلى كورس \"" + courseLabel + "\". السبب: " + event.reason();
            }
            case EXPIRATION_UPDATED -> {
                type = "ENROLLMENT_UPDATED";
                title = "تم تحديث صلاحية اشتراكك";
                body = "تم تحديث مدة صلاحية اشتراكك في كورس \"" + courseLabel + "\". السبب: " + event.reason();
            }
            default -> {
                type = "ENROLLMENT_UPDATED";
                title = "تحديث حالة الاشتراك";
                body = "تم تحديث حالة اشتراكك في كورس \"" + courseLabel + "\".";
            }
        }

        String payloadJson = "{"
                + "\"enrollmentId\":\"" + escapeJson(event.enrollmentId().toString()) + "\","
                + "\"courseId\":\"" + escapeJson(event.courseId().toString()) + "\","
                + "\"courseTitle\":\"" + escapeJson(courseLabel) + "\","
                + "\"action\":\"" + escapeJson(event.action().name()) + "\","
                + "\"previousStatus\":\"" + escapeJson(event.previousStatus() != null ? event.previousStatus().name() : "NONE") + "\","
                + "\"newStatus\":\"" + escapeJson(event.newStatus() != null ? event.newStatus().name() : "") + "\","
                + "\"reason\":\"" + escapeJson(event.reason()) + "\""
                + "}";

        jdbcTemplate.update(
                INSERT_SQL,
                event.studentId(),
                type,
                title,
                body,
                payloadJson,
                Timestamp.from(event.occurredAt() != null ? event.occurredAt() : Instant.now())
        );
    }

    private static String escapeJson(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }
}
