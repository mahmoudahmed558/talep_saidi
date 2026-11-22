package com.elsaidi.TalebSaidi.enrollment.api;

import com.elsaidi.TalebSaidi.catalog.api.CreateCourseRequest;
import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.GradeLevel;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.teacherspace.api.AddStaffRequest;
import com.elsaidi.TalebSaidi.teacherspace.api.CreateTeacherSpaceRequest;
import com.elsaidi.TalebSaidi.teacherspace.api.ModifyStaffPermissionsRequest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@EnabledIf("isPostgres18Available")
@DisplayName("Activation Code Printable Export (CSV/PDF) API Integration Tests (ENR-004)")
class ActivationCodeExportApiIntegrationTest {

    private static final Pattern CODE_PATTERN = Pattern.compile("[0-9A-Z]{4}-[0-9A-Z]{4}-[0-9A-Z]{4}-[0-9A-Z]{4}");

    private static Postgres18TestServer postgres;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private RateLimitStore rateLimitStore;
    @Autowired private JdbcTemplate jdbcTemplate;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    private static boolean fixtureReady = false;
    private static UUID teacherAId;
    private static String teacherAToken;
    private static String teacherBToken;
    private static String moderatorAToken;
    private static String studentToken;
    private static String supportToken;
    private static UUID courseAId;

    static boolean isPostgres18Available() {
        return Postgres18TestServer.isAvailable();
    }

    @BeforeAll
    static void startPostgres() {
        fixtureReady = false;
        postgres = Postgres18TestServer.start();
    }

    @AfterAll
    static void stopPostgres() {
        fixtureReady = false;
        if (postgres != null) {
            postgres.close();
        }
    }

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        if (postgres != null) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl);
            registry.add("spring.datasource.username", postgres::getUsername);
            registry.add("spring.datasource.password", postgres::getPassword);
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        rateLimitStore.resetLocalCounters();
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();

        if (!fixtureReady) {
            String pass = "Export#Test2026";
            String hash = passwordHashService.hash(pass);
            String runId = String.format(java.util.Locale.ROOT, "%06d", Math.abs(UUID.randomUUID().hashCode() % 900000) + 100000);

            userLifecycleService.createAccount("010" + runId + "01", "exp-admin" + runId + "@test.com", hash, "Super Admin", UserRole.SUPER_ADMIN, true);
            String adminToken = loginAndGetToken("010" + runId + "01", pass);

            UserAccountView ta = userLifecycleService.createAccount("010" + runId + "02", "exp-ta" + runId + "@test.com", hash, "الأستاذ طارق", UserRole.TEACHER, true);
            teacherAId = ta.id();
            teacherAToken = loginAndGetToken("010" + runId + "02", pass);

            UserAccountView tb = userLifecycleService.createAccount("010" + runId + "03", "exp-tb" + runId + "@test.com", hash, "الأستاذ سامي", UserRole.TEACHER, true);
            teacherBToken = loginAndGetToken("010" + runId + "03", pass);

            UserAccountView modA = userLifecycleService.createAccount("010" + runId + "04", "exp-moda" + runId + "@test.com", hash, "مساعد طارق", UserRole.MODERATOR, true);
            userLifecycleService.createStudentAccount("010" + runId + "05", "exp-st" + runId + "@test.com", hash, "كريم حسن", GradeLevel.SEC_3, "أسيوط", "01099990001", true);
            studentToken = loginAndGetToken("010" + runId + "05", pass);

            userLifecycleService.createAccount("010" + runId + "06", "exp-sup" + runId + "@test.com", hash, "دعم فني", UserRole.SUPPORT, true);
            supportToken = loginAndGetToken("010" + runId + "06", pass);

            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherAId, "مستر طارق فيزياء", "tarek-phys-" + runId, "فيزياء", "نبذة", 5000, 10))))
                    .andExpect(status().isCreated());

            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    tb.id(), "مستر سامي رياضة", "sami-math-" + runId, "رياضيات", "نبذة", 5000, 10))))
                    .andExpect(status().isCreated());

            // Assign Moderator A with ALL staff permissions — still must NOT be able to export activation codes (BR-02)
            mockMvc.perform(post("/api/v1/teacher/staff")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new AddStaffRequest(modA.id()))))
                    .andExpect(status().isCreated());
            mockMvc.perform(post("/api/v1/teacher/staff/" + modA.id() + "/permissions/grant")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new ModifyStaffPermissionsRequest(
                                    Set.of(StaffPermission.CONTENT_WRITE, StaffPermission.STUDENTS_VIEW, StaffPermission.REPORTS_VIEW)))))
                    .andExpect(status().isOk());
            moderatorAToken = loginAndGetToken("010" + runId + "04", pass);

            MvcResult caRes = mockMvc.perform(post("/api/v1/teacher/courses")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateCourseRequest(
                                    "فيزياء الثانوية العامة - Physics 3rd Sec", "phys-3sec-export", "كورس الفيزياء", CourseGradeLevel.SEC_3, "covers/p.jpg", 25000, "EGP"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            courseAId = UUID.fromString(objectMapper.readTree(caRes.getResponse().getContentAsString()).path("data").path("id").asText());

            mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/submit").header("Authorization", "Bearer " + teacherAToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/approve").header("Authorization", "Bearer " + teacherAToken)).andExpect(status().isOk());
            mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/publish").header("Authorization", "Bearer " + teacherAToken)).andExpect(status().isOk());

            fixtureReady = true;
        }
    }

    @Test
    @DisplayName("ENR-004: Teacher exports newly created batch as UTF-8 CSV once, second export returns 410 GONE, audit recorded without leaking codes")
    void teacherCanExportCsvOnceThenBurnedAndAudited() throws Exception {
        MvcResult createRes = mockMvc.perform(post("/api/v1/teacher/activation-batches")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateActivationCodeBatchRequest(
                                courseAId, 5, Instant.now().plus(60, ChronoUnit.DAYS), "دفعة سنتر المنيا"))))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode data = objectMapper.readTree(createRes.getResponse().getContentAsString()).path("data");
        UUID batchId = UUID.fromString(data.path("id").asText());
        List<String> mintedCodes = new ArrayList<>();
        data.path("codes").forEach(c -> mintedCodes.add(c.asText()));
        assertThat(mintedCodes).hasSize(5);

        // Unauthorized & cross-tenant probes BEFORE export must be blocked AND must NOT burn Teacher A's staging file
        mockMvc.perform(post("/api/v1/teacher/activation-batches/" + batchId + "/export?format=CSV"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/teacher/activation-batches/" + batchId + "/export?format=CSV")
                        .header("Authorization", "Bearer " + teacherBToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/v1/teacher/activation-batches/" + batchId + "/export?format=CSV")
                        .header("Authorization", "Bearer " + moderatorAToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/teacher/activation-batches/" + batchId + "/export?format=CSV")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/teacher/activation-batches/" + batchId + "/export?format=CSV")
                        .header("Authorization", "Bearer " + supportToken))
                .andExpect(status().isForbidden());

        // Owning Teacher A exports as CSV -> 200 OK with security headers & valid CSV
        MvcResult exportRes = mockMvc.perform(post("/api/v1/teacher/activation-batches/" + batchId + "/export?format=CSV")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, org.hamcrest.Matchers.containsString("text/csv")))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, org.hamcrest.Matchers.containsString("activation-codes-" + batchId + ".csv")))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Security-Policy", "default-src 'none'"))
                .andReturn();

        byte[] csvBytes = exportRes.getResponse().getContentAsByteArray();
        assertThat(csvBytes[0]).isEqualTo((byte) 0xEF);
        assertThat(csvBytes[1]).isEqualTo((byte) 0xBB);
        assertThat(csvBytes[2]).isEqualTo((byte) 0xBF);

        String csvText = new String(csvBytes, StandardCharsets.UTF_8);
        assertThat(csvText).contains("serial,activation_code,batch_id,course_title,expires_at,note");
        for (String code : mintedCodes) {
            assertThat(csvText).contains(code);
        }

        // Second export attempt MUST fail with 410 GONE ENR-001 (codes cannot be re-exported!)
        mockMvc.perform(post("/api/v1/teacher/activation-batches/" + batchId + "/export?format=CSV")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("ENR-001"));

        // Verify export audit entry exists AND contains ZERO plaintext codes
        List<Map<String, Object>> audits = jdbcTemplate.queryForList(
                "SELECT actor_id, action, entity_type, entity_id, meta::text AS meta_text FROM audit_log " +
                        "WHERE action = 'ACTIVATION_BATCH_EXPORTED' AND entity_id = ?",
                batchId.toString());
        assertThat(audits).hasSize(1);
        assertThat(audits.get(0).get("actor_id")).isEqualTo(teacherAId);
        String metaText = (String) audits.get(0).get("meta_text");
        assertThat(metaText).contains("\"format\": \"CSV\"");
        assertThat(metaText).contains("\"quantity\": 5");
        for (String code : mintedCodes) {
            assertThat(metaText).doesNotContain(code);
        }
    }

    @Test
    @DisplayName("ENR-004: Teacher exports batch of 15 codes as printable multi-page PDF 1.4 sheet and cannot re-export")
    void teacherCanExportPrintableMultiPagePdfOnce() throws Exception {
        MvcResult createRes = mockMvc.perform(post("/api/v1/teacher/activation-batches")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateActivationCodeBatchRequest(
                                courseAId, 15, Instant.now().plus(30, ChronoUnit.DAYS), "Sohag Print Batch"))))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode data = objectMapper.readTree(createRes.getResponse().getContentAsString()).path("data");
        UUID batchId = UUID.fromString(data.path("id").asText());
        List<String> mintedCodes = new ArrayList<>();
        data.path("codes").forEach(c -> mintedCodes.add(c.asText()));

        MvcResult pdfRes = mockMvc.perform(post("/api/v1/teacher/activation-batches/" + batchId + "/export?format=PDF")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/pdf"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, org.hamcrest.Matchers.containsString("activation-codes-" + batchId + ".pdf")))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, org.hamcrest.Matchers.containsString("no-store")))
                .andReturn();

        String pdfText = new String(pdfRes.getResponse().getContentAsByteArray(), StandardCharsets.ISO_8859_1);
        assertThat(pdfText).startsWith("%PDF-1.4\n");
        assertThat(pdfText).contains("/Count 2");
        assertThat(pdfText).endsWith("%%EOF\n");
        for (String code : mintedCodes) {
            assertThat(pdfText).contains(code);
        }

        // Re-export blocked
        mockMvc.perform(post("/api/v1/teacher/activation-batches/" + batchId + "/export?format=PDF")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("ENR-001"));
    }

    @Test
    @DisplayName("ENR-004: Atomic create-and-export endpoint mints PDF directly, burns staging, audits both events, and exported code redeems cleanly")
    void createAndExportAtomicFlowWorksAndRedeemableByStudent() throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/teacher/activation-batches/export?format=PDF")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateActivationCodeBatchRequest(
                                courseAId, 3, Instant.now().plus(90, ChronoUnit.DAYS), "Direct PDF Print"))))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/pdf"))
                .andExpect(header().exists("X-Activation-Batch-Id"))
                .andExpect(header().string("X-Activation-Code-Count", "3"))
                .andReturn();

        String batchId = res.getResponse().getHeader("X-Activation-Batch-Id");
        String pdfText = new String(res.getResponse().getContentAsByteArray(), StandardCharsets.ISO_8859_1);
        assertThat(pdfText).startsWith("%PDF-1.4\n");

        // Extract a printed activation code from the PDF
        Matcher matcher = CODE_PATTERN.matcher(pdfText);
        assertThat(matcher.find()).isTrue();
        String printedCode = matcher.group();

        // Trying to re-export this batch afterwards MUST fail with 410 GONE
        mockMvc.perform(post("/api/v1/teacher/activation-batches/" + batchId + "/export?format=CSV")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("ENR-001"));

        // Student can redeem the printed code from the PDF successfully!
        mockMvc.perform(post("/api/v1/student/activation-codes/redeem")
                        .header("Authorization", "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RedeemActivationCodeRequest(printedCode))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.courseId").value(courseAId.toString()))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));
    }

    private String loginAndGetToken(String phone, String password) throws Exception {
        MvcResult loginRes = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(phone, password))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(loginRes.getResponse().getContentAsString())
                .at("/data/accessToken/accessToken").asText();
    }
}
