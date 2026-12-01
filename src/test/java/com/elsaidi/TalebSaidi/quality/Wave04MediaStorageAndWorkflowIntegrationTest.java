package com.elsaidi.TalebSaidi.quality;

import com.elsaidi.TalebSaidi.catalog.api.CreateCourseRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateLessonRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateSectionRequest;
import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.catalog.domain.LessonDeliveryType;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.enrollment.domain.Enrollment;
import com.elsaidi.TalebSaidi.enrollment.domain.EnrollmentSource;
import com.elsaidi.TalebSaidi.enrollment.infrastructure.EnrollmentRepository;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.media.infrastructure.video.VideoContainerInspector;
import com.elsaidi.TalebSaidi.teacherspace.api.CreateTeacherSpaceRequest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.util.FileSystemUtils;
import org.springframework.web.context.WebApplicationContext;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-End Acceptance Integration Suite for Repair Wave 04
 * ({@code ISS-05B}, {@code ISS-08}, {@code ISS-11.2}, {@code ISS-11.3}, {@code ISS-11.7})
 * against real PostgreSQL 18.6 + real {@code LocalVideoProvider} + real filesystem storage.
 */
@SpringBootTest
@EnabledIf("com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer#isAvailable")
@TestPropertySource(properties = {
        "app.dev-seed.enabled=false",
        "app.video.provider=local",
        "app.video.local-base-url=http://localhost:8080",
        "app.attachment.max-size-bytes=65536"
})
class Wave04MediaStorageAndWorkflowIntegrationTest {

    private static Postgres18TestServer postgres;
    private static Path tempRoot;

    @BeforeAll
    static void startInfra() throws Exception {
        postgres = Postgres18TestServer.start();
        tempRoot = Files.createTempDirectory("wave04-media-it-");
    }

    @AfterAll
    static void stopInfra() throws Exception {
        if (postgres != null) {
            postgres.close();
        }
        if (tempRoot != null) {
            FileSystemUtils.deleteRecursively(tempRoot);
        }
    }

    @DynamicPropertySource
    static void registerDynamicProps(DynamicPropertyRegistry registry) {
        if (postgres != null) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl);
            registry.add("spring.datasource.username", postgres::getUsername);
            registry.add("spring.datasource.password", postgres::getPassword);
        }
        if (tempRoot != null) {
            registry.add("app.video.local-storage-path", () -> tempRoot.resolve("videos").toString());
            registry.add("app.media.storage-path", () -> tempRoot.resolve("media").toString());
            registry.add("app.attachment.storage-path", () -> tempRoot.resolve("attachments").toString());
        }
    }

    @Autowired private WebApplicationContext context;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private EnrollmentRepository enrollmentRepository;
    @Autowired private RateLimitStore rateLimitStore;
    @Autowired private JdbcClient jdbcClient;

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @Test
    @DisplayName("Wave 04 Full E2E: V018 schema, Local MP4 upload + HTTP 206 Range + retry/cancel, Moderator VIDEO_UPLOAD, Multipart PDF, Avatars (SUPER_ADMIN blocked, SVG/EXIF), Restricted Question Images, Reading Lessons & Direct Publish")
    void wave04EndToEndAcceptanceSuite() throws Exception {
        MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        rateLimitStore.resetLocalCounters();

        // 0. Verify Flyway V018 applied cleanly on real PostgreSQL 18.6
        Boolean v018Success = jdbcClient.sql(
                        "SELECT success FROM flyway_schema_history WHERE version = '018'")
                .query(Boolean.class)
                .single();
        assertThat(v018Success).isTrue();

        String runId = String.format(Locale.ROOT, "%06d", Math.abs(UUID.randomUUID().hashCode() % 800000) + 100000);
        String pass = "Wave04#MediaPass";
        String hash = passwordHashService.hash(pass);
        String studentDeviceFp = "wave04-device-fp-" + runId;

        UserAccountView superAdmin = userLifecycleService.createAccount(
                "010" + runId + "01", "w4-admin-" + runId + "@saidi.eg", hash, "مدير النظام", UserRole.SUPER_ADMIN, true);
        UserAccountView supportUser = userLifecycleService.createAccount(
                "010" + runId + "02", "w4-sup-" + runId + "@saidi.eg", hash, "مسؤول باب العون", UserRole.SUPPORT, true);
        UserAccountView teacherA = userLifecycleService.createAccount(
                "010" + runId + "03", "w4-ta-" + runId + "@saidi.eg", hash, "أ. علاء الدين الصعيدي", UserRole.TEACHER, true);
        UserAccountView teacherB = userLifecycleService.createAccount(
                "010" + runId + "04", "w4-tb-" + runId + "@saidi.eg", hash, "أ. حسن الأسيوطي", UserRole.TEACHER, true);
        UserAccountView enrolledStudent = userLifecycleService.createAccount(
                "010" + runId + "05", "w4-st1-" + runId + "@saidi.eg", hash, "طالب مشترك", UserRole.STUDENT, true);
        UserAccountView unenrolledStudent = userLifecycleService.createAccount(
                "010" + runId + "06", "w4-st2-" + runId + "@saidi.eg", hash, "طالب غير مشترك", UserRole.STUDENT, true);

        String adminToken = login(mockMvc, superAdmin.phone(), pass, null);
        createTeacherSpace(mockMvc, adminToken, teacherA.id(), "ديوان علاء للفيزياء", "w4-ta-" + runId);
        createTeacherSpace(mockMvc, adminToken, teacherB.id(), "ديوان حسن للكيمياء", "w4-tb-" + runId);

        String supportToken = login(mockMvc, supportUser.phone(), pass, null);
        String teacherAToken = login(mockMvc, teacherA.phone(), pass, null);
        String teacherBToken = login(mockMvc, teacherB.phone(), pass, null);
        String enrolledStudentToken = login(mockMvc, enrolledStudent.phone(), pass, studentDeviceFp);
        String unenrolledStudentToken = login(mockMvc, unenrolledStudent.phone(), pass, "wave04-other-fp-" + runId);

        // Invite Moderator with ONLY VIDEO_UPLOAD (no CONTENT_WRITE!) + Moderator with CONTENT_WRITE + VIDEO_UPLOAD
        String videoOnlyModPhone = "011" + runId + "11";
        inviteModeratorWithPermissions(mockMvc, teacherAToken, "معاون رفع فيديو فقط", videoOnlyModPhone, pass, List.of("VIDEO_UPLOAD"));
        String videoOnlyModToken = login(mockMvc, videoOnlyModPhone, pass, null);

        String contentModPhone = "011" + runId + "12";
        inviteModeratorWithPermissions(mockMvc, teacherAToken, "معاون محتوى وفيديو", contentModPhone, pass, List.of("CONTENT_WRITE", "VIDEO_UPLOAD"));
        String contentModToken = login(mockMvc, contentModPhone, pass, null);

        // =========================================================================
        // 1. AVATARS & IMAGES (ISS-08 / ISS-11.7): 4 allowed roles OK, SUPER_ADMIN 403, SVG rejected, EXIF stripped
        // =========================================================================
        byte[] validPng = buildPngImage(96, 96);
        byte[] jpegWithFakeExif = buildJpegWithExifMarker(96, 96, "GPS_SECRET_COORDINATES_27.18N");
        byte[] maliciousSvg = "<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert('xss')</script></svg>".getBytes(StandardCharsets.UTF_8);

        // SUPER_ADMIN is strictly forbidden on POST and DELETE /api/v1/account/avatar (403)
        mockMvc.perform(multipart("/api/v1/account/avatar")
                        .file(new MockMultipartFile("file", "admin.png", "image/png", validPng))
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/v1/account/avatar")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isForbidden());

        // SVG upload is rejected (400 MED-010) both with image/svg+xml and disguised as image/png
        mockMvc.perform(multipart("/api/v1/account/avatar")
                        .file(new MockMultipartFile("file", "xss.svg", "image/svg+xml", maliciousSvg))
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MED-010"));
        mockMvc.perform(multipart("/api/v1/account/avatar")
                        .file(new MockMultipartFile("file", "spoofed.png", "image/png", maliciousSvg))
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MED-010"));

        // STUDENT, TEACHER, MODERATOR, and SUPPORT all succeed on avatar upload
        for (String allowedRoleToken : List.of(enrolledStudentToken, videoOnlyModToken, supportToken)) {
            mockMvc.perform(multipart("/api/v1/account/avatar")
                            .file(new MockMultipartFile("file", "avatar.png", "image/png", validPng))
                            .header("Authorization", "Bearer " + allowedRoleToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.avatarKey").isNotEmpty());
        }

        // TEACHER uploads JPEG containing EXIF marker -> stored & served cleanly with EXIF marker stripped!
        MvcResult teacherAvatarRes = mockMvc.perform(multipart("/api/v1/account/avatar")
                        .file(new MockMultipartFile("file", "teacher.jpg", "image/jpeg", jpegWithFakeExif))
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andReturn();
        String teacherAvatarKey = objectMapper.readTree(teacherAvatarRes.getResponse().getContentAsString())
                .at("/data/avatarKey").asText();
        assertThat(teacherAvatarKey).startsWith("public/avatars/" + teacherA.id() + "/");

        String publicAvatarPath = "/api/v1/public/media/images/" + teacherAvatarKey.substring("public/".length());
        MvcResult servedAvatar = mockMvc.perform(get(publicAvatarPath))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/jpeg"))
                .andReturn();
        byte[] servedAvatarBytes = servedAvatar.getResponse().getContentAsByteArray();
        assertThat(new String(servedAvatarBytes, StandardCharsets.ISO_8859_1))
                .doesNotContain("GPS_SECRET_COORDINATES_27.18N");

        // Public teacher directory exposes avatarKey
        mockMvc.perform(get("/api/v1/public/teachers/" + "w4-ta-" + runId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.avatarKey").value(teacherAvatarKey));

        // =========================================================================
        // 2. CORRUPT VIDEO UPLOAD -> FAILED (NEVER READY) -> RETRY REUSES SAME ASSET ID -> READY + HTTP 206 RANGE
        // =========================================================================
        MvcResult ticket1Res = mockMvc.perform(post("/api/v1/teacher/videos/uploads")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"محاضرة قانون أوم\",\"expectedSizeBytes\":4096}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.provider").value("local"))
                .andExpect(jsonPath("$.data.protocol").value("DIRECT_PUT"))
                .andReturn();
        JsonNode ticket1 = objectMapper.readTree(ticket1Res.getResponse().getContentAsString()).at("/data");
        UUID videoAssetId = UUID.fromString(ticket1.get("assetId").asText());
        String uploadUrl1 = ticket1.get("uploadUrl").asText();
        assertThat(uploadUrl1).doesNotContain("mock-cdn.local").doesNotContain("mock-video.local");

        // Attempt 1: Upload corrupt/non-video bytes -> must fail with 400 MED-010 and persist status = FAILED
        URI parsedUpload1 = URI.create(uploadUrl1);
        mockMvc.perform(put(parsedUpload1.getRawPath() + "?" + parsedUpload1.getRawQuery())
                        .contentType("video/mp4")
                        .content("CORRUPT_NON_VIDEO_PAYLOAD_BYTES".getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MED-010"));

        mockMvc.perform(get("/api/v1/teacher/videos/" + videoAssetId)
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("FAILED"));

        // Retry upload on the SAME videoAssetId -> must NOT duplicate video_assets row!
        byte[] validMp4Bytes = VideoContainerInspector.buildMinimalValidMp4(120);
        MvcResult retryTicketRes = mockMvc.perform(post("/api/v1/teacher/videos/" + videoAssetId + "/retry-upload")
                        .param("expectedSizeBytes", String.valueOf(validMp4Bytes.length))
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.assetId").value(videoAssetId.toString()))
                .andReturn();
        URI parsedRetryUrl = URI.create(
                objectMapper.readTree(retryTicketRes.getResponse().getContentAsString()).at("/data/uploadUrl").asText());

        mockMvc.perform(put(parsedRetryUrl.getRawPath() + "?" + parsedRetryUrl.getRawQuery())
                        .contentType("video/mp4")
                        .content(validMp4Bytes))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("READY"))
                .andExpect(jsonPath("$.data.durationSec").value(120))
                .andExpect(jsonPath("$.data.codec").value("avc1"))
                .andExpect(jsonPath("$.data.sizeBytes").value(validMp4Bytes.length));

        Long assetCount = jdbcClient.sql("SELECT count(*) FROM video_assets WHERE teacher_id = :tid")
                .param("tid", teacherA.id())
                .query(Long.class)
                .single();
        assertThat(assetCount).isEqualTo(1L);

        // Cancel flow verification on a second in-flight ticket
        MvcResult cancelTicketRes = mockMvc.perform(post("/api/v1/teacher/videos/uploads")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"محاضرة ملغاة\",\"expectedSizeBytes\":2048}"))
                .andExpect(status().isCreated())
                .andReturn();
        String cancelAssetId = objectMapper.readTree(cancelTicketRes.getResponse().getContentAsString())
                .at("/data/assetId").asText();
        mockMvc.perform(post("/api/v1/teacher/videos/" + cancelAssetId + "/cancel-upload")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELED"));

        // Teacher Preview Playback + RFC 9110 HTTP 206 Partial Content Range Seeking
        MvcResult previewRes = mockMvc.perform(post("/api/v1/teacher/videos/" + videoAssetId + "/preview-playback")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andReturn();
        String previewPlaybackUrl = objectMapper.readTree(previewRes.getResponse().getContentAsString())
                .at("/data/playbackUrl").asText();
        assertThat(previewPlaybackUrl).doesNotContain("mock-cdn.local");

        URI streamUri = URI.create(previewPlaybackUrl);
        String streamPathAndQuery = streamUri.getRawPath() + "?" + streamUri.getRawQuery();

        // Range 0-63 -> 206 Partial Content
        MvcResult range1 = mockMvc.perform(get(streamPathAndQuery)
                        .header(HttpHeaders.RANGE, "bytes=0-63"))
                .andExpect(status().isPartialContent())
                .andExpect(header().string(HttpHeaders.ACCEPT_RANGES, "bytes"))
                .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes 0-63/" + validMp4Bytes.length))
                .andReturn();
        assertThat(range1.getResponse().getContentAsByteArray())
                .isEqualTo(Arrays.copyOfRange(validMp4Bytes, 0, 64));

        // Range 64-127 -> 206 Partial Content (seek into middle of MP4 container)
        MvcResult range2 = mockMvc.perform(get(streamPathAndQuery)
                        .header(HttpHeaders.RANGE, "bytes=64-127"))
                .andExpect(status().isPartialContent())
                .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes 64-127/" + validMp4Bytes.length))
                .andReturn();
        assertThat(range2.getResponse().getContentAsByteArray())
                .isEqualTo(Arrays.copyOfRange(validMp4Bytes, 64, 128));

        // Out-of-bounds Range -> 416 Range Not Satisfiable
        mockMvc.perform(get(streamPathAndQuery)
                        .header(HttpHeaders.RANGE, "bytes=9999999-10000000"))
                .andExpect(status().isRequestedRangeNotSatisfiable());

        // Expired / tampered token -> 403 Forbidden (zero bytes leaked)
        mockMvc.perform(get(streamUri.getRawPath() + "?token=tampered-token&expires=1700000000"))
                .andExpect(status().isForbidden());

        // =========================================================================
        // 3. MODERATOR WITH VIDEO_UPLOAD ONLY: uploads & previews video, CANNOT create lessons or publish
        // =========================================================================
        MvcResult modTicketRes = mockMvc.perform(post("/api/v1/teacher/videos/uploads")
                        .header("Authorization", "Bearer " + videoOnlyModToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"فيديو المعاون المرفوع\",\"expectedSizeBytes\":4096}"))
                .andExpect(status().isCreated())
                .andReturn();
        URI modUploadUri = URI.create(
                objectMapper.readTree(modTicketRes.getResponse().getContentAsString()).at("/data/uploadUrl").asText());
        String modAssetId = objectMapper.readTree(modTicketRes.getResponse().getContentAsString())
                .at("/data/assetId").asText();

        mockMvc.perform(put(modUploadUri.getRawPath() + "?" + modUploadUri.getRawQuery())
                        .contentType("video/mp4")
                        .content(VideoContainerInspector.buildMinimalValidMp4(75)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("READY"));

        mockMvc.perform(post("/api/v1/teacher/videos/" + modAssetId + "/preview-playback")
                        .header("Authorization", "Bearer " + videoOnlyModToken))
                .andExpect(status().isOk());

        // =========================================================================
        // 4. COURSE COVER, LESSON THUMBNAIL, MULTIPART PDF, READING LESSONS & OWNER DIRECT PUBLISH
        // =========================================================================
        MvcResult courseRes = mockMvc.perform(post("/api/v1/teacher/courses")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateCourseRequest(
                                "الفيزياء الحديثة — تالتة ثانوي",
                                "w4-modern-phys-" + runId,
                                "شرح وتطبيقات",
                                CourseGradeLevel.SEC_3,
                                null,
                                25000,
                                "EGP"))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID courseId = UUID.fromString(objectMapper.readTree(courseRes.getResponse().getContentAsString()).at("/data/id").asText());

        // Upload Course Cover -> public key served cleanly
        MvcResult coverRes = mockMvc.perform(multipart("/api/v1/teacher/courses/" + courseId + "/cover")
                        .file(new MockMultipartFile("file", "cover.png", "image/png", validPng))
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andReturn();
        String coverKey = objectMapper.readTree(coverRes.getResponse().getContentAsString()).at("/data/coverKey").asText();
        assertThat(coverKey).startsWith("public/course-covers/" + courseId + "/");
        mockMvc.perform(get("/api/v1/public/media/images/" + coverKey.substring("public/".length())))
                .andExpect(status().isOk());

        // Moderator CANNOT direct-publish course (403); Teacher Owner CAN direct-publish from DRAFT (200)
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/direct-publish")
                        .header("Authorization", "Bearer " + contentModToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/direct-publish")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"));

        // Verify content_reviews recorded SUBMIT, APPROVE, PUBLISH for direct-published course
        List<String> courseReviewActions = jdbcClient.sql(
                        "SELECT action FROM content_reviews WHERE entity_type = 'COURSE' AND entity_id = :cid ORDER BY id ASC")
                .param("cid", courseId)
                .query(String.class)
                .list();
        assertThat(courseReviewActions).containsSubsequence("SUBMIT", "APPROVE", "PUBLISH");

        // Create Section
        MvcResult secRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateSectionRequest("الباب الأول", 0))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID sectionId = UUID.fromString(objectMapper.readTree(secRes.getResponse().getContentAsString()).at("/data/id").asText());

        // Moderator with VIDEO_UPLOAD ONLY cannot create or link lessons (403)
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections/" + sectionId + "/lessons")
                        .header("Authorization", "Bearer " + videoOnlyModToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateLessonRequest(
                                "ممنوع", "وصف", 0, false, 5, videoAssetId, LessonDeliveryType.VIDEO, null, null))))
                .andExpect(status().isForbidden());

        // 4A. VIDEO lesson without videoAssetId -> direct-publish MUST fail (409 CAT-012)
        MvcResult videoNoAssetLessonRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections/" + sectionId + "/lessons")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateLessonRequest(
                                "حصة فيديو بدون ملف", "وصف", 0, false, 5, null, LessonDeliveryType.VIDEO, null, null))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID videoNoAssetLessonId = UUID.fromString(
                objectMapper.readTree(videoNoAssetLessonRes.getResponse().getContentAsString()).at("/data/id").asText());
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + videoNoAssetLessonId + "/direct-publish")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CAT-012"));

        // 4B. Valid VIDEO lesson linked to READY local video -> upload thumbnail + multipart PDF + direct-publish
        MvcResult videoLessonRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections/" + sectionId + "/lessons")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateLessonRequest(
                                "المحاضرة الأولى — الفيديو المحمي", "شرح كامل", 1, false, 5, videoAssetId, LessonDeliveryType.VIDEO, null, null))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID videoLessonId = UUID.fromString(
                objectMapper.readTree(videoLessonRes.getResponse().getContentAsString()).at("/data/id").asText());

        // Lesson thumbnail upload
        mockMvc.perform(multipart("/api/v1/teacher/courses/" + courseId + "/lessons/" + videoLessonId + "/thumbnail")
                        .file(new MockMultipartFile("file", "thumb.png", "image/png", validPng))
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.thumbnailKey").isNotEmpty());

        // Invalid PDF tests: spoofed EXE, missing %%EOF trailer, and oversized > 64KB
        mockMvc.perform(multipart("/api/v1/teacher/courses/" + courseId + "/lessons/" + videoLessonId + "/attachments/upload")
                        .file(new MockMultipartFile("file", "evil.pdf", "application/pdf", "MZ_FAKE_EXE_HEADER".getBytes(StandardCharsets.UTF_8)))
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MED-010"));

        mockMvc.perform(multipart("/api/v1/teacher/courses/" + courseId + "/lessons/" + videoLessonId + "/attachments/upload")
                        .file(new MockMultipartFile("file", "truncated.pdf", "application/pdf", "%PDF-1.7\n1 0 obj\n".getBytes(StandardCharsets.UTF_8)))
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MED-010"));

        byte[] oversizedPdf = new byte[70_000];
        byte[] pdfHead = "%PDF-1.7\n".getBytes(StandardCharsets.ISO_8859_1);
        byte[] pdfTail = "\n%%EOF\n".getBytes(StandardCharsets.ISO_8859_1);
        System.arraycopy(pdfHead, 0, oversizedPdf, 0, pdfHead.length);
        System.arraycopy(pdfTail, 0, oversizedPdf, oversizedPdf.length - pdfTail.length, pdfTail.length);
        mockMvc.perform(multipart("/api/v1/teacher/courses/" + courseId + "/lessons/" + videoLessonId + "/attachments/upload")
                        .file(new MockMultipartFile("file", "huge.pdf", "application/pdf", oversizedPdf))
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GEN-002"));

        // Path-traversal attempt in PDF filename -> MUST be rejected (400 GEN-002)
        byte[] validPdfBytes = "%PDF-1.7\n1 0 obj<<>>endobj\ntrailer<<>>\n%%EOF\n".getBytes(StandardCharsets.ISO_8859_1);
        mockMvc.perform(multipart("/api/v1/teacher/courses/" + courseId + "/lessons/" + videoLessonId + "/attachments/upload")
                        .file(new MockMultipartFile("file", "../../etc/ohm_notes.pdf", "application/pdf", validPdfBytes))
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GEN-002"));

        // Valid PDF upload -> 201 Created, private server-generated key, actual byte size
        MvcResult pdfUploadRes = mockMvc.perform(multipart("/api/v1/teacher/courses/" + courseId + "/lessons/" + videoLessonId + "/attachments/upload")
                        .file(new MockMultipartFile("file", "ohm_notes_2026.pdf", "application/pdf", validPdfBytes))
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode pdfAttNode = objectMapper.readTree(pdfUploadRes.getResponse().getContentAsString()).at("/data");
        String pdfAttId = pdfAttNode.get("id").asText();
        String pdfFileKey = pdfAttNode.get("fileKey").asText();
        String pdfFileName = pdfAttNode.get("fileName").asText();
        assertThat(pdfFileKey).startsWith("attachments/" + teacherA.id() + "/" + courseId + "/" + videoLessonId + "/");
        assertThat(pdfFileKey).doesNotContain("..");
        assertThat(pdfFileName).isEqualTo("ohm_notes_2026.pdf");
        assertThat(pdfAttNode.get("sizeBytes").asInt()).isEqualTo(validPdfBytes.length);

        // Private PDF cannot be accessed via public images endpoint
        mockMvc.perform(get("/api/v1/public/media/images/attachments/" + teacherA.id() + "/ohm_notes_2026.pdf"))
                .andExpect(status().is4xxClientError());

        // Publish the valid VIDEO lesson directly
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + videoLessonId + "/direct-publish")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"));

        // Teacher verifies private PDF download via short-lived signed ticket -> 200 PDF bytes
        MvcResult pdfTicketRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + videoLessonId + "/attachments/" + pdfAttId + "/ticket")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andReturn();
        String pdfDownloadUrl = objectMapper.readTree(pdfTicketRes.getResponse().getContentAsString())
                .at("/data/downloadUrl").asText();
        URI pdfDlUri = URI.create(pdfDownloadUrl);
        MvcResult pdfDownloaded = mockMvc.perform(get(pdfDlUri.getRawPath() + "?" + pdfDlUri.getRawQuery()))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(pdfDownloaded.getResponse().getContentAsByteArray()).isEqualTo(validPdfBytes);

        // 4C. READING lesson without video: empty rejected -> with contentText published -> student completes without 60% rule
        MvcResult emptyReadingRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections/" + sectionId + "/lessons")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateLessonRequest(
                                "درس قراءة فارغ", "وصف", 2, false, null, null, LessonDeliveryType.READING, null, null))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID emptyReadingId = UUID.fromString(
                objectMapper.readTree(emptyReadingRes.getResponse().getContentAsString()).at("/data/id").asText());
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + emptyReadingId + "/direct-publish")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CAT-012"));

        // Reading lesson with an attached UPLOADING/CANCELED video is ALSO blocked until detached or READY
        MvcResult stalledReadingRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections/" + sectionId + "/lessons")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateLessonRequest(
                                "درس قراءة بفيديو غير جاهز", "وصف", 3, false, null, UUID.fromString(cancelAssetId),
                                LessonDeliveryType.READING, "محتوى نصي معتمد للقراءة", null))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID stalledReadingId = UUID.fromString(
                objectMapper.readTree(stalledReadingRes.getResponse().getContentAsString()).at("/data/id").asText());
        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + stalledReadingId + "/direct-publish")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CAT-012"));

        // Valid READING lesson without video -> publishes cleanly!
        MvcResult readingLessonRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/sections/" + sectionId + "/lessons")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateLessonRequest(
                                "ملخص قوانين الفصل الأول — قراءة", "ملخص شامل", 4, false, null, null,
                                LessonDeliveryType.READING, "نص علمي معتمد يشرح قوانين كيرشوف بالتفصيل مع أمثلة محلولة.", null))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID readingLessonId = UUID.fromString(
                objectMapper.readTree(readingLessonRes.getResponse().getContentAsString()).at("/data/id").asText());

        mockMvc.perform(post("/api/v1/teacher/courses/" + courseId + "/lessons/" + readingLessonId + "/direct-publish")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.data.deliveryType").value("READING"));

        // =========================================================================
        // 5. STUDENT ENROLLMENT BOUNDARIES, LOCAL PLAYBACK & READING LESSON COMPLETION
        // =========================================================================
        enrollmentRepository.saveAndFlush(Enrollment.createOpenEnded(
                enrolledStudent.id(),
                courseId,
                EnrollmentSource.CODE
        ));

        // Unenrolled student is blocked from protected video playback (403)
        mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/lessons/" + videoLessonId + "/playback")
                        .header("Authorization", "Bearer " + unenrolledStudentToken)
                        .header("X-Device-Fingerprint", "wave04-other-fp-" + runId))
                .andExpect(status().isForbidden());

        // Enrolled student receives signed local playback URL and streams 206 Partial Content!
        MvcResult studentPlaybackRes = mockMvc.perform(post("/api/v1/student/courses/" + courseId + "/lessons/" + videoLessonId + "/playback")
                        .header("Authorization", "Bearer " + enrolledStudentToken)
                        .header("X-Device-Fingerprint", studentDeviceFp))
                .andExpect(status().isOk())
                .andReturn();
        String studentStreamUrl = objectMapper.readTree(studentPlaybackRes.getResponse().getContentAsString())
                .at("/data/hlsUrl").asText();
        assertThat(studentStreamUrl).doesNotContain("mock-cdn.local");
        URI stStreamUri = URI.create(studentStreamUrl);
        mockMvc.perform(get(stStreamUri.getRawPath() + "?" + stStreamUri.getRawQuery())
                        .header(HttpHeaders.RANGE, "bytes=0-31"))
                .andExpect(status().isPartialContent());

        // Enrolled student reads READING lesson and completes it immediately WITHOUT 60% video watch requirement!
        mockMvc.perform(get("/api/v1/student/courses/" + courseId + "/lessons/" + readingLessonId)
                        .header("Authorization", "Bearer " + enrolledStudentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deliveryType").value("READING"))
                .andExpect(jsonPath("$.data.contentText").value("نص علمي معتمد يشرح قوانين كيرشوف بالتفصيل مع أمثلة محلولة."));

        mockMvc.perform(put("/api/v1/student/courses/" + courseId + "/lessons/" + readingLessonId + "/progress")
                        .header("Authorization", "Bearer " + enrolledStudentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lastPositionSec\":0,\"watchedDeltaSec\":0,\"markCompleted\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"))
                .andExpect(jsonPath("$.data.completed").value(true))
                .andExpect(jsonPath("$.data.completionPercent").value(100));

        // =========================================================================
        // 6. RESTRICTED QUESTION IMAGES: HMAC-signed access ONLY (never public, tenant-isolated)
        // =========================================================================
        MvcResult qImgRes = mockMvc.perform(multipart("/api/v1/teacher/questions/images")
                        .file(new MockMultipartFile("file", "circuit.png", "image/png", validPng))
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode qImgData = objectMapper.readTree(qImgRes.getResponse().getContentAsString()).at("/data");
        String qImageKey = qImgData.get("imageKey").asText();
        String qSignedUrl = qImgData.get("imageUrl").asText();
        assertThat(qImageKey).startsWith("private/questions/" + teacherA.id() + "/");
        assertThat(qSignedUrl).startsWith("/api/v1/public/media/restricted/questions/" + teacherA.id() + "/");

        // Public images endpoint MUST reject `questions` category (400/404)
        String qFileName = qImageKey.substring(("private/questions/" + teacherA.id() + "/").length());
        mockMvc.perform(get("/api/v1/public/media/images/questions/" + teacherA.id() + "/" + qFileName))
                .andExpect(status().is4xxClientError());

        // Restricted endpoint WITHOUT valid HMAC signature -> 403 Forbidden
        mockMvc.perform(get("/api/v1/public/media/restricted/questions/" + teacherA.id() + "/" + qFileName)
                        .param("expires", "4102444800")
                        .param("sig", "invalid-hmac"))
                .andExpect(status().isForbidden());

        // Restricted endpoint WITH server-minted HMAC signature -> 200 OK
        URI qSignedUri = URI.create(qSignedUrl);
        mockMvc.perform(get(qSignedUri.getRawPath() + "?" + qSignedUri.getRawQuery()))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/png"));

        // Teacher B CANNOT attach Teacher A's private question image key to Teacher B's question!
        mockMvc.perform(post("/api/v1/teacher/questions")
                        .header("Authorization", "Bearer " + teacherBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"ESSAY\",\"prompt\":\"سؤال معزول\",\"imageKey\":\"" + qImageKey + "\",\"marks\":5,\"difficulty\":\"MEDIUM\"}"))
                .andExpect(status().is4xxClientError());
    }

    private UUID inviteModeratorWithPermissions(
            MockMvc mockMvc,
            String teacherToken,
            String fullName,
            String phone,
            String password,
            List<String> permissions) throws Exception {
        String inviteBody = objectMapper.writeValueAsString(Map.of(
                "fullName", fullName,
                "phone", phone,
                "temporaryPassword", password,
                "bundle", "CONTENT"
        ));
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/staff/invite")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(inviteBody))
                .andExpect(status().isCreated())
                .andReturn();
        UUID staffUserId = UUID.fromString(
                objectMapper.readTree(res.getResponse().getContentAsString()).at("/data/staffUserId").asText());
        mockMvc.perform(put("/api/v1/teacher/staff/" + staffUserId + "/permissions")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("permissions", permissions))))
                .andExpect(status().isOk());
        return staffUserId;
    }

    private void createTeacherSpace(MockMvc mockMvc, String adminToken, UUID teacherId, String displayName, String slug) throws Exception {
        CreateTeacherSpaceRequest req = new CreateTeacherSpaceRequest(teacherId, displayName, slug, "الفيزياء", "نبذة", 5000, 15);
        mockMvc.perform(post("/api/v1/admin/teachers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated());
    }

    private String login(MockMvc mockMvc, String phone, String password, String deviceFingerprint) throws Exception {
        LoginRequest req = new LoginRequest(phone, password, deviceFingerprint, deviceFingerprint != null ? "Mobile" : null);
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString())
                .at("/data/accessToken/accessToken").asText();
    }

    private static byte[] buildPngImage(int width, int height) throws Exception {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(17, 42, 70));
        g.fillRect(0, 0, width, height);
        g.setColor(new Color(87, 142, 126));
        g.fillOval(8, 8, width - 16, height - 16);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    private static byte[] buildJpegWithExifMarker(int width, int height, String secretExifPayload) throws Exception {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(87, 142, 126));
        g.fillRect(0, 0, width, height);
        g.dispose();
        ByteArrayOutputStream rawJpeg = new ByteArrayOutputStream();
        ImageIO.write(img, "jpg", rawJpeg);
        byte[] cleanJpeg = rawJpeg.toByteArray();

        // Inject a synthetic JPEG APP1 (0xFF 0xE1) EXIF segment right after SOI (0xFF 0xD8)
        byte[] exifBytes = ("Exif\0\0" + secretExifPayload).getBytes(StandardCharsets.ISO_8859_1);
        int segLen = exifBytes.length + 2;
        ByteArrayOutputStream withExif = new ByteArrayOutputStream();
        withExif.write(0xFF);
        withExif.write(0xD8);
        withExif.write(0xFF);
        withExif.write(0xE1);
        withExif.write((segLen >> 8) & 0xFF);
        withExif.write(segLen & 0xFF);
        withExif.write(exifBytes);
        withExif.write(cleanJpeg, 2, cleanJpeg.length - 2);
        return withExif.toByteArray();
    }
}
