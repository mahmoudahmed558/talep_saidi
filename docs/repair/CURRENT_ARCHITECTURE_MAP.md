# CURRENT ARCHITECTURE MAP — خريطة الموديولات وحدود العمارة الحالية (`Wave 00`)

توثق هذه الوثيقة البنية الفعلية لمستودع `D:\elsaidi_ya_3am\TalebSaidi` كما تحرسها اختبارات `ArchitectureRulesTest.java` (**8/8 PASS**)، لضمان عدم كسر أي حد معماري أثناء تنفيذ الموجات `01..08`.

---

## 1. الحزم العليا الـ 13 (`12 Business Modules + common`)

الجذر البرمجي: `com.elsaidi.TalebSaidi`

| # | الموديول | المسؤولية النطاقية (`Domain Responsibility`) | الجداول المملوكة (`Flyway V001..V016`) | منافذ التواصل المسموحة للموديولات الأخرى (`application` / `api`) |
| :-: | :--- | :--- | :--- | :--- |
| 0 | **`common`** | البنية المشتركة المستقلة: `ApiResponse`, `ApiError`, `ErrorCode`, `GlobalExceptionHandler`, `TeacherScope`, `StaffPermission`, `AuditTrailPublisher`, `ContentReviewTrailPublisher`, `TenantDatabaseSessionHelper`, `SensitiveLogMasker` | — (لا يملك جداول أعمال؛ مستقل 100% عن كل الموديولات) | يُستهلك من الجميع ولا يعتمد على أي موديول أعمال (`commonMustNotDependOnBusinessModules`). |
| 1 | **`identity`** | الحسابات الموحدة، التوثيق `JWT + HttpOnly Refresh Cookie`، `PhoneNormalizer`، `OTP` وقاطع الطوارئ، بصمة الجهاز الوحيد (`D-021`)، عمليات `SUPPORT` على الطلاب، والحذف الذاتي للطالب (`D-012`) | `users`, `student_profiles`, `devices`, `refresh_tokens`, `otp_challenges` | `UserLifecycleService`, `PasswordHashService`, `UserAccountView`, `UserSummaryView`, `PhoneNormalizer`. |
| 2 | **`teacherspace`** | جذر عزل المستأجر (`TeacherProfile`)، ربط المعاونين (`TeacherStaff` — معاون لأستاذ واحد `BR-03`)، مفاتيح الصلاحيات السبع (`StaffPermissionGrant`)، وحصص السعة (`Quotas`) | `teacher_profiles`, `teacher_staff`, `staff_permissions` | `TeacherSpaceService`, `TeacherQuotaService`, `JdbcTeacherScopeResolver` (ينفذ `TeacherScopeResolver` من `common`). |
| 3 | **`catalog`** | المقررات (`Course`)، الأبواب (`CourseSection`)، الدروس (`Lesson`)، المرفقات (`LessonAttachment`)، المسارات (`LearningPath`)، آلة حالات النشر (`CAT-006`)، والكتالوج العام | `courses`, `course_sections`, `lessons`, `lesson_attachments`, `learning_paths`, `learning_path_courses` | `CourseCatalogGateway`, `CatalogCourseService`, `CatalogLessonService`, `CourseSummaryDto`, `LessonOwnershipSummaryDto`. |
| 4 | **`media`** | تجريد مزودي الفيديو (`VideoProvider`: `BunnyStreamVideoProvider` / `MockVideoProvider`)، تذاكر الرفع المباشر، معالجة الـ Webhooks، البث الموقّع، العلامة المائية الجنائية، وتذاكر تنزيل الملازم الموقّعة | `video_assets` | `VideoAssetCatalogGateway`, `MediaUploadService`, `VideoPlaybackService`, `VideoWatermarkService`. *(يحظر `ArchUnit` الوصول لحزمة `media.infrastructure` من خارج `media`).* |
| 5 | **`enrollment`** | اشتراكات الطلاب، دفعات أكواد التفعيل المشفرة بـ `HMAC-SHA256`، التفعيل الذري لمرة واحدة، التصدير المحروق بعد التحميل (`Burn-After-Export`)، وإيقاف/إلغاء الاشتراك | `enrollments`, `activation_code_batches`, `activation_codes` | `EnrollmentAccessPolicy` (بوابة التحقق من الاشتراك النشط قبل فتح الدروس والامتحانات). |
| 6 | **`learning`** | تتبع تقدم الطالب بالدرس (`60%` لفتح الدرس التالي)، عداد المشاهدات (`maxViews`)، ولوحة الطالب التجميعية «ساحة الدار» (`StudentDashboardService`) | `lesson_progress` (+ قراءة استعلامية مقيّدة عبر JDBC لبطاقات لوحة الطالب) | `LessonProgressService`, `StudentDashboardService`. |
| 7 | **`assessment`** | خزانة الأسئلة (`Question`, `QuestionOption`)، الامتحانات والواجبات (`Exam`)، التجميع المجمّد (`ExamQuestion` Copy-on-Add `BR-07`)، محرك بدء المحاولة والحفظ التلقائي والتسليم الآلي (`ShedLock`) والتصحيح الآلي | `questions`, `question_options`, `exams`, `exam_questions`, `exam_question_options`, `exam_attempts`, `attempt_answers` | `AssessmentManagementService`, `ExamAttemptService`, `QuestionBankService`. |
| 8 | **`grading`** | طابور التصحيح اليدوي للمقالي (`FIFO`)، رصد درجات المقالي، احتساب الدرجة النهائية، تعديل الدرجة بسبب تدقيقي (`BR-12`)، وتقارير «ميزان الفصل» | يعمل عبر `JdbcManualGradingRepository` على `exam_attempts` و`attempt_answers` دون خرق كيانات JPA الخاصة بـ `assessment` | `ManualGradingService`, `ScoreCalculationPolicy`. |
| 9 | **`review`** | صندوق اعتماد الأستاذ الموحد (`TeacherReviewInbox`) وسجل قرارات المراجعة غير القابل للحذف (`Append-Only`) | `content_reviews` | يتلقى الأحداث عبر `ContentReviewTrailPublisher` ويخدم `/api/v1/teacher/reviews/**`. |
| 10 | **`notification`** | مركز التنبيهات الموحد داخل المنصة لجميع الأدوار وعدّاد غير المقروء | `notifications` | مستمعو أحداث النشر/التصحيح/التفعيل + `NotificationController`. |
| 11 | **`audit`** | سجل التدقيق الأمني والإداري غير القابل للتعديل أو الحذف (`trg_audit_log_append_only`) مع تقنيع الهواتف وحجب الأسرار تلقائيًا | `audit_log` | يستقبل الأحداث عبر `AuditTrailPublisher` ويخدم `/api/v1/admin/audit-logs`. |
| 12 | **`platform`** | إعدادات المنصة العامة، القوائم المرجعية (`Lookups`)، لوحة الصحة التشغيلية (`SystemHealthDashboardService`)، بوابة توسيع الدفعات، وبذر التطوير المحلي (`LocalDemoDataSeeder`) | `platform_settings`, `platform_lookups`, `shedlock` | `PlatformSettingsService`, `PlatformLookupsService`, `SystemHealthDashboardService`. |

---

## 2. القواعد الـ 8 الحاكمة في `ArchitectureRulesTest` (خط أحمر في كل الموجات)

1. **`commonMustNotDependOnBusinessModules`**: يُمنع إضافة أي مرجع في `common` يشير إلى أيٍ من الموديولات الـ 12.
2. **`modulesMustNeverDependOnAnotherModulesInfrastructure`**: يُمنع منعًا باتًا استيراد أي `Repository` أو محوّل تحت `..infrastructure..` من خارج الموديول المالك له.
3. **`modulesMustNeverDependOnAnotherModulesJpaEntities`**: يُمنع استيراد أي كلاس `@Entity` في حزمة `..domain..` عبر موديول آخر (استخدم DTOs في `..application..` أو `..api..` فقط).
4. **`controllersMustNotAccessRepositoriesOrDatabaseClientsDirectly`**: يُمنع حقن `Repository` أو `JdbcClient` أو `JdbcTemplate` أو `EntityManager` داخل أي `*Controller`.
5. **`controllerEndpointsMustNeverReturnJpaEntities`**: جميع دوال الـ Controllers العامة تُرجع `ResponseEntity<ApiResponse<...Dto/View>>` أو `ResponseEntity<byte[]>` ولا تُرجع `@Entity` أبدًا.
6. **`domainMustNotDependOnOuterLayers`**: كلاسات `..domain..` لا تستورد شيئًا من `..api..` أو `..infrastructure..` أو `org.springframework.web..` أو `jakarta.servlet..`.
7. **`mediaApplicationMustNotDependOnVendorAdapters`**: طبقة `media.application` تتعامل فقط مع واجهة `VideoProvider` ولا تستورد `BunnyStreamVideoProvider` أو `MockVideoProvider` أو أي محوّل تخزين محلي مباشرة.
8. **`otherModulesMustNotDependOnMediaInfrastructure`**: يُمنع وصول أي موديول خارجي إلى `media.infrastructure..`.

---

## 3. خريطة الواجهة الأمامية (`TalebSaidi/frontend/src`)

| الطبقة / المسار | الملفات الحالية | الملاحظات المعمارية |
| :--- | :--- | :--- |
| **الاتصال والجلسة والأخطاء** | `api/config.ts`, `api/http.ts`, `api/types.ts`, `api/auth-api.ts` | التوكن في الذاكرة فقط (`inMemoryAccessToken`)، تجديد الجلسة موحّد (`refreshSession`), فك تغليف `ApiResponse` مركزي، وترجمة الأخطاء في `getArabicErrorMessage`. |
| **عملاء الـ API حسب النطاق** | `public-api.ts`, `account-api.ts`, `student-learning-api.ts`, `student-assessments-api.ts`, `teacher-content-api.ts`, `teacher-ops-api.ts`, `grading-api.ts`, `admin-support-api.ts`, `notifications-api.ts` | مفصولة بوضوح حسب الدور والموديول لتسهيل التقسيم الكسول (`Code Splitting`). |
| **الحماية وسياق الهوية** | `auth/AuthContext.tsx` (`AuthProvider`, `RequireAuth`, `RequireRole`) | يحتاج في `Wave 01 / 03` إلى إصلاح قراءة `TeacherScopeDto` وإضافة `RequireStaffPermission` وتحديث حي لـ `/teacher/scope`. |
| **مكونات النظام التصميمي** | `components/ui/index.tsx`, `components/media/ProtectedHlsPlayer.tsx`, `components/feedback/SaidiErrorScreens.tsx`, `layouts/Layouts.tsx` | يحتوي `components/ui/index.tsx` على مكونَي `Modal` و`Drawer` المطلوب إصلاح دورة الفوكس فيهما في `Wave 02`. |
| **بوابات الصفحات حسب الدور** | `pages/public/*`, `pages/auth/*`, `pages/shared/*`, `pages/student/*`, `pages/teacher/*`, `pages/moderator/*`, `pages/admin/*`, `pages/support/*` | مقسمة كسولًا عبر `React.lazy` في `App.tsx`. |
