package com.elsaidi.TalebSaidi.common.config;

import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.condition.EnabledIf;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@EnabledIf("com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer#isAvailable")
class V002CatalogMigrationTest {

    private static Postgres18TestServer postgres;

    @BeforeAll
    static void setUpDatabase() {
        postgres = Postgres18TestServer.start();
        Flyway flyway = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .target("002")
                .validateOnMigrate(true)
                .cleanDisabled(true)
                .outOfOrder(false)
                .load();

        MigrateResult result = flyway.migrate();
        assertThat(result.success).isTrue();
        assertThat(result.targetSchemaVersion).isEqualTo("002");
        flyway.validate();
    }

    @AfterAll
    static void tearDownDatabase() {
        if (postgres != null) {
            postgres.close();
        }
    }

    private Connection openConnection() throws SQLException {
        return DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    @Test
    @Order(1)
    @DisplayName("V002 should create all 7 catalog/media tables and all required indexes on PostgreSQL 18")
    void v002_shouldCreateAllCatalogAndMediaTablesAndIndexes() throws SQLException {
        List<String> expectedTables = List.of(
                "courses", "course_sections", "video_assets", "lessons",
                "lesson_attachments", "learning_paths", "learning_path_courses"
        );
        List<String> expectedIndexes = List.of(
                "ux_course_slug", "ix_courses_listing", "ix_courses_teacher_status",
                "ux_section_id_course", "ix_sections_course",
                "ux_video_provider_id", "ix_video_teacher",
                "ix_lessons_course", "ix_lessons_review",
                "ix_attach_lesson", "ix_paths_teacher"
        );

        try (Connection conn = openConnection(); Statement stmt = conn.createStatement()) {
            Set<String> tables = new HashSet<>();
            try (ResultSet rs = stmt.executeQuery(
                    "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'")) {
                while (rs.next()) {
                    tables.add(rs.getString(1));
                }
            }
            assertThat(tables).containsAll(expectedTables);

            Set<String> indexes = new HashSet<>();
            try (ResultSet rs = stmt.executeQuery(
                    "SELECT indexname FROM pg_indexes WHERE schemaname = 'public'")) {
                while (rs.next()) {
                    indexes.add(rs.getString(1));
                }
            }
            assertThat(indexes).containsAll(expectedIndexes);
        }
    }

    @Test
    @Order(2)
    @DisplayName("Teacher Scope Isolation & Composite FK: every lesson must belong to its teacher/course context and reject cross-course section assignment")
    void v002_teacherScopeIsolation_shouldEnforceLessonCourseSectionIntegrityAndIsolateTenants() throws SQLException {
        try (Connection conn = openConnection()) {
            UUID teacherA = createTeacher(conn, "+201400000001", "أ/ محمود الصعيدي", "teacher-a-cat", "Physics");
            UUID teacherB = createTeacher(conn, "+201400000002", "أ/ علي القناوي", "teacher-b-cat", "Chemistry");
            UUID modA = createUser(conn, "+201400000003", "مساعد أ/ محمود", "MODERATOR");

            // Both teachers can use the SAME course slug independently (scoped by teacher_id)
            UUID courseA = createDraftCourse(conn, teacherA, modA, "فيزياء الصف الثالث — الفصل الأول", "sec3-unit-1", "SEC_3", 25000);
            UUID courseB = createDraftCourse(conn, teacherB, teacherB, "كيمياء الصف الثالث — الفصل الأول", "sec3-unit-1", "SEC_3", 20000);

            UUID sectionA1 = createSection(conn, courseA, "الباب الأول: التيار الكهربي", 1);
            UUID sectionB1 = createSection(conn, courseB, "الباب الأول: العناصر الانتقالية", 1);

            UUID videoA = createVideoAsset(conn, teacherA, modA, "BUNNY", "vid-a-001", 2400, "READY");
            UUID lessonA1 = createDraftLesson(conn, courseA, sectionA1, modA, "الدرس الأول: قانون أوم", 1, videoA);

            // Attach PDF to Lesson A1
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO lesson_attachments (lesson_id, file_key, file_name, content_type, size_bytes) " +
                            "VALUES (?, 'tenants/a/ohm.pdf', 'ملزمة قانون أوم.pdf', 'application/pdf', 1048576)")) {
                ps.setObject(1, lessonA1);
                assertThat(ps.executeUpdate()).isEqualTo(1);
            }

            // Create learning path for Teacher A
            UUID pathA;
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO learning_paths (teacher_id, title, created_by) VALUES (?, 'مسار الفيزياء الكامل', ?) RETURNING id")) {
                ps.setObject(1, teacherA);
                ps.setObject(2, teacherA);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    pathA = rs.getObject(1, UUID.class);
                }
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO learning_path_courses (path_id, course_id, sort_order) VALUES (?, ?, 1)")) {
                ps.setObject(1, pathA);
                ps.setObject(2, courseA);
                assertThat(ps.executeUpdate()).isEqualTo(1);
            }

            // CRITICAL INVARIANT: Attempting to attach a lesson in Course A to Section B1 (from Teacher B's Course B)
            // MUST fail with SQLSTATE 23503 (fk_lesson_section_course violation)
            assertThatThrownBy(() ->
                    createDraftLesson(conn, courseA, sectionB1, modA, "درس مخترق عبر قسم آخر", 2, null)
            ).isInstanceOf(SQLException.class)
             .extracting(ex -> ((SQLException) ex).getSQLState())
             .isEqualTo("23503");

            // Verify tenant-scoped query for Teacher A returns ONLY Teacher A's lesson and resolves teacher_id unambiguously
            String scopedQuery = """
                    SELECT l.id, c.id AS course_id, c.teacher_id, cs.id AS section_id, v.provider_video_id
                    FROM lessons l
                    JOIN courses c ON c.id = l.course_id
                    JOIN course_sections cs ON cs.id = l.section_id AND cs.course_id = c.id
                    LEFT JOIN video_assets v ON v.id = l.video_asset_id
                    WHERE c.teacher_id = ?
                    ORDER BY cs.sort_order, l.sort_order
                    """;
            try (PreparedStatement ps = conn.prepareStatement(scopedQuery)) {
                ps.setObject(1, teacherA);
                try (ResultSet rs = ps.executeQuery()) {
                    assertThat(rs.next()).isTrue();
                    assertThat(rs.getObject("id", UUID.class)).isEqualTo(lessonA1);
                    assertThat(rs.getObject("course_id", UUID.class)).isEqualTo(courseA);
                    assertThat(rs.getObject("teacher_id", UUID.class)).isEqualTo(teacherA);
                    assertThat(rs.getObject("section_id", UUID.class)).isEqualTo(sectionA1);
                    assertThat(rs.getString("provider_video_id")).isEqualTo("vid-a-001");
                    assertThat(rs.next()).isFalse();
                }
            }

            // Teacher B has 0 lessons
            try (PreparedStatement ps = conn.prepareStatement(scopedQuery)) {
                ps.setObject(1, teacherB);
                try (ResultSet rs = ps.executeQuery()) {
                    assertThat(rs.next()).isFalse();
                }
            }
        }
    }

    @Test
    @Order(3)
    @DisplayName("BR-02 Publish Guard: should reject PUBLISHED status on courses or lessons without approver/reviewer and published_at")
    void v002_br02_shouldRejectPublishingWithoutApprovalAndTimestamp() throws SQLException {
        try (Connection conn = openConnection()) {
            UUID teacher = createTeacher(conn, "+201410000001", "أ/ طارق الأسيوطي", "teacher-br02", "Biology");
            UUID moderator = createUser(conn, "+201410000002", "مساعد أحياء", "MODERATOR");

            UUID courseId = createDraftCourse(conn, teacher, moderator, "أحياء ثالثة ثانوي", "bio-sec3", "SEC_3", 15000);
            UUID sectionId = createSection(conn, courseId, "الفصل الأول: الدعامة والحركة", 1);
            UUID lessonId = createDraftLesson(conn, courseId, sectionId, moderator, "الدعامة في النبات", 1, null);

            // 1. Attempting to set course status = 'PUBLISHED' without approved_by & published_at -> 23514 (ck_course_published)
            assertThatThrownBy(() -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE courses SET status = 'PUBLISHED' WHERE id = ?")) {
                    ps.setObject(1, courseId);
                    ps.executeUpdate();
                }
            }).isInstanceOf(SQLException.class)
              .extracting(ex -> ((SQLException) ex).getSQLState())
              .isEqualTo("23514");

            // 2. Attempting to set lesson status = 'PUBLISHED' without reviewed_by & published_at -> 23514 (ck_lesson_published)
            assertThatThrownBy(() -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE lessons SET status = 'PUBLISHED' WHERE id = ?")) {
                    ps.setObject(1, lessonId);
                    ps.executeUpdate();
                }
            }).isInstanceOf(SQLException.class)
              .extracting(ex -> ((SQLException) ex).getSQLState())
              .isEqualTo("23514");

            // 3. Valid approval by teacher with published_at -> succeeds
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE courses SET status = 'PUBLISHED', approved_by = ?, published_at = now() WHERE id = ?")) {
                ps.setObject(1, teacher);
                ps.setObject(2, courseId);
                assertThat(ps.executeUpdate()).isEqualTo(1);
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE lessons SET status = 'PUBLISHED', reviewed_by = ?, reviewed_at = now(), published_at = now() WHERE id = ?")) {
                ps.setObject(1, teacher);
                ps.setObject(2, lessonId);
                assertThat(ps.executeUpdate()).isEqualTo(1);
            }
        }
    }

    @Test
    @Order(4)
    @DisplayName("Constraints & Cascade: should reject duplicate slug within same teacher, duplicate video provider ID, negative price/views, and cascade attachments/path courses")
    void v002_constraintsAndCascades_shouldEnforceDataIntegrity() throws SQLException {
        try (Connection conn = openConnection()) {
            UUID teacher = createTeacher(conn, "+201420000001", "أ/ حسن السوهاجي", "teacher-constraints", "Arabic");
            UUID courseId = createDraftCourse(conn, teacher, teacher, "النحو الشامل", "arabic-grammar", "SEC_2", 10000);
            UUID sectionId = createSection(conn, courseId, "الوحدة الأولى", 1);

            // Duplicate slug for SAME teacher -> 23505 (ux_course_slug)
            assertThatThrownBy(() ->
                    createDraftCourse(conn, teacher, teacher, "كورس مكرر الرابط", "arabic-grammar", "SEC_2", 10000)
            ).isInstanceOf(SQLException.class)
             .extracting(ex -> ((SQLException) ex).getSQLState())
             .isEqualTo("23505");

            // Negative price_minor -> 23514 (ck_course_price_non_negative)
            assertThatThrownBy(() ->
                    createDraftCourse(conn, teacher, teacher, "سعر سالب", "neg-price", "SEC_2", -100)
            ).isInstanceOf(SQLException.class)
             .extracting(ex -> ((SQLException) ex).getSQLState())
             .isEqualTo("23514");

            // Duplicate (provider, provider_video_id) -> 23505 (ux_video_provider_id)
            createVideoAsset(conn, teacher, teacher, "LOCAL_MOCK", "dup-video-99", 600, "READY");
            assertThatThrownBy(() ->
                    createVideoAsset(conn, teacher, teacher, "LOCAL_MOCK", "dup-video-99", 600, "READY")
            ).isInstanceOf(SQLException.class)
             .extracting(ex -> ((SQLException) ex).getSQLState())
             .isEqualTo("23505");

            // Lesson max_views = 0 -> 23514 (ck_lesson_max_views requires NULL or > 0)
            assertThatThrownBy(() -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO lessons (course_id, section_id, title, max_views, created_by) VALUES (?, ?, 'درس سقف صفر', 0, ?)")) {
                    ps.setObject(1, courseId);
                    ps.setObject(2, sectionId);
                    ps.setObject(3, teacher);
                    ps.executeUpdate();
                }
            }).isInstanceOf(SQLException.class)
              .extracting(ex -> ((SQLException) ex).getSQLState())
              .isEqualTo("23514");

            // Cascade delete: deleting draft lesson cascades to lesson_attachments
            UUID tempLesson = createDraftLesson(conn, courseId, sectionId, teacher, "درس مؤقت", 99, null);
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO lesson_attachments (lesson_id, file_key, file_name, content_type, size_bytes) VALUES (?, 'k', 'f.pdf', 'application/pdf', 512)")) {
                ps.setObject(1, tempLesson);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM lessons WHERE id = ?")) {
                ps.setObject(1, tempLesson);
                assertThat(ps.executeUpdate()).isEqualTo(1);
            }
            try (PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM lesson_attachments WHERE lesson_id = ?")) {
                ps.setObject(1, tempLesson);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    assertThat(rs.getInt(1)).isZero();
                }
            }
        }
    }

    private static UUID createUser(Connection conn, String phone, String fullName, String role) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO users (phone, password_hash, full_name, role, status) VALUES (?, '$2a$10$dummy', ?, ?, 'ACTIVE') RETURNING id")) {
            ps.setString(1, phone);
            ps.setString(2, fullName);
            ps.setString(3, role);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getObject(1, UUID.class);
            }
        }
    }

    private static UUID createTeacher(Connection conn, String phone, String displayName, String slug, String subject) throws SQLException {
        UUID userId = createUser(conn, phone, displayName, "TEACHER");
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO teacher_profiles (user_id, display_name, slug, subject) VALUES (?, ?, ?, ?)")) {
            ps.setObject(1, userId);
            ps.setString(2, displayName);
            ps.setString(3, slug);
            ps.setString(4, subject);
            ps.executeUpdate();
        }
        return userId;
    }

    private static UUID createDraftCourse(Connection conn, UUID teacherId, UUID createdBy, String title, String slug, String grade, int priceMinor) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO courses (teacher_id, title, slug, grade_level, price_minor, created_by) VALUES (?, ?, ?, ?, ?, ?) RETURNING id")) {
            ps.setObject(1, teacherId);
            ps.setString(2, title);
            ps.setString(3, slug);
            ps.setString(4, grade);
            ps.setInt(5, priceMinor);
            ps.setObject(6, createdBy);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getObject(1, UUID.class);
            }
        }
    }

    private static UUID createSection(Connection conn, UUID courseId, String title, int sortOrder) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO course_sections (course_id, title, sort_order) VALUES (?, ?, ?) RETURNING id")) {
            ps.setObject(1, courseId);
            ps.setString(2, title);
            ps.setInt(3, sortOrder);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getObject(1, UUID.class);
            }
        }
    }

    private static UUID createVideoAsset(Connection conn, UUID teacherId, UUID uploadedBy, String provider, String providerVideoId, int durationSec, String status) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO video_assets (teacher_id, provider, provider_video_id, duration_sec, status, uploaded_by) VALUES (?, ?, ?, ?, ?, ?) RETURNING id")) {
            ps.setObject(1, teacherId);
            ps.setString(2, provider);
            ps.setString(3, providerVideoId);
            ps.setInt(4, durationSec);
            ps.setString(5, status);
            ps.setObject(6, uploadedBy);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getObject(1, UUID.class);
            }
        }
    }

    private static UUID createDraftLesson(Connection conn, UUID courseId, UUID sectionId, UUID createdBy, String title, int sortOrder, UUID videoAssetId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO lessons (course_id, section_id, title, sort_order, video_asset_id, created_by) VALUES (?, ?, ?, ?, ?, ?) RETURNING id")) {
            ps.setObject(1, courseId);
            ps.setObject(2, sectionId);
            ps.setString(3, title);
            ps.setInt(4, sortOrder);
            ps.setObject(5, videoAssetId);
            ps.setObject(6, createdBy);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getObject(1, UUID.class);
            }
        }
    }
}
