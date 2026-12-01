package com.elsaidi.TalebSaidi.quality;

import com.elsaidi.TalebSaidi.assessment.api.BatchCreateQuestionsRequest;
import com.elsaidi.TalebSaidi.assessment.api.BatchQuestionItemRequest;
import com.elsaidi.TalebSaidi.assessment.api.CreateExamRequest;
import com.elsaidi.TalebSaidi.assessment.api.CreateHomeworkRequest;
import com.elsaidi.TalebSaidi.assessment.api.CreateQuestionGroupRequest;
import com.elsaidi.TalebSaidi.assessment.api.QuestionOptionRequest;
import com.elsaidi.TalebSaidi.assessment.domain.AnswerRevealPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.ExamResultPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.ExplanationPolicy;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionDifficulty;
import com.elsaidi.TalebSaidi.assessment.domain.QuestionType;
import com.elsaidi.TalebSaidi.assessment.domain.ScoreAggregationPolicy;
import com.elsaidi.TalebSaidi.catalog.api.CreateCourseRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateLessonRequest;
import com.elsaidi.TalebSaidi.catalog.api.CreateSectionRequest;
import com.elsaidi.TalebSaidi.catalog.domain.CourseGradeLevel;
import com.elsaidi.TalebSaidi.catalog.domain.LessonDeliveryType;
import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.common.security.RateLimitStore;
import com.elsaidi.TalebSaidi.common.security.StaffPermission;
import com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer;
import com.elsaidi.TalebSaidi.identity.api.LoginRequest;
import com.elsaidi.TalebSaidi.identity.api.UserAccountView;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.application.UserLifecycleService;
import com.elsaidi.TalebSaidi.identity.domain.UserRole;
import com.elsaidi.TalebSaidi.teacherspace.api.CreateTeacherSpaceRequest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.Deflater;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.anyOf;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Repair Wave 06 comprehensive acceptance verification suite (PROMPT 06 — ISS-06):
 * <ul>
 *   <li>Single Arabic question sheet, multi-question sheet, mathematical/physics equations, and
 *       strict non-hallucination when no correct answer is marked ({@code suggestedCorrectIndices == null}).</li>
 *   <li>Multi-page PDF extraction (UTF-16BE + FlateDecode streams), blurry/skewed image quality warnings,
 *       external Vision HTTP adapter with zero PII leakage, and Vision-unavailable graceful fallback.</li>
 *   <li>Guardrails: magic-byte spoof rejection, max files, max bytes, max PDF pages, max batch items,
 *       rate limiting, and zero temporary file leakage.</li>
 *   <li>Question Groups with defaults + per-question overrides, 50-question & 150-question atomic batches,
 *       100% transaction rollback when 1 question in batch is invalid, and {@code Idempotency-Key} replay.</li>
 *   <li>Cross-tenant isolation (API + DB composite FK {@code fk_question_group_teacher}), group assembly
 *       strictly into {@code DRAFT}/{@code REJECTED} assessments, soft-archive snapshot preservation, and
 *       {@code MODERATOR} ({@code QUESTION_WRITE} + {@code EXAM_DRAFT}) governance vs publish block.</li>
 * </ul>
 */
@SpringBootTest
@EnabledIf("com.elsaidi.TalebSaidi.common.testsupport.Postgres18TestServer#isAvailable")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class Wave06QuestionGroupsAndSmartImportIntegrationTest {

    private static Postgres18TestServer postgres;
    private static HttpServer mockVisionServer;
    private static final AtomicInteger visionResponseStatus = new AtomicInteger(200);
    private static final AtomicReference<String> visionResponseJson = new AtomicReference<>("");
    private static final AtomicReference<String> lastVisionRequestBody = new AtomicReference<>("");

    @BeforeAll
    static void startInfra() throws Exception {
        fixtureReady = false;
        postgres = Postgres18TestServer.start();
        mockVisionServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mockVisionServer.createContext("/v1/vision", exchange -> {
            byte[] reqBytes = exchange.getRequestBody().readAllBytes();
            lastVisionRequestBody.set(new String(reqBytes, StandardCharsets.UTF_8));
            int code = visionResponseStatus.get();
            byte[] body = visionResponseJson.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
            exchange.sendResponseHeaders(code, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        mockVisionServer.start();
    }

    @AfterAll
    static void stopInfra() {
        fixtureReady = false;
        if (mockVisionServer != null) {
            mockVisionServer.stop(0);
        }
        if (postgres != null) {
            postgres.close();
        }
    }

    @DynamicPropertySource
    static void configureDatasource(DynamicPropertyRegistry registry) {
        if (postgres != null) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl);
            registry.add("spring.datasource.username", postgres::getUsername);
            registry.add("spring.datasource.password", postgres::getPassword);
        }
    }

    @Autowired private WebApplicationContext context;
    @Autowired private UserLifecycleService userLifecycleService;
    @Autowired private PasswordHashService passwordHashService;
    @Autowired private RateLimitStore rateLimitStore;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private AppProperties appProperties;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    private static boolean fixtureReady = false;
    private static final String PASSWORD = "Wave06#SecurePassword";
    private static UUID teacherAId;
    private static String teacherAToken;
    private static UUID moderatorAId;
    private static String moderatorAToken;
    private static UUID teacherBId;
    private static String teacherBToken;
    private static UUID courseAId;
    private static UUID lessonAId;

    @BeforeEach
    void setUp() throws Exception {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        rateLimitStore.resetLocalCounters();

        // Reset question-import properties to clean defaults before each test
        AppProperties.QuestionImportProperties props = appProperties.getQuestionImport();
        props.setProvider("auto");
        props.setVisionEndpointUrl("http://127.0.0.1:" + mockVisionServer.getAddress().getPort() + "/v1/vision");
        props.setVisionApiKey("");
        props.setMaxFiles(10);
        props.setMaxTotalBytes(15_728_640L);
        props.setMaxPdfPages(20);
        props.setMaxQuestionsPerBatch(150);
        props.setExtractionsPerTeacherPerHour(30);

        if (!fixtureReady) {
            String runId = String.format(Locale.ROOT, "%06d", Math.abs(UUID.randomUUID().hashCode() % 800000) + 100000);
            String hash = passwordHashService.hash(PASSWORD);

            userLifecycleService.createAccount("010" + runId + "01", "w6-admin-" + runId + "@saidi.eg", hash, "مدير الموجة السادسة", UserRole.SUPER_ADMIN, true);
            String adminToken = loginAndGetToken("010" + runId + "01", PASSWORD);

            UserAccountView tA = userLifecycleService.createAccount("010" + runId + "02", "w6-ta-" + runId + "@saidi.eg", hash, "الأستاذ محمود الفيزياء", UserRole.TEACHER, true);
            teacherAId = tA.id();
            teacherAToken = loginAndGetToken("010" + runId + "02", PASSWORD);

            UserAccountView mA = userLifecycleService.createAccount("010" + runId + "03", "w6-ma-" + runId + "@saidi.eg", hash, "المعاون أحمد بنك الأسئلة", UserRole.MODERATOR, true);
            moderatorAId = mA.id();
            moderatorAToken = loginAndGetToken("010" + runId + "03", PASSWORD);

            UserAccountView tB = userLifecycleService.createAccount("010" + runId + "04", "w6-tb-" + runId + "@saidi.eg", hash, "الأستاذ سامي الكيمياء", UserRole.TEACHER, true);
            teacherBId = tB.id();
            teacherBToken = loginAndGetToken("010" + runId + "04", PASSWORD);

            // Provision Teacher A & Teacher B spaces
            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherAId, "ديوان الفيزياء أ", "w6-physics-" + runId, "الفيزياء", "وصف", 2000, 5))))
                    .andExpect(status().isCreated());

            mockMvc.perform(post("/api/v1/admin/teachers")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateTeacherSpaceRequest(
                                    teacherBId, "ديوان الكيمياء ب", "w6-chem-" + runId, "الكيمياء", "وصف", 2000, 5))))
                    .andExpect(status().isCreated());

            // Attach Moderator A to Teacher A with QUESTION_WRITE + EXAM_DRAFT ONLY
            mockMvc.perform(post("/api/v1/teacher/staff")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"staffUserId\":\"" + moderatorAId + "\"}"))
                    .andExpect(status().isCreated());
            mockMvc.perform(put("/api/v1/teacher/staff/" + moderatorAId + "/permissions")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"permissions\":[\"" + StaffPermission.QUESTION_WRITE.name() + "\",\"" + StaffPermission.EXAM_DRAFT.name() + "\"]}"))
                    .andExpect(status().isOk());

            // Seed Course & Lesson for Teacher A
            MvcResult cRes = mockMvc.perform(post("/api/v1/teacher/courses")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateCourseRequest(
                                    "فيزياء الثانوية العامة", "w6-course-" + runId, "وصف", CourseGradeLevel.SEC_3, null, 15000, "EGP"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            courseAId = UUID.fromString(objectMapper.readTree(cRes.getResponse().getContentAsString()).at("/data/id").asText());

            MvcResult sRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/sections")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateSectionRequest("الباب الأول", 0))))
                    .andExpect(status().isCreated())
                    .andReturn();
            UUID secId = UUID.fromString(objectMapper.readTree(sRes.getResponse().getContentAsString()).at("/data/id").asText());

            MvcResult lRes = mockMvc.perform(post("/api/v1/teacher/courses/" + courseAId + "/sections/" + secId + "/lessons")
                            .header("Authorization", "Bearer " + teacherAToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateLessonRequest(
                                    "قانون أوم", "ملخص", 0, true, null, null,
                                    LessonDeliveryType.READING, "محتوى نصي غني للحصة التعليمية", null))))
                    .andExpect(status().isCreated())
                    .andReturn();
            lessonAId = UUID.fromString(objectMapper.readTree(lRes.getResponse().getContentAsString()).at("/data/id").asText());

            fixtureReady = true;
        }
    }

    @Test
    @Order(1)
    @DisplayName("W6-01: Single Arabic question, multi-question sheet, math equation warning, ZERO hallucinated answers when unmarked, and ZERO auto-save before human review")
    void test01_singleQuestion_multiQuestionSheet_mathEquation_and_missingAnswerNeverInvented() throws Exception {
        long beforeCount = countQuestionsForTeacher(teacherAId);

        // 1A. Single Arabic question sheet
        String singleSheet = """
                س1: ما وحدة قياس شدة التيار الكهربي في النظام الدولي؟
                أ) الفولت
                ب) الأمبير
                ج) الأوم
                د) الكولوم
                الإجابة: ب
                التفسير: يقاس التيار الكهربي بالأمبير.
                """;
        mockMvc.perform(multipart("/api/v1/teacher/questions/extract")
                        .param("rawText", singleSheet)
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(1)))
                .andExpect(jsonPath("$.data.items[0].questionType").value("MCQ_SINGLE"))
                .andExpect(jsonPath("$.data.items[0].choices", hasSize(4)))
                .andExpect(jsonPath("$.data.items[0].suggestedCorrectIndices[0]").value(1))
                .andExpect(jsonPath("$.data.items[0].suggestedAnswer").value("الأمبير"))
                .andExpect(jsonPath("$.data.items[0].explanation").value("يقاس التيار الكهربي بالأمبير."));

        // 1B. Multi-question sheet: Q1 answered, Q2 NO answer marked (MUST be null!), Q3 physics equation
        String multiSheet = """
                1) حاصل ضرب شدة التيار في الزمن يعطي:
                أ) الشحنة الكهربية *
                ب) فرق الجهد
                ج) المقاومة الكهربية
                د) القدرة

                2) أي المواد التالية تتنافر مع المجال المغناطيسي الخارجي؟
                أ) الحديد
                ب) البزموت
                ج) النيكل
                د) الكوبلت

                3) احسب سرعة الجسم عند قاع المستوى المائل من المعادلة v = √(2gh) عندما تتضاعف الارتفاع؟
                أ) تزداد للضعف
                ب) تزداد بمقدار √2
                ج) تقل للنصف
                د) تظل ثابتة
                الإجابة: ب
                """;
        MvcResult multiRes = mockMvc.perform(multipart("/api/v1/teacher/questions/extract")
                        .param("rawText", multiSheet)
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(3)))
                // Q1 has explicit star on index 0
                .andExpect(jsonPath("$.data.items[0].suggestedCorrectIndices[0]").value(0))
                // Q2 has NO answer in source -> MUST BE NULL (never invented!)
                .andExpect(jsonPath("$.data.items[1].suggestedCorrectIndices").value(nullValue()))
                .andExpect(jsonPath("$.data.items[1].suggestedAnswer").value(nullValue()))
                .andExpect(jsonPath("$.data.items[1].requiresHumanReview").value(true))
                // Q3 has math equation √ -> containsMathOrEquation = true & requiresHumanReview = true
                .andExpect(jsonPath("$.data.items[2].containsMathOrEquation").value(true))
                .andExpect(jsonPath("$.data.items[2].requiresHumanReview").value(true))
                .andReturn();

        JsonNode items = objectMapper.readTree(multiRes.getResponse().getContentAsString()).at("/data/items");
        assertThat(items.get(1).path("warnings").toString()).contains("لم تظهر الإجابة الصحيحة");
        assertThat(items.get(2).path("warnings").toString()).contains("معادلات رياضية");

        // Verify extraction NEVER auto-saved anything to DB!
        assertThat(countQuestionsForTeacher(teacherAId)).isEqualTo(beforeCount);

        // Verify attempting to save Q2 directly as MCQ_SINGLE without selecting a correct answer is rejected (400 ASM-003)
        BatchCreateQuestionsRequest unreviewedBatch = new BatchCreateQuestionsRequest(
                "unreviewed-null-ans-" + UUID.randomUUID(),
                null,
                null,
                QuestionType.MCQ_SINGLE,
                QuestionDifficulty.MEDIUM,
                new BigDecimal("2.00"),
                null,
                null,
                List.of(new BatchQuestionItemRequest(
                        QuestionType.MCQ_SINGLE,
                        "أي المواد التالية تتنافر مع المجال المغناطيسي الخارجي؟",
                        null,
                        new BigDecimal("2.00"),
                        null,
                        ExplanationPolicy.AFTER_RESULTS_RELEASE,
                        null,
                        null,
                        QuestionDifficulty.MEDIUM,
                        null,
                        List.of(
                                new QuestionOptionRequest("الحديد", false, 0),
                                new QuestionOptionRequest("البزموت", false, 1),
                                new QuestionOptionRequest("النيكل", false, 2),
                                new QuestionOptionRequest("الكوبلت", false, 3)
                        )
                ))
        );
        mockMvc.perform(post("/api/v1/teacher/questions/batch")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(unreviewedBatch)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ASM-003"));
    }

    @Test
    @Order(2)
    @DisplayName("W6-02: Multi-page PDF FlateDecode UTF-16BE extraction, blurry/skewed image warnings, Vision HTTP adapter (zero PII), and Vision-unavailable fallback")
    void test02_multiPagePdf_blurrySkewedImage_visionAdapter_and_visionUnavailableFallback() throws Exception {
        // 2A. Multi-page PDF (3 pages, FlateDecode compressed streams with UTF-16BE Arabic questions)
        byte[] multiPagePdf = buildMultiPageArabicPdf(List.of(
                "س1: تتناسب شدة التيار طرديًا مع فرق الجهد عند ثبوت الحرارة (صح أم خطأ)\nالإجابة: صح",
                "س2: وحدة قياس الفيض المغناطيسي هي:\nأ) تسلا\nب) ويبر\nج) هنري\nد) فاراد\nالإجابة: ب",
                "س3: علل: يصنع قلب المحول الكهربي من شرائح حديد مطاوع سيليكوني معزولة."
        ));
        MockMultipartFile pdfFile = new MockMultipartFile(
                "files", "physics-sheet-3p.pdf", "application/pdf", multiPagePdf);

        mockMvc.perform(multipart("/api/v1/teacher/questions/extract")
                        .file(pdfFile)
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.providerUsed").value("PDF_TEXT_STREAM"))
                .andExpect(jsonPath("$.data.totalPagesInspected").value(3))
                .andExpect(jsonPath("$.data.items", hasSize(3)))
                .andExpect(jsonPath("$.data.items[0].pageNumber").value(1))
                .andExpect(jsonPath("$.data.items[0].questionType").value("TRUE_FALSE"))
                .andExpect(jsonPath("$.data.items[0].suggestedCorrectIndices[0]").value(0))
                .andExpect(jsonPath("$.data.items[1].pageNumber").value(2))
                .andExpect(jsonPath("$.data.items[1].questionType").value("MCQ_SINGLE"))
                .andExpect(jsonPath("$.data.items[1].suggestedCorrectIndices[0]").value(1))
                .andExpect(jsonPath("$.data.items[2].pageNumber").value(3))
                .andExpect(jsonPath("$.data.items[2].questionType").value("ESSAY"));

        // 2B. Blurry + Low-resolution + Skewed PNG sent to configured Vision HTTP adapter
        appProperties.getQuestionImport().setVisionApiKey("test-vision-secret-key");
        visionResponseStatus.set(200);
        visionResponseJson.set("""
                {
                  "choices": [{
                    "message": {
                      "content": "{\\"items\\":[{\\"stem\\":\\"سؤال مصور غير واضح الإجابة\\",\\"choices\\":[\\"اختيار ١\\",\\"اختيار ٢\\"],\\"questionType\\":\\"MCQ_SINGLE\\",\\"suggestedCorrectIndices\\":null,\\"confidence\\":0.91,\\"containsMathOrEquation\\":false,\\"warnings\\":[]}]}"
                    }
                  }]
                }
                """);

        byte[] blurrySkewedPng = createUniformRasterPng(900, 180); // skewed aspect > 4.2, height < 450 (lowRes), uniform gray (blurry)
        MockMultipartFile imgFile = new MockMultipartFile(
                "files", "tilted-blurry-cam.png", "image/png", blurrySkewedPng);

        MvcResult visionRes = mockMvc.perform(multipart("/api/v1/teacher/questions/extract")
                        .file(imgFile)
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.providerUsed").value("VISION_AI"))
                .andExpect(jsonPath("$.data.items", hasSize(1)))
                .andExpect(jsonPath("$.data.items[0].suggestedCorrectIndices").value(nullValue()))
                .andExpect(jsonPath("$.data.items[0].requiresHumanReview").value(true))
                .andReturn();

        JsonNode visionItem = objectMapper.readTree(visionRes.getResponse().getContentAsString()).at("/data/items/0");
        assertThat(visionItem.path("confidence").asDouble()).isLessThanOrEqualTo(0.58);
        String warningsStr = visionItem.path("warnings").toString();
        assertThat(warningsStr).contains("ضبابية");
        assertThat(warningsStr).contains("مائلة");

        // Privacy Verification: Outbound payload to Vision API MUST NEVER contain teacher/student PII
        String outboundJson = lastVisionRequestBody.get();
        assertThat(outboundJson)
                .doesNotContain(teacherAId.toString())
                .doesNotContain("الأستاذ محمود")
                .doesNotContain("saidi.eg")
                .doesNotContain("test-vision-secret-key");

        // 2C. Vision provider unavailable (HTTP 503) -> image-only fails cleanly with 503 ASM-015, while image + rawText degrades gracefully
        visionResponseStatus.set(503);
        visionResponseJson.set("{\"error\":\"upstream overloaded\"}");

        mockMvc.perform(multipart("/api/v1/teacher/questions/extract")
                        .file(imgFile)
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("ASM-015"));

        mockMvc.perform(multipart("/api/v1/teacher/questions/extract")
                        .file(imgFile)
                        .param("rawText", "س1: ما وحدة الشغل؟\nأ) جول *\nب) وات")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fallbackUsed").value(true))
                .andExpect(jsonPath("$.data.providerUsed").value("VISION_UNAVAILABLE_FALLBACK"))
                .andExpect(jsonPath("$.data.items", hasSize(1)));
    }

    @Test
    @Order(3)
    @DisplayName("W6-03: Guardrails — magic-byte spoof rejection, file count/size/PDF-page limits, rate limit, and zero temporary file leakage")
    void test03_guardrails_spoofedMime_maxFiles_maxSize_maxPdfPages_rateLimit_and_zeroTempFiles() throws Exception {
        Path tempDir = Path.of(System.getProperty("java.io.tmpdir"));
        long tempCountBefore;
        try (var s = Files.list(tempDir)) {
            tempCountBefore = s.filter(p -> p.getFileName().toString().startsWith("taleb-qextract")).count();
        }

        // 3A. Spoofed SVG disguised as PNG -> 400 MED-010
        MockMultipartFile spoofedSvg = new MockMultipartFile(
                "files", "evil.png", "image/png", "<svg onload='alert(1)'></svg>".getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/api/v1/teacher/questions/extract")
                        .file(spoofedSvg)
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MED-010"));

        // 3B. Exceed maxFiles (limit = 2) -> 400 ASM-014
        appProperties.getQuestionImport().setMaxFiles(2);
        byte[] validPng = createUniformRasterPng(500, 500);
        mockMvc.perform(multipart("/api/v1/teacher/questions/extract")
                        .file(new MockMultipartFile("files", "1.png", "image/png", validPng))
                        .file(new MockMultipartFile("files", "2.png", "image/png", validPng))
                        .file(new MockMultipartFile("files", "3.png", "image/png", validPng))
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ASM-014"));

        // 3C. Exceed maxPdfPages (limit = 3, uploaded = 5 pages) -> 400 ASM-014
        appProperties.getQuestionImport().setMaxFiles(10);
        appProperties.getQuestionImport().setMaxPdfPages(3);
        byte[] fivePagePdf = buildMultiPageArabicPdf(List.of("س1", "س2", "س3", "س4", "س5"));
        mockMvc.perform(multipart("/api/v1/teacher/questions/extract")
                        .file(new MockMultipartFile("files", "5pages.pdf", "application/pdf", fivePagePdf))
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ASM-014"));

        // 3D. Exceed maxTotalBytes -> 400 ASM-014
        appProperties.getQuestionImport().setMaxPdfPages(20);
        appProperties.getQuestionImport().setMaxTotalBytes(512L);
        mockMvc.perform(multipart("/api/v1/teacher/questions/extract")
                        .file(new MockMultipartFile("files", "big.png", "image/png", validPng))
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ASM-014"));

        // 3E. Rate limiting -> 429 SEC-010
        appProperties.getQuestionImport().setMaxTotalBytes(15_728_640L);
        appProperties.getQuestionImport().setExtractionsPerTeacherPerHour(2);
        rateLimitStore.resetLocalCounters();

        for (int i = 0; i < 2; i++) {
            mockMvc.perform(multipart("/api/v1/teacher/questions/extract")
                            .param("rawText", "س1: سؤال تجربة؟\nأ) ١ *\nب) ٢")
                            .header("Authorization", "Bearer " + teacherAToken))
                    .andExpect(status().isOk());
        }
        mockMvc.perform(multipart("/api/v1/teacher/questions/extract")
                        .param("rawText", "س1: سؤال يتجاوز الحد؟\nأ) ١ *\nب) ٢")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("SEC-010"));

        long tempCountAfter;
        try (var s = Files.list(tempDir)) {
            tempCountAfter = s.filter(p -> p.getFileName().toString().startsWith("taleb-qextract")).count();
        }
        assertThat(tempCountAfter).isEqualTo(tempCountBefore);
    }

    @Test
    @Order(4)
    @DisplayName("W6-04: Question Group defaults + per-question overrides, 50 & 150 atomic batches, >150 limit, 100% rollback on 1 invalid item, and Idempotency-Key replay")
    void test04_questionGroupDefaults_perItemOverrides_50And150Batch_atomicRollback_and_idempotency() throws Exception {
        // 4A. 50-question atomic batch creating a new QuestionGroup with defaults + 2 explicit overrides (Q#49 HARD 5.0, Q#50 ESSAY 4.0)
        List<BatchQuestionItemRequest> items50 = new ArrayList<>(50);
        for (int i = 1; i <= 48; i++) {
            items50.add(new BatchQuestionItemRequest(
                    null, // inherits group default MCQ_SINGLE
                    "سؤال فيزياء رقم " + i + " ضمن مجموعة الخمسين",
                    null,
                    null, // inherits group default 2.00
                    null,
                    ExplanationPolicy.AFTER_RESULTS_RELEASE,
                    null, // inherits group topic
                    null,
                    null, // inherits group default MEDIUM
                    null,
                    List.of(
                            new QuestionOptionRequest("الاختيار الصحيح " + i, true, 0),
                            new QuestionOptionRequest("الاختيار الخاطئ " + i, false, 1)
                    )
            ));
        }
        // Item #49 overrides difficulty=HARD & marks=5.00
        items50.add(new BatchQuestionItemRequest(
                null,
                "سؤال التميز رقم 49 بدرجة استثنائية",
                null,
                new BigDecimal("5.00"),
                null,
                ExplanationPolicy.AFTER_RESULTS_RELEASE,
                "مسائل عليا",
                null,
                QuestionDifficulty.HARD,
                List.of("olympiad"),
                List.of(
                        new QuestionOptionRequest("الإجابة أ", true, 0),
                        new QuestionOptionRequest("الإجابة ب", false, 1)
                )
        ));
        // Item #50 overrides type=ESSAY & marks=4.00
        items50.add(new BatchQuestionItemRequest(
                QuestionType.ESSAY,
                "سؤال مقالي رقم 50 استثناء داخل المجموعة",
                null,
                new BigDecimal("4.00"),
                "معيار تصحيح مقالي",
                ExplanationPolicy.AFTER_RESULTS_RELEASE,
                null,
                null,
                QuestionDifficulty.HARD,
                null,
                List.of()
        ));

        String idemKey50 = "idem-batch-50-" + UUID.randomUUID();
        BatchCreateQuestionsRequest req50 = new BatchCreateQuestionsRequest(
                null,
                null,
                new CreateQuestionGroupRequest(
                        "مجموعة الخمسين سؤالًا — الباب الأول",
                        "ch1-50",
                        "التيار الكهربي",
                        QuestionType.MCQ_SINGLE,
                        QuestionDifficulty.MEDIUM,
                        new BigDecimal("2.00")
                ),
                null, null, null, null, null,
                items50
        );

        MvcResult res50 = mockMvc.perform(post("/api/v1/teacher/questions/batch")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .header("Idempotency-Key", idemKey50)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req50)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.idempotentReplay").value(false))
                .andExpect(jsonPath("$.data.group.name").value("مجموعة الخمسين سؤالًا — الباب الأول"))
                .andExpect(jsonPath("$.data.group.activeQuestionCount").value(50))
                .andExpect(jsonPath("$.data.questions", hasSize(50)))
                .andExpect(jsonPath("$.data.questions[0].type").value("MCQ_SINGLE"))
                .andExpect(jsonPath("$.data.questions[0].difficulty").value("MEDIUM"))
                .andExpect(jsonPath("$.data.questions[0].marks").value(2.0))
                .andExpect(jsonPath("$.data.questions[0].topic").value("التيار الكهربي"))
                .andExpect(jsonPath("$.data.questions[48].difficulty").value("HARD"))
                .andExpect(jsonPath("$.data.questions[48].marks").value(5.0))
                .andExpect(jsonPath("$.data.questions[49].type").value("ESSAY"))
                .andExpect(jsonPath("$.data.questions[49].marks").value(4.0))
                .andReturn();

        String createdGroupId = objectMapper.readTree(res50.getResponse().getContentAsString()).at("/data/group/id").asText();
        long countAfterFirst50 = countQuestionsForTeacher(teacherAId);

        // 4B. Idempotent Replay: resending exact same Idempotency-Key returns 200 OK with idempotentReplay=true and ZERO new rows!
        mockMvc.perform(post("/api/v1/teacher/questions/batch")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .header("Idempotency-Key", idemKey50)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req50)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.idempotentReplay").value(true))
                .andExpect(jsonPath("$.data.group.id").value(createdGroupId))
                .andExpect(jsonPath("$.data.questions", hasSize(50)));
        assertThat(countQuestionsForTeacher(teacherAId)).isEqualTo(countAfterFirst50);

        // 4C. Atomic Rollback: 20 questions where item #20 is invalid (MCQ_SINGLE with 0 correct answers) -> 0 questions & 0 groups saved!
        long groupsBeforeInvalid = countGroupsForTeacher(teacherAId);
        List<BatchQuestionItemRequest> poisonedItems = new ArrayList<>(20);
        for (int i = 1; i <= 19; i++) {
            poisonedItems.add(validTrueFalseBatchItem("سؤال سليم قبل الخطأ #" + i));
        }
        poisonedItems.add(new BatchQuestionItemRequest(
                QuestionType.MCQ_SINGLE,
                "سؤال فاسد في آخر الدفعة بدون إجابة صحيحة",
                null,
                new BigDecimal("2.00"),
                null, null, null, null, null, null,
                List.of(
                        new QuestionOptionRequest("خيار ١", false, 0),
                        new QuestionOptionRequest("خيار ٢", false, 1)
                )
        ));
        BatchCreateQuestionsRequest poisonedReq = new BatchCreateQuestionsRequest(
                "poisoned-batch-" + UUID.randomUUID(),
                null,
                new CreateQuestionGroupRequest(
                        "مجموعة يجب التراجع عنها ذريًا",
                        "rollback-tag",
                        null,
                        QuestionType.TRUE_FALSE,
                        QuestionDifficulty.EASY,
                        new BigDecimal("1.00")
                ),
                null, null, null, null, null,
                poisonedItems
        );

        mockMvc.perform(post("/api/v1/teacher/questions/batch")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(poisonedReq)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ASM-003"));

        assertThat(countQuestionsForTeacher(teacherAId))
                .as("Atomic rollback must leave ZERO questions persisted from failed batch")
                .isEqualTo(countAfterFirst50);
        assertThat(countGroupsForTeacher(teacherAId))
                .as("Atomic rollback must leave ZERO question groups persisted from failed batch")
                .isEqualTo(groupsBeforeInvalid);

        // 4D. 150-question max atomic batch succeeds (201), while 151-question batch is rejected (400 ASM-013)
        List<BatchQuestionItemRequest> items150 = new ArrayList<>(150);
        for (int i = 1; i <= 150; i++) {
            items150.add(validTrueFalseBatchItem("سؤال الدفعة الكبرى ١٥٠ رقم " + i));
        }
        BatchCreateQuestionsRequest req150 = new BatchCreateQuestionsRequest(
                "batch-150-" + UUID.randomUUID(),
                null,
                new CreateQuestionGroupRequest(
                        "بنك المراجعة النهائية ١٥٠ سؤال",
                        "final-150",
                        "مراجعة شاملة",
                        QuestionType.TRUE_FALSE,
                        QuestionDifficulty.MEDIUM,
                        new BigDecimal("1.00")
                ),
                null, null, null, null, null,
                items150
        );
        mockMvc.perform(post("/api/v1/teacher/questions/batch")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req150)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.questions", hasSize(150)));

        List<BatchQuestionItemRequest> items151 = new ArrayList<>(items150);
        items151.add(validTrueFalseBatchItem("السؤال ١٥١ الزائد عن الحد"));
        BatchCreateQuestionsRequest req151 = new BatchCreateQuestionsRequest(
                "batch-151-" + UUID.randomUUID(),
                null, null,
                QuestionType.TRUE_FALSE, QuestionDifficulty.MEDIUM, new BigDecimal("1.00"), null, null,
                items151
        );
        mockMvc.perform(post("/api/v1/teacher/questions/batch")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req151)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ASM-013"));
    }

    @Test
    @Order(5)
    @DisplayName("W6-05: Cross-tenant group/image isolation (API + DB composite FK), DRAFT-only group assembly, soft-archive snapshot safety, and MODERATOR governance")
    void test05_crossTenantIsolation_groupAssemblyIntoDraftOnly_archivePreservesSnapshot_and_moderatorGovernance() throws Exception {
        // 5A. Moderator A (holding QUESTION_WRITE + EXAM_DRAFT) creates a Question Group + batch in Teacher A's bank
        BatchCreateQuestionsRequest modBatchReq = new BatchCreateQuestionsRequest(
                "mod-group-batch-" + UUID.randomUUID(),
                null,
                new CreateQuestionGroupRequest(
                        "مجموعة إعداد المعاون — قانون أوم",
                        "mod-ohm",
                        "قانون أوم",
                        QuestionType.TRUE_FALSE,
                        QuestionDifficulty.MEDIUM,
                        new BigDecimal("2.50")
                ),
                null, null, null, null, null,
                List.of(
                        validTrueFalseBatchItem("تزداد مقاومة الموصل بزيادة طوله عند ثبوت المساحة"),
                        validTrueFalseBatchItem("الأميتر يوصل على التوازي في الدائرة الكهربية")
                )
        );
        MvcResult modBatchRes = mockMvc.perform(post("/api/v1/teacher/questions/batch")
                        .header("Authorization", "Bearer " + moderatorAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(modBatchReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.group.activeQuestionCount").value(2))
                .andReturn();
        UUID teacherAGroupId = UUID.fromString(
                objectMapper.readTree(modBatchRes.getResponse().getContentAsString()).at("/data/group/id").asText());

        // 5B. Cross-tenant attacks by Teacher B targeting Teacher A's QuestionGroup or restricted imageKey -> 403 SEC-003
        BatchCreateQuestionsRequest crossGroupAttack = new BatchCreateQuestionsRequest(
                "cross-grp-" + UUID.randomUUID(),
                teacherAGroupId,
                null, null, null, null, null, null,
                List.of(validTrueFalseBatchItem("محاولة حقن سؤال في مجموعة أستاذ آخر"))
        );
        mockMvc.perform(post("/api/v1/teacher/questions/batch")
                        .header("Authorization", "Bearer " + teacherBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(crossGroupAttack)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SEC-003"));

        BatchCreateQuestionsRequest crossImageAttack = new BatchCreateQuestionsRequest(
                "cross-img-" + UUID.randomUUID(),
                null, null,
                QuestionType.ESSAY, QuestionDifficulty.EASY, new BigDecimal("2.00"), null, null,
                List.of(new BatchQuestionItemRequest(
                        QuestionType.ESSAY,
                        "محاولة ربط صورة خاصة بأستاذ آخر",
                        "private/questions/" + teacherAId + "/secret.png",
                        new BigDecimal("2.00"),
                        null, null, null, null, null, null, List.of()
                ))
        );
        mockMvc.perform(post("/api/v1/teacher/questions/batch")
                        .header("Authorization", "Bearer " + teacherBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(crossImageAttack)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SEC-003"));

        // Verify DB-level composite FK `fk_question_group_teacher` blocks linking Teacher B's row to Teacher A's group even via raw SQL!
        assertThatThrownBy(() -> jdbcTemplate.update(
                """
                INSERT INTO questions (id, teacher_id, group_id, type, text, marks, status, created_by)
                VALUES (?, ?, ?, 'ESSAY', 'SQL bypass attempt', 1.00, 'ACTIVE', ?)
                """,
                UUID.randomUUID(), teacherBId, teacherAGroupId, teacherBId
        )).isInstanceOf(DataIntegrityViolationException.class);

        // 5C. Moderator A creates a DRAFT homework, attaches the Question Group (2 questions = 5.00 marks), submits for review, CANNOT publish!
        CreateHomeworkRequest hwReq = new CreateHomeworkRequest(
                courseAId,
                lessonAId,
                "واجب قانون أوم بالمجموعة",
                null, null, null, null, 2,
                ExamResultPolicy.IMMEDIATE,
                AnswerRevealPolicy.AFTER_ALL_ATTEMPTS,
                ScoreAggregationPolicy.HIGHEST_SCORE,
                false, false, null
        );
        MvcResult hwRes = mockMvc.perform(post("/api/v1/teacher/assessments/homeworks")
                        .header("Authorization", "Bearer " + moderatorAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(hwReq)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID homeworkId = UUID.fromString(objectMapper.readTree(hwRes.getResponse().getContentAsString()).at("/data/id").asText());

        mockMvc.perform(post("/api/v1/teacher/assessments/" + homeworkId + "/questions/from-group/" + teacherAGroupId)
                        .header("Authorization", "Bearer " + moderatorAToken))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data", hasSize(2)));

        // Repeat import of same group into same draft deduplicates cleanly (returns 0 newly added)
        mockMvc.perform(post("/api/v1/teacher/assessments/" + homeworkId + "/questions/from-group/" + teacherAGroupId)
                        .header("Authorization", "Bearer " + moderatorAToken))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data", hasSize(0)));

        // Moderator submits for review (200), but CANNOT publish (403)!
        mockMvc.perform(post("/api/v1/teacher/assessments/" + homeworkId + "/submit-review")
                        .header("Authorization", "Bearer " + moderatorAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_REVIEW"))
                .andExpect(jsonPath("$.data.totalMarks").value(5.0));

        mockMvc.perform(post("/api/v1/teacher/assessments/" + homeworkId + "/publish")
                        .header("Authorization", "Bearer " + moderatorAToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code", anyOf(is("SEC-002"), is("BIZ-005"))));

        // 5D. Teacher A publishes the assessment -> frozen! Attempting to add a Question Group to a PUBLISHED exam is rejected (400 ASM-005)!
        mockMvc.perform(post("/api/v1/teacher/assessments/" + homeworkId + "/publish")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"));

        mockMvc.perform(post("/api/v1/teacher/assessments/" + homeworkId + "/questions/from-group/" + teacherAGroupId)
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ASM-005"));

        // 5E. Archiving the Question Group & its bank questions preserves the PUBLISHED assessment's frozen snapshot!
        mockMvc.perform(patch("/api/v1/teacher/question-groups/" + teacherAGroupId + "/archive")
                        .queryParam("archiveQuestions", "true")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ARCHIVED"))
                .andExpect(jsonPath("$.data.activeQuestionCount").value(0));

        // Frozen snapshot still has its 2 ExamQuestions intact!
        mockMvc.perform(get("/api/v1/teacher/assessments/" + homeworkId + "/questions")
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(2)));

        // And archived group cannot be added to a new draft exam (400 ASM-012)
        Instant starts = Instant.now().plus(2, ChronoUnit.HOURS);
        CreateExamRequest newDraftExam = new CreateExamRequest(
                courseAId, null, "امتحان جديد بعد أرشفة المجموعة", null,
                starts, starts.plus(2, ChronoUnit.HOURS), 45, 1,
                ExamResultPolicy.AFTER_CLOSE, AnswerRevealPolicy.AFTER_CLOSE, ScoreAggregationPolicy.FIRST_ATTEMPT,
                true, false, null
        );
        MvcResult examRes = mockMvc.perform(post("/api/v1/teacher/assessments/exams")
                        .header("Authorization", "Bearer " + teacherAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(newDraftExam)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID draftExamId = UUID.fromString(objectMapper.readTree(examRes.getResponse().getContentAsString()).at("/data/id").asText());

        mockMvc.perform(post("/api/v1/teacher/assessments/" + draftExamId + "/questions/from-group/" + teacherAGroupId)
                        .header("Authorization", "Bearer " + teacherAToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ASM-012"));
    }

    // ==================== Test Fixture Helpers ====================

    private String loginAndGetToken(String phone, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(phone, password))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString())
                .at("/data/accessToken/accessToken").asText();
    }

    private long countQuestionsForTeacher(UUID teacherId) {
        Long c = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM questions WHERE teacher_id = ?", Long.class, teacherId);
        return c != null ? c : 0L;
    }

    private long countGroupsForTeacher(UUID teacherId) {
        Long c = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM question_groups WHERE teacher_id = ?", Long.class, teacherId);
        return c != null ? c : 0L;
    }

    private static BatchQuestionItemRequest validTrueFalseBatchItem(String prompt) {
        return new BatchQuestionItemRequest(
                null,
                prompt,
                null,
                null,
                null,
                ExplanationPolicy.AFTER_RESULTS_RELEASE,
                null,
                null,
                null,
                null,
                List.of(
                        new QuestionOptionRequest("صح", true, 0),
                        new QuestionOptionRequest("خطأ", false, 1)
                )
        );
    }

    private static byte[] createUniformRasterPng(int width, int height) throws Exception {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(210, 210, 210));
        g.fillRect(0, 0, width, height);
        g.dispose();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);
        return baos.toByteArray();
    }

    /**
     * Builds a syntactically valid multi-page PDF 1.4 binary containing {@code /Type /Page} objects
     * and {@code /Filter /FlateDecode} compressed UTF-16BE {@code <FEFF...>} text streams.
     */
    private static byte[] buildMultiPageArabicPdf(List<String> pageContents) throws Exception {
        ByteArrayOutputStream pdf = new ByteArrayOutputStream();
        pdf.write("%PDF-1.4\n".getBytes(StandardCharsets.ISO_8859_1));

        for (int i = 0; i < pageContents.size(); i++) {
            int pageObjId = (i + 1) * 2;
            int streamObjId = pageObjId + 1;
            String pageObj = pageObjId + " 0 obj\n<< /Type /Page /Contents " + streamObjId + " 0 R >>\nendobj\n";
            pdf.write(pageObj.getBytes(StandardCharsets.ISO_8859_1));

            StringBuilder ops = new StringBuilder("BT\n");
            for (String line : pageContents.get(i).split("\n")) {
                byte[] utf16 = line.getBytes(StandardCharsets.UTF_16BE);
                StringBuilder hex = new StringBuilder("FEFF");
                for (byte b : utf16) {
                    hex.append(String.format(Locale.ROOT, "%02X", b & 0xFF));
                }
                ops.append('<').append(hex).append("> Tj\nT*\n");
            }
            ops.append("ET\n");

            byte[] rawStream = ops.toString().getBytes(StandardCharsets.ISO_8859_1);
            Deflater deflater = new Deflater();
            deflater.setInput(rawStream);
            deflater.finish();
            ByteArrayOutputStream compressed = new ByteArrayOutputStream();
            byte[] buf = new byte[1024];
            while (!deflater.finished()) {
                int len = deflater.deflate(buf);
                compressed.write(buf, 0, len);
            }
            deflater.end();
            byte[] zBytes = compressed.toByteArray();

            String streamHeader = streamObjId + " 0 obj\n<< /Length " + zBytes.length + " /Filter /FlateDecode >>\nstream\n";
            pdf.write(streamHeader.getBytes(StandardCharsets.ISO_8859_1));
            pdf.write(zBytes);
            pdf.write("\nendstream\nendobj\n".getBytes(StandardCharsets.ISO_8859_1));
        }

        pdf.write("%%EOF\n".getBytes(StandardCharsets.ISO_8859_1));
        return pdf.toByteArray();
    }
}
