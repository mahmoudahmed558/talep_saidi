package com.elsaidi.TalebSaidi.architecture;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DatabaseDesignSpecTest {

    private static final List<String> ALL_30_TABLES = List.of(
            // V001
            "users", "student_profiles", "teacher_profiles", "teacher_staff",
            "staff_permissions", "devices", "refresh_tokens", "otp_challenges",
            // V002
            "courses", "course_sections", "video_assets", "lessons",
            "lesson_attachments", "learning_paths", "learning_path_courses",
            // V003
            "enrollments", "activation_code_batches", "activation_codes", "lesson_progress",
            // V004
            "questions", "question_options", "exams", "exam_questions",
            "exam_question_options", "exam_attempts", "attempt_answers",
            // V005
            "content_reviews", "notifications", "audit_log", "shedlock"
    );

    private static final List<String> ALL_15_BUSINESS_RULES = List.of(
            "BR-01", "BR-02", "BR-03", "BR-04", "BR-05",
            "BR-06", "BR-07", "BR-08", "BR-09", "BR-10",
            "BR-11", "BR-12", "BR-13", "BR-14", "BR-15"
    );

    private static final List<String> CRITICAL_INDEXES = List.of(
            "ux_users_phone", "ux_users_email", "ux_teacher_slug", "ux_course_slug",
            "ux_enrollment", "ux_attempt_no", "ux_attempt_one_active", "ux_answer",
            "ix_courses_listing", "ix_lessons_course", "ix_lessons_review",
            "ix_attempt_deadline", "ix_attempt_grading", "ix_attempt_student",
            "ix_answers_ungraded", "ix_notif_unread"
    );

    @Test
    @DisplayName("DB-001 Data Dictionary must document all 30 tables, all 15 BRs, and V006 exam freeze/tuning")
    void dataDictionary_shouldCoverAllTablesAndBusinessRules() throws IOException {
        Path path = Path.of("docs/DATA_DICTIONARY.md");
        assertThat(path).exists();

        String content = Files.readString(path, StandardCharsets.UTF_8);

        for (String table : ALL_30_TABLES) {
            assertThat(content)
                    .as("DATA_DICTIONARY.md must document table `%s`", table)
                    .contains("`" + table + "`");
        }

        for (String br : ALL_15_BUSINESS_RULES) {
            assertThat(content)
                    .as("DATA_DICTIONARY.md must map Business Rule `%s`", br)
                    .contains(br);
        }

        assertThat(content).contains("forbid_frozen_exam_change");
        assertThat(content).contains("fillfactor = 80");
        assertThat(content).contains("autovacuum_vacuum_scale_factor = 0.02");
    }

    @Test
    @DisplayName("DB-002 UUID and Index Strategy must classify all 30 tables and justify all critical indexes")
    void uuidAndIndexStrategy_shouldCoverAllTablesAndCriticalIndexes() throws IOException {
        Path path = Path.of("docs/UUID_AND_INDEX_STRATEGY.md");
        assertThat(path).exists();

        String content = Files.readString(path, StandardCharsets.UTF_8);

        for (String table : ALL_30_TABLES) {
            assertThat(content)
                    .as("UUID_AND_INDEX_STRATEGY.md must classify PK for table `%s`", table)
                    .contains("`" + table + "`");
        }

        for (String index : CRITICAL_INDEXES) {
            assertThat(content)
                    .as("UUID_AND_INDEX_STRATEGY.md must document index `%s`", index)
                    .contains("`" + index + "`");
        }

        assertThat(content).contains("UUIDv7");
        assertThat(content).contains("uuidv7()");
        assertThat(content).contains("VERSION_7");
    }

    @Test
    @DisplayName("DB-002 EXPLAIN verification script must exist and include EXPLAIN (ANALYZE, BUFFERS) plans")
    void explainVerificationScript_shouldExistWithExplainQueries() throws IOException {
        Path path = Path.of("docs/sql/db002_explain_verification.sql");
        assertThat(path).exists();

        String sql = Files.readString(path, StandardCharsets.UTF_8);
        long explainCount = sql.lines()
                .filter(line -> line.trim().startsWith("EXPLAIN (ANALYZE, BUFFERS)"))
                .count();

        assertThat(explainCount).isGreaterThanOrEqualTo(9);
        assertThat(sql).contains("FOR UPDATE SKIP LOCKED");
        assertThat(sql).contains("ix_courses_listing");
        assertThat(sql).contains("ix_attempt_deadline");
    }
}
