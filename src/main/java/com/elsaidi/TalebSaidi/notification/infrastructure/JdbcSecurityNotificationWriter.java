package com.elsaidi.TalebSaidi.notification.infrastructure;

import com.elsaidi.TalebSaidi.notification.application.SecurityNotificationWriter;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

/**
 * PostgreSQL JDBC writer for security notifications stored in {@code notifications} (V005__platform.sql).
 */
@Repository
@RequiredArgsConstructor
public class JdbcSecurityNotificationWriter implements SecurityNotificationWriter {

    public static final String TYPE_SECURITY_PASSWORD_RESET = "SECURITY_PASSWORD_RESET";

    private static final String INSERT_SQL = """
            INSERT INTO notifications (user_id, type, title, body, payload, created_at)
            VALUES (?, ?, ?, ?, CAST(? AS jsonb), ?)
            """;

    private final JdbcTemplate jdbcTemplate;

    @Override
    public void recordPasswordResetAlert(
            UUID userId,
            String maskedPhone,
            Instant occurredAt,
            int revokedRefreshTokens,
            int revokedDevices,
            String clientIp) {
        String title = "تم تغيير كلمة المرور بنجاح";
        String body = "تمت إعادة تعيين كلمة مرور حسابك وإنهاء جميع الجلسات النشطة. " +
                "إذا لم تقم بهذا الإجراء، يرجى التواصل مع الدعم الفني فوراً.";
        String safeIp = clientIp == null ? "" : clientIp.replace("\\", "\\\\").replace("\"", "\\\"");
        String safePhone = maskedPhone == null ? "" : maskedPhone.replace("\\", "\\\\").replace("\"", "\\\"");
        String payloadJson = "{"
                + "\"event\":\"PASSWORD_RESET\","
                + "\"maskedPhone\":\"" + safePhone + "\","
                + "\"revokedRefreshTokens\":" + revokedRefreshTokens + ","
                + "\"revokedDevices\":" + revokedDevices + ","
                + "\"clientIp\":\"" + safeIp + "\""
                + "}";

        jdbcTemplate.update(
                INSERT_SQL,
                userId,
                TYPE_SECURITY_PASSWORD_RESET,
                title,
                body,
                payloadJson,
                Timestamp.from(occurredAt != null ? occurredAt : Instant.now())
        );
    }
}
