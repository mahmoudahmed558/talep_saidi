package com.elsaidi.TalebSaidi.platform.infrastructure.seed;

import com.elsaidi.TalebSaidi.common.config.AppProperties;
import com.elsaidi.TalebSaidi.enrollment.domain.ActivationCodeHasher;
import com.elsaidi.TalebSaidi.identity.application.PasswordHashService;
import com.elsaidi.TalebSaidi.identity.domain.PhoneNormalizer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

/**
 * Idempotent local-development demo seeder ({@code @Profile("local")} ONLY).
 *
 * <p>Provisions demo accounts for all 5 platform roles (Super Admin, Support, 3 Teachers,
 * 1 Moderator with full staff bundle, and 2 Students), rich published courses, free preview
 * lessons, a pending-review draft course, a learning path, a real PDF handout file, a live
 * Homework + open Scheduled Exam (MCQ + Essay), and ready-to-redeem activation codes.</p>
 */
@Slf4j
@Component
@Profile("local")
@ConditionalOnProperty(name = "app.dev-seed.enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public class LocalDemoDataSeeder implements ApplicationRunner {

    public static final String DEMO_PASSWORD = "Taleb@2026";
    private static final String SENTINEL_EMAIL = "admin@talebsaidi.local";

    private final JdbcTemplate jdbcTemplate;
    private final PasswordHashService passwordHashService;
    private final AppProperties appProperties;

    @Override
    @Transactional
    public void run(ApplicationArguments args) throws Exception {
        Integer existing = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM users WHERE email = ?",
                Integer.class,
                SENTINEL_EMAIL);
        if (existing != null && existing > 0) {
            logDemoBanner("ALREADY SEEDED (existing local demo data preserved)");
            return;
        }

        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Timestamp tsNow = Timestamp.from(now);
        String passwordHash = passwordHashService.hash(DEMO_PASSWORD);
        String hmacSecret = appProperties.getEnrollment().getActivationCodeHmacSecret();

        // 1. Seed all 5 roles (8 users)
        UUID adminId = insertUser("01000000001", SENTINEL_EMAIL, passwordHash, "م. محمود — مدير الدار", "SUPER_ADMIN", tsNow);
        insertUser("01000000002", "support@talebsaidi.local", passwordHash, "كريم — مسؤول باب العون", "SUPPORT", tsNow);

        UUID teacherPhyId = insertUser("01000000003", "physics@talebsaidi.local", passwordHash, "أ. علاء الدين الصعيدي", "TEACHER", tsNow);
        UUID teacherChemId = insertUser("01000000004", "chemistry@talebsaidi.local", passwordHash, "أ. حسن الأسيوطي", "TEACHER", tsNow);
        UUID teacherArabId = insertUser("01000000005", "arabic@talebsaidi.local", passwordHash, "أ. عبد الرحمن القناوي", "TEACHER", tsNow);

        UUID moderatorId = insertUser("01000000006", "moderator@talebsaidi.local", passwordHash, "أحمد السوهاجي — معاون الفيزياء", "MODERATOR", tsNow);

        UUID student1Id = insertUser("01110000001", "student1@talebsaidi.local", passwordHash, "يوسف أحمد المنياوي", "STUDENT", tsNow);
        UUID student2Id = insertUser("01110000002", "student2@talebsaidi.local", passwordHash, "سلمى محمود الأقصري", "STUDENT", tsNow);

        jdbcTemplate.update(
                "INSERT INTO student_profiles (user_id, grade_level, governorate, parent_phone) VALUES (?, ?, ?, ?)",
                student1Id, "SEC_3", "المنيا", PhoneNormalizer.normalize("01022223333"));
        jdbcTemplate.update(
                "INSERT INTO student_profiles (user_id, grade_level, governorate, parent_phone) VALUES (?, ?, ?, ?)",
                student2Id, "SEC_3", "الأقصر", PhoneNormalizer.normalize("01044445555"));

        // 2. Teacher Spaces
        insertTeacherProfile(teacherPhyId, "أ. علاء الدين الصعيدي", "alaa-physics", "فيزياء",
                "خبير الفيزياء للثانوية العامة بصعيد مصر — تبسيط الكهربية والفيزياء الحديثة بأسلوب عملي وحل آلاف المسائل.", 5000, 10, tsNow);
        insertTeacherProfile(teacherChemId, "أ. حسن الأسيوطي", "hassan-chemistry", "كيمياء",
                "أستاذ الكيمياء العضوية والانتقالية بجامعة أسيوط — شرح منهجي منظم وتدريبات متدرجة.", 3000, 5, tsNow);
        insertTeacherProfile(teacherArabId, "أ. عبد الرحمن القناوي", "abdelrahman-arabic", "لغة عربية",
                "كبير معلمي النحو والبلاغة والأدب في قنا — تأسيس متين لأسئلة النظام الجديد.", 4000, 5, tsNow);

        // 3. Bind Moderator to Physics Teacher with all 7 staff permissions
        UUID staffRowId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO teacher_staff (id, teacher_id, staff_user_id, status, created_at) VALUES (?, ?, ?, 'ACTIVE', ?)",
                staffRowId, teacherPhyId, moderatorId, tsNow);
        for (String perm : List.of(
                "CONTENT_WRITE", "VIDEO_UPLOAD", "QUESTION_BANK_WRITE",
                "EXAM_CREATE", "ESSAY_GRADE", "ENROLLMENT_VIEW", "REPORTS_VIEW")) {
            jdbcTemplate.update(
                    "INSERT INTO staff_permissions (staff_id, permission) VALUES (?, ?)",
                    staffRowId, perm);
        }

        // 4. Write a real tiny valid PDF handout to disk so signed PDF downloads work out-of-the-box
        String pdfKey = "demo/ohm-law-handout.pdf";
        writeSamplePdf(pdfKey);

        // 5. Seed Physics Courses (2 PUBLISHED + 1 PENDING_REVIEW draft by Moderator)
        UUID phyCourse1Id = insertCourse(teacherPhyId, "فيزياء ٣ ثانوي — الباب الأول: التيار الكهربي وقانون أوم",
                "physics-sec3-ch1-ohm",
                "شرح كامل للتيار الكهربي والمقاومة النوعية وتوصيل المقاومات وقانون أوم للدائرة المغلقة وقانونا كيرشوف.",
                "SEC_3", 25000, "PUBLISHED", teacherPhyId, teacherPhyId, tsNow);
        UUID phyCourse2Id = insertCourse(teacherPhyId, "فيزياء ٣ ثانوي — الباب الثاني: التأثير المغناطيسي للتيار",
                "physics-sec3-ch2-magnetism",
                "الفيض المغناطيسي، السلك المستقيم، الملف الدائري والحلزوني، وأجهزة القياس الكهربي (الجلفانومتر والأميتر والفولتميتر).",
                "SEC_3", 28000, "PUBLISHED", teacherPhyId, teacherPhyId, tsNow);
        UUID phyDraftCourseId = insertCourse(teacherPhyId, "المراجعة النهائية للفيزياء الحديثة — (بانتظار اعتماد الأستاذ)",
                "physics-sec3-modern-review-draft",
                "كورس مسودة أعدّه المعاون وأرسله لصندوق المراجعة لتجربة دورة الاعتماد والنشر (BR-02).",
                "SEC_3", 19000, "PENDING_REVIEW", moderatorId, null, tsNow);
        jdbcTemplate.update(
                "INSERT INTO content_reviews (entity_type, entity_id, action, actor_id, note, created_at) VALUES ('COURSE', ?, 'SUBMIT', ?, ?, ?)",
                phyDraftCourseId, moderatorId, "تم تجهيز هيكل كورس المراجعة النهائية وهو جاهز لمراجعة حضرتك يا أستاذنا.", tsNow);

        // Sections & Lessons for Physics Course 1
        UUID phy1Sec1 = insertSection(phyCourse1Id, "القسم الأول: التيار الكهربي والمقاومة", 0, tsNow);
        UUID phy1Sec2 = insertSection(phyCourse1Id, "القسم الثاني: قانونا كيرشوف والتطبيقات", 1, tsNow);

        UUID vidPhy1 = insertReadyVideo(teacherPhyId, "demo-phy-ohm-01", "محاضرة التيار الكهربي والمقاومة", 1800, teacherPhyId, tsNow);
        UUID vidPhy2 = insertReadyVideo(teacherPhyId, "demo-phy-ohm-02", "قانون أوم للدائرة المغلقة", 2100, teacherPhyId, tsNow);
        UUID vidPhy3 = insertReadyVideo(teacherPhyId, "demo-phy-kirchhoff-03", "حل مسائل قانونا كيرشوف", 2400, moderatorId, tsNow);

        UUID phy1L1 = insertPublishedLesson(phyCourse1Id, phy1Sec1, "الحصة ١: مفهوم التيار الكهربي وشدته (معاينة مجانية)",
                "حصة تأسيسية مجانية متاحة للجميع لتجربة الشرح ومشغل الفيديو المحمي.", 0, true, null, vidPhy1, teacherPhyId, tsNow);
        UUID phy1L2 = insertPublishedLesson(phyCourse1Id, phy1Sec1, "الحصة ٢: قانون أوم للدائرة المغلقة وتوصيل المقاومات",
                "تطبيقات شاملة ومسائل مستويات عليا على المقاومة المكافئة.", 1, false, 5, vidPhy2, teacherPhyId, tsNow);
        UUID phy1L3 = insertPublishedLesson(phyCourse1Id, phy1Sec2, "الحصة ٣: إتقان قانونا كيرشوف في خطوتين",
                "أسهل طريقة لحل دوائر كيرشوف بدون أخطاء إشارات.", 0, false, 5, vidPhy3, teacherPhyId, tsNow);

        jdbcTemplate.update(
                "INSERT INTO lesson_attachments (id, lesson_id, file_key, file_name, content_type, size_bytes, created_at) VALUES (?, ?, ?, ?, 'application/pdf', ?, ?)",
                UUID.randomUUID(), phy1L1, pdfKey, "ملزمة قانون أوم والتيار الكهربي.pdf", 1024L, tsNow);
        jdbcTemplate.update(
                "INSERT INTO lesson_attachments (id, lesson_id, file_key, file_name, content_type, size_bytes, created_at) VALUES (?, ?, ?, ?, 'application/pdf', ?, ?)",
                UUID.randomUUID(), phy1L2, pdfKey, "مسائل الدائرة المغلقة بالحلول.pdf", 1024L, tsNow);

        // Sections & Lessons for Physics Course 2
        UUID phy2Sec1 = insertSection(phyCourse2Id, "القسم الأول: المجال المغناطيسي لسلك وملف", 0, tsNow);
        UUID vidPhy4 = insertReadyVideo(teacherPhyId, "demo-phy-mag-01", "مقدمة المغناطيسية", 1500, teacherPhyId, tsNow);
        UUID vidPhy5 = insertReadyVideo(teacherPhyId, "demo-phy-mag-02", "أجهزة القياس الكهربي", 2200, teacherPhyId, tsNow);
        insertPublishedLesson(phyCourse2Id, phy2Sec1, "الحصة ١: مدخل إلى الفيض المغناطيسي (معاينة مجانية)",
                "شرح مبسط لخطوط الفيض وقاعدة أمبير لليد اليمنى.", 0, true, null, vidPhy4, teacherPhyId, tsNow);
        insertPublishedLesson(phyCourse2Id, phy2Sec1, "الحصة ٢: الجلفانومتر والأميتر والفولتميتر",
                "تحويل الجلفانومتر وحساب مجزئ التيار ومضاعف الجهد.", 1, false, 5, vidPhy5, teacherPhyId, tsNow);

        // Learning Path for Physics Teacher
        UUID phyPathId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO learning_paths (id, teacher_id, title, description, status, created_by, approved_by, approved_at, published_by, published_at, created_at, updated_at, version) "
                        + "VALUES (?, ?, ?, ?, 'PUBLISHED', ?, ?, ?, ?, ?, ?, ?, 0)",
                phyPathId, teacherPhyId, "مسار التفوق الشامل في فيزياء ٣ ثانوي",
                "مسار مرتب يبدأ بالتيار الكهربي وقانون أوم ثم المغناطيسية مع امتحانات دورية.",
                teacherPhyId, teacherPhyId, tsNow, teacherPhyId, tsNow, tsNow, tsNow);
        jdbcTemplate.update("INSERT INTO learning_path_courses (path_id, course_id, sort_order) VALUES (?, ?, 0)", phyPathId, phyCourse1Id);
        jdbcTemplate.update("INSERT INTO learning_path_courses (path_id, course_id, sort_order) VALUES (?, ?, 1)", phyPathId, phyCourse2Id);

        // 6. Seed Chemistry & Arabic Courses
        UUID chemCourse1Id = insertCourse(teacherChemId, "كيمياء ٣ ثانوي — الباب الأول: العناصر الانتقالية والحديد",
                "chemistry-sec3-transition-metals",
                "السلسلة الانتقالية الأولى، استخلاص الحديد، وأكاسيد الحديد ومعادلاتها الكاملة.",
                "SEC_3", 24000, "PUBLISHED", teacherChemId, teacherChemId, tsNow);
        UUID chem1Sec = insertSection(chemCourse1Id, "العناصر الانتقالية واستخلاص الحديد", 0, tsNow);
        UUID vidChem1 = insertReadyVideo(teacherChemId, "demo-chem-fe-01", "خصائص العناصر الانتقالية", 1600, teacherChemId, tsNow);
        insertPublishedLesson(chemCourse1Id, chem1Sec, "الحصة ١: التوزيع الإلكتروني للعناصر الانتقالية (معاينة مجانية)",
                "شرح حالات التأكسد والألوان والعزم المغناطيسي.", 0, true, null, vidChem1, teacherChemId, tsNow);

        UUID chemCourse2Id = insertCourse(teacherChemId, "كيمياء ٢ ثانوي — بنية الذرة والجدول الدوري الحديث",
                "chemistry-sec2-atomic-structure",
                "أعداد الكم الأربعة، مبدأ البناء التصاعدي، وتدرج الخواص في الجدول الدوري.",
                "SEC_2", 18000, "PUBLISHED", teacherChemId, teacherChemId, tsNow);
        UUID chem2Sec = insertSection(chemCourse2Id, "أعداد الكم وتدرج الخواص", 0, tsNow);
        UUID vidChem2 = insertReadyVideo(teacherChemId, "demo-chem-atom-01", "أعداد الكم الأربعة", 1400, teacherChemId, tsNow);
        insertPublishedLesson(chemCourse2Id, chem2Sec, "الحصة ١: أعداد الكم ببساطة (معاينة مجانية)",
                "تطبيقات مباشرة على التوزيع الإلكتروني.", 0, true, null, vidChem2, teacherChemId, tsNow);

        UUID arabCourse1Id = insertCourse(teacherArabId, "اللغة العربية ٣ ثانوي — النحو الشامل والبلاغة",
                "arabic-sec3-nahw-balagha",
                "الوحدة الأولى والثانية في النحو، المشتقات، المصادر، وتذوق البلاغة بأسلوب شيّق.",
                "SEC_3", 22000, "PUBLISHED", teacherArabId, teacherArabId, tsNow);
        UUID arab1Sec = insertSection(arabCourse1Id, "المشتقات العاملة والمصادر", 0, tsNow);
        UUID vidArab1 = insertReadyVideo(teacherArabId, "demo-arab-nahw-01", "إعمال اسم الفاعل وصيغ المبالغة", 1700, teacherArabId, tsNow);
        insertPublishedLesson(arabCourse1Id, arab1Sec, "الحصة ١: إعمال المشتقات بأمثلة من الشعر العربي (معاينة مجانية)",
                "شرح تطبيقي لإعمال اسم الفاعل واسم المفعول.", 0, true, null, vidArab1, teacherArabId, tsNow);

        // 7. Enroll Student 1 in Physics Course 1 & Arabic Course 1 + Progress for "Resume Learning"
        insertEnrollment(student1Id, phyCourse1Id, tsNow);
        insertEnrollment(student1Id, arabCourse1Id, tsNow);

        jdbcTemplate.update(
                "INSERT INTO lesson_progress (student_id, lesson_id, last_position_sec, watched_sec, views_used, completed_at, updated_at) "
                        + "VALUES (?, ?, 1800, 1800, 1, ?, ?)",
                student1Id, phy1L1, tsNow, tsNow);
        jdbcTemplate.update(
                "INSERT INTO lesson_progress (student_id, lesson_id, last_position_sec, watched_sec, views_used, completed_at, updated_at) "
                        + "VALUES (?, ?, 2100, 1500, 1, ?, ?)",
                student1Id, phy1L2, tsNow, tsNow);
        jdbcTemplate.update(
                "INSERT INTO lesson_progress (student_id, lesson_id, last_position_sec, watched_sec, views_used, completed_at, updated_at) "
                        + "VALUES (?, ?, 960, 960, 1, NULL, ?)",
                student1Id, phy1L3, tsNow);

        // 8. Seed Question Bank + Published Homework + Open Scheduled Exam (MCQ + Essay) for Physics Course 1
        UUID q1 = insertQuestion(teacherPhyId, "MCQ_SINGLE", "تُقاس شدة التيار الكهربي في النظام الدولي بوحدة:", new BigDecimal("5.00"),
                "وحدة قياس شدة التيار الكهربي هي الأمبير (كولوم / ثانية).", "التيار الكهربي", "فيزياء", "EASY", "AFTER_SUBMISSION", teacherPhyId, tsNow);
        insertQuestionOption(q1, "الأمبير (A)", true, 0);
        insertQuestionOption(q1, "الفولت (V)", false, 1);
        insertQuestionOption(q1, "الأوم (Ω)", false, 2);
        insertQuestionOption(q1, "الوات (W)", false, 3);

        UUID q2 = insertQuestion(teacherPhyId, "MCQ_SINGLE", "عند زيادة طول سلك منتظم المقطع للضعف مع ثبوت مساحته ونوع مادته فإن مقاومته:", new BigDecimal("5.00"),
                "بما أن R = ρL/A فإن المقاومة تتناسب طردياً مع الطول L.", "المقاومة الكهربية", "فيزياء", "MEDIUM", "AFTER_SUBMISSION", teacherPhyId, tsNow);
        insertQuestionOption(q2, "تزداد للضعف", true, 0);
        insertQuestionOption(q2, "تقل للنصف", false, 1);
        insertQuestionOption(q2, "تظل ثابتة", false, 2);
        insertQuestionOption(q2, "تزداد أربع مرات", false, 3);

        UUID q3Essay = insertQuestion(teacherPhyId, "ESSAY", "اشرح باختصار قانون أوم للدائرة المغلقة موضحاً معنى القوة الدافعة الكهربية والمقاومة الداخلية.", new BigDecimal("5.00"),
                "V = VB - I*r حيث VB القوة الدافعة الكهربية و r المقاومة الداخلية للبطارية.", "قانون أوم", "فيزياء", "MEDIUM", "AFTER_RESULTS_RELEASE", moderatorId, tsNow);

        // 8a. Homework (Published)
        UUID hwId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO exams (id, teacher_id, course_id, lesson_id, kind, title, instructions, max_attempts, result_policy, shuffle_questions, total_marks, status, created_by, created_at, updated_at, version) "
                        + "VALUES (?, ?, ?, ?, 'HOMEWORK', ?, ?, 3, 'IMMEDIATE', false, 10.00, 'DRAFT', ?, ?, ?, 0)",
                hwId, teacherPhyId, phyCourse1Id, phy1L1,
                "تكليف الحصة ١: أساسيات التيار والمقاومة",
                "حل الأسئلة للتأكد من فهمك للحصة الأولى — النتيجة والشرح يظهران فوراً.",
                teacherPhyId, tsNow, tsNow);
        copyQuestionToExam(hwId, q1, new BigDecimal("5.00"), 0);
        copyQuestionToExam(hwId, q2, new BigDecimal("5.00"), 1);
        jdbcTemplate.update("UPDATE exams SET status = 'PUBLISHED', approved_by = ?, updated_at = ? WHERE id = ?", teacherPhyId, tsNow, hwId);

        // 8b. Live Open Scheduled Exam (open for 30 days so you can test ExamRunner + Essay Grading immediately!)
        UUID examId = UUID.randomUUID();
        Timestamp startsAt = Timestamp.from(now.minus(1, ChronoUnit.HOURS));
        Timestamp endsAt = Timestamp.from(now.plus(30, ChronoUnit.DAYS));
        jdbcTemplate.update(
                "INSERT INTO exams (id, teacher_id, course_id, lesson_id, kind, title, instructions, starts_at, ends_at, duration_min, max_attempts, result_policy, shuffle_questions, total_marks, status, created_by, created_at, updated_at, version) "
                        + "VALUES (?, ?, ?, NULL, 'EXAM', ?, ?, ?, ?, 30, 3, 'IMMEDIATE', false, 15.00, 'DRAFT', ?, ?, ?, 0)",
                examId, teacherPhyId, phyCourse1Id,
                "امتحان الباب الأول — التيار الكهربي وقانون أوم",
                "لجنة تجريبية مفتوحة تحتوي على أسئلة اختيار من متعدد + سؤال مقالي لتجربة الحفظ التلقائي والتصحيح المقالي.",
                startsAt, endsAt, teacherPhyId, tsNow, tsNow);
        copyQuestionToExam(examId, q1, new BigDecimal("5.00"), 0);
        copyQuestionToExam(examId, q2, new BigDecimal("5.00"), 1);
        copyQuestionToExam(examId, q3Essay, new BigDecimal("5.00"), 2);
        jdbcTemplate.update("UPDATE exams SET status = 'PUBLISHED', approved_by = ?, updated_at = ? WHERE id = ?", teacherPhyId, tsNow, examId);

        // 9. Ready-to-Redeem Activation Codes (unambiguous alphabet: excludes 0, 1, I, L, O)
        seedActivationBatch(teacherPhyId, phyCourse2Id, "أكواد تجربة كورس المغناطيسية",
                List.of("SAFD-PHYS-2266-3344", "SAFD-PHYS-2266-5566", "SAFD-PHYS-2266-7788"), hmacSecret, tsNow);
        seedActivationBatch(teacherChemId, chemCourse1Id, "أكواد تجربة كورس الكيمياء",
                List.of("SAFD-CHEM-2266-3344", "SAFD-CHEM-2266-5566"), hmacSecret, tsNow);
        seedActivationBatch(teacherArabId, arabCourse1Id, "أكواد تجربة كورس اللغة العربية",
                List.of("SAFD-ARAB-2266-3344"), hmacSecret, tsNow);

        // 10. Welcome Notifications
        insertNotification(student1Id, "SYSTEM", "أهلاً بك في دار العلم يا يوسف!",
                "تم تفعيل اشتراكك في فيزياء ٣ث واللغة العربية — يمكنك الآن استئناف الحصة ٣ ودخول امتحان الباب الأول.", tsNow);
        insertNotification(teacherPhyId, "CONTENT_REVIEW", "مسودة جديدة تنتظر اعتمادك في صندوق المراجعة",
                "أرسل المعاون أحمد السوهاجي كورس «المراجعة النهائية للفيزياء الحديثة» للمراجعة والاعتماد.", tsNow);
        insertNotification(adminId, "SYSTEM", "تم تجهيز بيئة التجربة المحلية بنجاح",
                "جميع الأدوار الخمسة والكورسات والامتحانات وأكواد التفعيل جاهزة للمعاينة.", tsNow);

        logDemoBanner("SEEDED FRESH DEMO DATA SUCCESSFULLY");
    }

    private UUID insertUser(String phone, String email, String hash, String fullName, String role, Timestamp now) {
        UUID id = UUID.randomUUID();
        String normalizedPhone = PhoneNormalizer.normalize(phone);
        jdbcTemplate.update(
                "INSERT INTO users (id, phone, email, password_hash, full_name, role, status, phone_verified_at, failed_login_count, created_at, updated_at, version) "
                        + "VALUES (?, ?, ?, ?, ?, ?, 'ACTIVE', ?, 0, ?, ?, 0)",
                id, normalizedPhone, email, hash, fullName, role, now, now, now);
        return id;
    }

    private void insertTeacherProfile(UUID userId, String displayName, String slug, String subject, String bio, int maxStudents, int maxStaff, Timestamp now) {
        jdbcTemplate.update(
                "INSERT INTO teacher_profiles (user_id, display_name, slug, subject, bio, status, max_students, max_staff, max_video_assets, max_video_minutes, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, 'ACTIVE', ?, ?, 500, 6000, ?)",
                userId, displayName, slug, subject, bio, maxStudents, maxStaff, now);
    }

    private UUID insertCourse(UUID teacherId, String title, String slug, String desc, String grade, int priceMinor,
                              String status, UUID createdBy, UUID approvedBy, Timestamp now) {
        UUID id = UUID.randomUUID();
        boolean published = "PUBLISHED".equals(status);
        jdbcTemplate.update(
                "INSERT INTO courses (id, teacher_id, title, slug, description, grade_level, price_minor, currency, status, "
                        + "created_by, submitted_by, submitted_at, approved_by, approved_at, published_by, published_at, created_at, updated_at, version) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, 'EGP', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)",
                id, teacherId, title, slug, desc, grade, priceMinor, status,
                createdBy, createdBy, now,
                published ? approvedBy : null,
                published ? now : null,
                published ? approvedBy : null,
                published ? now : null,
                now, now);
        return id;
    }

    private UUID insertSection(UUID courseId, String title, int sortOrder, Timestamp now) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO course_sections (id, course_id, title, sort_order, hidden, created_at) VALUES (?, ?, ?, ?, false, ?)",
                id, courseId, title, sortOrder, now);
        return id;
    }

    private UUID insertReadyVideo(UUID teacherId, String providerVideoId, String title, int durationSec, UUID uploadedBy, Timestamp now) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO video_assets (id, teacher_id, provider, provider_video_id, title, duration_sec, status, uploaded_by, created_at, updated_at) "
                        + "VALUES (?, ?, 'mock', ?, ?, ?, 'READY', ?, ?, ?)",
                id, teacherId, providerVideoId, title, durationSec, uploadedBy, now, now);
        return id;
    }

    private UUID insertPublishedLesson(UUID courseId, UUID sectionId, String title, String desc, int sortOrder,
                                       boolean freePreview, Integer maxViews, UUID videoAssetId, UUID teacherId, Timestamp now) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO lessons (id, course_id, section_id, title, description, sort_order, is_free_preview, max_views, video_asset_id, "
                        + "status, created_by, submitted_by, submitted_at, reviewed_by, reviewed_at, approved_by, approved_at, published_by, published_at, created_at, updated_at, version) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'PUBLISHED', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)",
                id, courseId, sectionId, title, desc, sortOrder, freePreview, maxViews, videoAssetId,
                teacherId, teacherId, now, teacherId, now, teacherId, now, teacherId, now, now, now);
        return id;
    }

    private void insertEnrollment(UUID studentId, UUID courseId, Timestamp now) {
        jdbcTemplate.update(
                "INSERT INTO enrollments (id, student_id, course_id, source, status, starts_at, created_at, updated_at, version) "
                        + "VALUES (?, ?, ?, 'CODE', 'ACTIVE', ?, ?, ?, 0)",
                UUID.randomUUID(), studentId, courseId, now, now, now);
    }

    private UUID insertQuestion(UUID teacherId, String type, String text, BigDecimal marks, String explanation,
                                String topic, String subject, String difficulty, String explanationPolicy, UUID createdBy, Timestamp now) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO questions (id, teacher_id, type, text, marks, explanation, topic, subject, difficulty, explanation_policy, status, created_by, created_at, updated_at, version) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE', ?, ?, ?, 0)",
                id, teacherId, type, text, marks, explanation, topic, subject, difficulty, explanationPolicy, createdBy, now, now);
        return id;
    }

    private void insertQuestionOption(UUID questionId, String text, boolean isCorrect, int sortOrder) {
        jdbcTemplate.update(
                "INSERT INTO question_options (question_id, text, is_correct, sort_order) VALUES (?, ?, ?, ?)",
                questionId, text, isCorrect, sortOrder);
    }

    private void copyQuestionToExam(UUID examId, UUID sourceQuestionId, BigDecimal marks, int sortOrder) {
        var qRow = jdbcTemplate.queryForMap(
                "SELECT type, text, explanation FROM questions WHERE id = ?", sourceQuestionId);
        Long eqId = jdbcTemplate.queryForObject(
                "INSERT INTO exam_questions (exam_id, source_question_id, type, text, marks, explanation, sort_order) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id",
                Long.class,
                examId, sourceQuestionId, qRow.get("type"), qRow.get("text"), marks, qRow.get("explanation"), sortOrder);

        var opts = jdbcTemplate.queryForList(
                "SELECT text, is_correct, sort_order FROM question_options WHERE question_id = ? ORDER BY sort_order",
                sourceQuestionId);
        for (var opt : opts) {
            jdbcTemplate.update(
                    "INSERT INTO exam_question_options (exam_question_id, text, is_correct, sort_order) VALUES (?, ?, ?, ?)",
                    eqId, opt.get("text"), opt.get("is_correct"), opt.get("sort_order"));
        }
    }

    private void seedActivationBatch(UUID teacherId, UUID courseId, String note, List<String> rawCodes, String hmacSecret, Timestamp now) {
        UUID batchId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO activation_code_batches (id, teacher_id, course_id, quantity, note, created_by, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                batchId, teacherId, courseId, rawCodes.size(), note, teacherId, now);
        for (String code : rawCodes) {
            String hash = ActivationCodeHasher.hash(code, hmacSecret);
            jdbcTemplate.update(
                    "INSERT INTO activation_codes (batch_id, code_hash, status) VALUES (?, ?, 'NEW')",
                    batchId, hash);
        }
    }

    private void insertNotification(UUID userId, String type, String title, String body, Timestamp now) {
        jdbcTemplate.update(
                "INSERT INTO notifications (user_id, type, title, body, payload, created_at) VALUES (?, ?, ?, ?, '{}'::jsonb, ?)",
                userId, type, title, body, now);
    }

    private void writeSamplePdf(String relativeKey) throws Exception {
        Path base = Path.of(appProperties.getAttachment().getStoragePath()).toAbsolutePath().normalize();
        Path target = base.resolve(relativeKey).normalize();
        Files.createDirectories(target.getParent());
        if (!Files.exists(target)) {
            String minimalPdf = "%PDF-1.4\n1 0 obj<< /Type /Catalog /Pages 2 0 R >>endobj\n"
                    + "2 0 obj<< /Type /Pages /Kids [3 0 R] /Count 1 >>endobj\n"
                    + "3 0 obj<< /Type /Page /Parent 2 0 R /MediaBox [0 0 300 144] >>endobj\n"
                    + "xref\n0 4\n0000000000 65535 f \n0000000009 00000 n \n0000000058 00000 n \n0000000115 00000 n \n"
                    + "trailer<< /Size 4 /Root 1 0 R >>\nstartxref\n190\n%%EOF\n";
            Files.writeString(target, minimalPdf, StandardCharsets.US_ASCII);
        }
    }

    private void logDemoBanner(String status) {
        log.info("""
                
                ======================================================================
                 Taleb Saidi Local Demo Environment — {}
                 Password for ALL demo accounts : {}
                 Login uses Egyptian Mobile Phone (shown below) + Password
                ----------------------------------------------------------------------
                 SUPER_ADMIN : 01000000001  (admin@talebsaidi.local)
                 SUPPORT     : 01000000002  (support@talebsaidi.local)
                 TEACHER 1   : 01000000003  (physics@talebsaidi.local)  [Physics]
                 TEACHER 2   : 01000000004  (chemistry@talebsaidi.local) [Chemistry]
                 TEACHER 3   : 01000000005  (arabic@talebsaidi.local)    [Arabic]
                 MODERATOR   : 01000000006  (moderator@talebsaidi.local) [Physics Staff]
                 STUDENT 1   : 01110000001  (student1@talebsaidi.local)  [Enrolled + Exam]
                 STUDENT 2   : 01110000002  (student2@talebsaidi.local)  [Unenrolled]
                ----------------------------------------------------------------------
                 Ready Activation Codes (Redeem in Student -> My Courses):
                   Physics Ch.2  : SAFD-PHYS-2266-3344 / SAFD-PHYS-2266-5566
                   Chemistry Ch.1: SAFD-CHEM-2266-3344
                   Arabic Nahw   : SAFD-ARAB-2266-3344
                 Frontend UI : http://localhost:5173
                 Backend API : http://localhost:8080  | Swagger: http://localhost:8080/swagger-ui.html
                ======================================================================
                """, status, DEMO_PASSWORD);
    }
}
