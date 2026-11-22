package com.elsaidi.TalebSaidi.notification.infrastructure;

import com.elsaidi.TalebSaidi.grading.domain.AttemptManualGradingCompletedEvent;
import com.elsaidi.TalebSaidi.grading.domain.ExamScoreAdjustedEvent;
import com.elsaidi.TalebSaidi.notification.application.GradingNotificationWriter;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;

/**
 * PostgreSQL JDBC persistence implementation for grading notifications in {@code notifications} (GRD-005, BR-12, V005).
 */
@Repository
@RequiredArgsConstructor
public class JdbcGradingNotificationWriter implements GradingNotificationWriter {

    private static final String INSERT_SQL = """
            INSERT INTO notifications (user_id, type, title, body, payload, created_at)
            VALUES (?, ?, ?, ?, CAST(? AS jsonb), ?)
            """;

    private final JdbcTemplate jdbcTemplate;

    @Override
    public void recordGradingCompletedNotification(AttemptManualGradingCompletedEvent event) {
        String type = "ASSESSMENT_GRADED";
        String title = "تم تصحيح امتحانك بالكامل";
        String body = "تم الانتهاء من تصحيح امتحانك بنجاح. درجتك النهائية: "
                + (event.finalScore() != null ? event.finalScore().toPlainString() : "0.00")
                + " من "
                + (event.maxScore() != null ? event.maxScore().toPlainString() : "0.00")
                + (event.percentage() != null ? " (" + event.percentage().toPlainString() + "%)" : "")
                + ".";

        String payloadJson = "{"
                + "\"attemptId\":\"" + escapeJson(event.attemptId().toString()) + "\","
                + "\"examId\":\"" + escapeJson(event.examId().toString()) + "\","
                + "\"courseId\":\"" + escapeJson(event.courseId().toString()) + "\","
                + "\"finalScore\":" + (event.finalScore() != null ? event.finalScore().toPlainString() : "null") + ","
                + "\"maxScore\":" + (event.maxScore() != null ? event.maxScore().toPlainString() : "null") + ","
                + "\"percentage\":" + (event.percentage() != null ? event.percentage().toPlainString() : "null") + ","
                + "\"scoreVersion\":" + event.scoreVersion()
                + "}";

        jdbcTemplate.update(
                INSERT_SQL,
                event.studentId(),
                type,
                title,
                body,
                payloadJson,
                Timestamp.from(event.completedAt() != null ? event.completedAt() : Instant.now())
        );
    }

    @Override
    public void recordScoreAdjustedNotification(ExamScoreAdjustedEvent event) {
        String type = "SCORE_ADJUSTED";
        String title = "تم تعديل درجة في امتحانك";
        String body = "تم مراجعة وتعديل درجتك في أحد الأسئلة. الدرجة النهائية الحالية: "
                + (event.newFinalScore() != null ? event.newFinalScore().toPlainString() : "0.00")
                + " من "
                + (event.maxScore() != null ? event.maxScore().toPlainString() : "0.00")
                + ". السبب: " + event.reason();

        String payloadJson = "{"
                + "\"attemptId\":\"" + escapeJson(event.attemptId().toString()) + "\","
                + "\"examId\":\"" + escapeJson(event.examId().toString()) + "\","
                + "\"courseId\":\"" + escapeJson(event.courseId().toString()) + "\","
                + "\"examQuestionId\":" + event.examQuestionId() + ","
                + "\"previousScore\":" + (event.previousScore() != null ? event.previousScore().toPlainString() : "0.00") + ","
                + "\"newScore\":" + (event.newScore() != null ? event.newScore().toPlainString() : "0.00") + ","
                + "\"scoreDelta\":" + (event.scoreDelta() != null ? event.scoreDelta().toPlainString() : "0.00") + ","
                + "\"newFinalScore\":" + (event.newFinalScore() != null ? event.newFinalScore().toPlainString() : "null") + ","
                + "\"reason\":\"" + escapeJson(event.reason()) + "\","
                + "\"scoreVersion\":" + event.scoreVersion()
                + "}";

        jdbcTemplate.update(
                INSERT_SQL,
                event.studentId(),
                type,
                title,
                body,
                payloadJson,
                Timestamp.from(event.adjustedAt() != null ? event.adjustedAt() : Instant.now())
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
