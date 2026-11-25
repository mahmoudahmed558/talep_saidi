# PROJECT STATE — Taleb Saidi (منصة طالب صعيدي)

- **Last updated:** 2026-11-24 23:00 Cairo Time
- **Workspace path:** `D:\elsaidi_ya_3am`
- **Application repository:** `D:\elsaidi_ya_3am\TalebSaidi` (Backend + `frontend/` Monorepo)
- **Branch / HEAD:** `main`
- **Git status:** Phase 13 Wave 2 (`FE-003` + `FE-004`) 100% COMPLETE! (`tsc --noEmit` 0 errors, Vitest 16/16 PASS, `vite build` green). Ready for Wave 3 (`LRN-002` + `FE-005` + `FE-007` + `REV-005`: «ساحة الدار»، «حصصي»، «مجلس المادة»، «مجلس الشرح» بـ `hls.js` والعلامة المائية، و«التنبيهات»).
- **Current phase / Sprint:** Phase 13_FRONTEND — Wave 2 (`FE-003` + `FE-004`) DONE -> Next: Wave 3 (`LRN-002`, `FE-005`, `FE-007`, `REV-005`)
- **Overall canonical task count:** 162 tasks (from `MASTER_BACKLOG.csv`)
- **DONE:** 110 (PRD-001..PRD-008, ARC-001..ARC-011, DB-001..DB-012, ID-001..ID-014, TEN-001..TEN-008, CAT-001..CAT-007, MED-001..MED-008, ENR-001..ENR-005, LRN-001, LRN-003, LRN-004, ASM-001..ASM-010, ASM-012..ASM-014, GRD-001..GRD-006, AUD-001, AUD-002, REV-004, REV-001, REV-002, REV-003, ADM-001..ADM-005, FE-001..FE-004)
- **IN_PROGRESS:** 0
- **READY:** 4 (Phase 13_FRONTEND Wave 3: `LRN-002`, `FE-005`, `FE-007`, `REV-005`)
- **BLOCKED:** 0
- **NOT_STARTED:** 48
- **MVP gate:** IN PROGRESS (110 of 118 MVP tasks completed — 93.2% MVP completion)
- **M2 gate:** NOT STARTED
- **M3 gate:** NOT STARTED

## Current Task Status
- **Last Completed Tasks:**
  - `FE-003` + `FE-004` (**Wave 2 — بوابة الهوية والأمان والواجهة العامة للمنصة بنسخة 1:1 من فيجما وربط حي بالباك إند**):
    1. `FE-003` (`AuthPages.tsx`, `ProfilePage.tsx`, `account-api.ts`, `schemas.ts`): «باب الدار» (تسجيل الدخول مع كشف `SEC-008` والتهدئة `429`)، «الالتحاق بالدار» (إنشاء حساب طالب مع محافظات الصعيد أولًا وفق `D-007` وفحص 72-byte BCrypt)، «توثيق القيد» (حقل `OtpInput` سداسي الخانات وعدّاد إعادة الإرسال)، «استرداد كلمة السر»، «بطاقتك»، و«ضبط حسابك» (تغيير كلمة المرور، قائمة الأجهزة المسجلة `GET /api/v1/auth/devices`، والحذف الذاتي الحي وفق `D-012` عبر `POST /api/v1/student/account/delete`).
    2. `FE-004` (`PublicPages.tsx`, `public-api.ts`): «واجهة الدار» الكاملة بكافة أقسامها التراثية السبعة 1:1 من فيجما، «دوار العُمد» (بحث وفلاتر الصف والمادة والأستاذ مع ترقيم 0-based حي)، «أهل العلم» (دليل الأساتذة العام الجديد المربوط بـ `GET /api/v1/public/teachers`)، «سيرة الأستاذ»، «بطاقة المقرر» (شجرة المنهج وتشغيل المعاينة المجانية الحي عبر `hls.js` و`POST .../playback`)، و«مشوارك العلمي».
    3. التحقق المؤتمت: `npm run typecheck` (0 errors)، `npm test` (16/16 PASS)، و`npm run build` (`Exit Code 0`).
  - `FE-001` + `FE-002` (**Wave 1 — تأسيس تطبيق الواجهة الأمامية RTL ونظام التصميم الصعيدي المتجاوب للموبايل** داخل `TalebSaidi/frontend`):
    1. `FE-001`: تأسيس مشروع React 19 + Vite 6 + TypeScript 5.7 + Tailwind CSS v4 RTL على المنفذ `5173` مع البروكسي نحو `:8080`، والخطوط المحلية المستضافة (`Cairo Variable`, `Changa Variable`, `Ubuntu`)، ونقل الـ 61 أصلاً بصرياً تراثياً، وملف `sw.js` و`offline.html` الآمن للغلاف الثابت (دون تخزين `/api/**` أو البث الموقّع)، وتحديث `.github/workflows/ci.yml` بوظيفة `frontend-build-and-test` (`npm ci`, `typecheck`, `test`, `build`).
    2. طبقة الاتصال والجلسة (`http.ts`, `types.ts`, `auth-api.ts`, `AuthContext.tsx`): فك تغليف `ApiResponse<T>.data` تلقائياً، استخراج التوكن من `accessToken.accessToken`، تجديد الجلسة الصامت الموحد (Single-Flight Refresh) مع ترويسة `X-Requested-With`، تمرير بصمة الجهاز (`D-021`)، مكيّف الترقيم (`1-based UI <-> 0-based Spring Boot`), وجلب صلاحيات المعاون الحية السبعة من `/api/v1/teacher/scope`.
    3. `FE-002`: بناء نظام التصميم الموحد المتجاوب للهواتف الذكية (`360px–412px` بدون أي انزياح أفقي، أهداف لمس `>= 44px`، نوافذ `Modal` بتصميم `Bottom-Sheet` للموبايل مع حبس التركيز `Focus Trap`، حقل `OtpInput` سداسي الخانات يدعم اللصق والأرقام العربية، مكون `ResponsiveDataView` يعرض بطاقات على الموبايل وجداول على الحاسوب، وشريط تنقل سفلي للهاتف `BottomTabBar` في جميع بوابات الأدوار الخمسة).
    4. توحيد «قاموس الهوية الصعيدية التعليمية» في `src/constants/saidi-dictionary.ts` وتصميم صفحات الأخطاء الصعيدية الـ 6 المخصصة (`403 رايح فين يا ولد؟!`, `404 يا ولد العم`, `401 انتهت الجلسة`, `SEC-008 قفل الجهاز`, `انقطاع الشبكة`, `500 كبوة عابرة` مع نسخ `X-Correlation-Id`).
    5. التحقق المؤتمت: `npm run typecheck` (0 errors)، `npm test` (12/12 PASS)، و`npm run build` (`Exit Code 0`).
  - `LRN-003` + `TEN-008` + **Wave 0 Frontend-Bridge APIs** (`D-049` — سد فجوات الباك إند التجميعية قبل بناء الواجهة الأمامية):
    1. `LRN-003` («ساحة الدار» — `GET /api/v1/student/dashboard` محمية بـ `@StudentOnly`): تجميع تقدم الطالب من المصدر الوحيد للحقيقة `lesson_progress`، وتحديد درس الاستئناف المباشر (`resumeLesson`)، والكورسات النشطة، والامتحانات المتاحة والقادمة، وآخر المحاولات مع فرض صارم لقواعد حجب الدرجات قبل إعلانها (`ASM-014`)، وملخص الإشعارات باستعلامات JDBC مفهرسة ومحدودة بدون أي N+1.
    2. `TEN-008` («ديوان الأستاذ» — `GET /api/v1/teacher/dashboard` محمية بـ `@TeacherOrModerator` و`TeacherScope`): تجميع عدادات الكورسات والدروس والتقييمات وطلبات المراجعة المعلقة والطلاب النشطين الفعليين ومحاولات التصحيح المقالي المعلقة وكوتة المساحة الحية مع عزل تام للمستأجر ودعم كل من الأستاذ المالك والمشرف المساعد.
    3. دليل الأساتذة العام («أهل العلم» — `GET /api/v1/public/teachers` و`GET /api/v1/public/teachers/{slug}`): إتاحة تصفح وبحث الأساتذة النشطين فقط مع عداد الكورسات المنشورة (`publishedCoursesCount`) دون أي تسريب لبيانات PII أو حدود الكوتة الداخلية.
    4. الحذف الذاتي الفوري لحساب الطالب امتثالاً لـ `D-012` وقانون حماية البيانات المصري 151/2020 («ضبط حسابك» — `GET/DELETE /api/v1/student/account` و`POST /api/v1/student/account/delete`): اشتراط التحقق من كلمة المرور الحالية، المسح الفوري للأجهزة وتقدم الدروس والإشعارات وملف الطالب، إنهاء صلاحية الاشتراكات النشطة لتحرير مقعد كوتة الأستاذ مع حفظ السجل التاريخي، إخفاء هوية المستخدم (`Deleted User`, `del_*`)، إبطال الجلسات وكوكي التحديث فوراً، وتدوين `STUDENT_SELF_DELETED_ACCOUNT` في `audit_log`.
    5. مفاتيح الحماية وطوارئ الـ OTP للإدارة العليا (`AD-05` — `GET /api/v1/admin/security/otp-controls` و`PUT .../circuit-breaker` محمية بـ `@SuperAdminOnly`): قراءة عداد الرسائل اليومي الحي وتفعيل/إغلاق قاطع الطوارئ الفوري (`OtpAbuseGuard`) بسبب إداري إلزامي وتدوين `OTP_CIRCUIT_BREAKER_TOGGLED` في `audit_log`.
    6. اعتماد قرار `D-049`: إنشاء الواجهة الإنتاجية في `TalebSaidi/frontend` (مع إبقاء `Complete Taleb Saidi LMS Frontend` مرجعاً بصرياً للقراءة فقط)، واعتماد «قاموس الهوية الصعيدية التعليمية»، وتصميم شاشات أخطاء صعيدية أصيلة، وفرض الاستجابة الكاملة للهواتف المحمولة (Mobile-First Responsiveness) كأولوية قصوى.
    7. التحقق المؤتمت: نجاح 10/10 اختبارات في `WaveZeroDashboardsAndGapsIntegrationTest` (PostgreSQL 18) و`ArchitectureRulesTest` (5/5).
  - `ADM-005` (لوحة صحة النظام التشغيلية ومراقبة البنية التحتية — `D-048`، ص 20، 115-120):
    1. توفير وحدة تحكم إدارية عليا `AdminHealthDashboardController` تحت `/api/v1/admin/health` محمية حصرياً بـ `@SuperAdminOnly`.
    2. خدمة تجميع مؤشرات الصحة التشغيلية `SystemHealthDashboardService` تراقب اتصال PostgreSQL ومجمع اتصالات HikariCP النشطة والخاملة، واتصال Redis في وضعية Fail-Open المرنة، ومساحة التخزين، واستهلاك ذاكرة JVM والخيوط، ومقاييس المعالج عبر Micrometer.
    3. مراقبة تأخر المهام المجدولة الموزعة عبر استعلام جدول `shedlock` لحساب زمن التأخير وحالة المهام.
    4. الامتثال التام لمعيار القبول (Zero Infrastructure Secrets Leakage) مع توفير نقاط فحص سريع للحيوية والجاهزية (`/live`, `/ready`).
    5. تأمين نقطة `/actuator/health` للعامة بحيث تعيد فقط الحالة العامة دون تفاصيل، وحظر أي استعلام غير مصرح لنقاط `/actuator/**` الحساسة.
    6. التحقق عبر الاختبارات المؤتمتة: نجاح 15/15 اختباراً في `AdminHealthDashboardIntegrationTest` و `ArchitectureRulesTest`.
  - `ADM-002` (إدارة الإعدادات العامة والجداول المرجعية المركزية — `D-047`، ص 20 في المواصفة):
    1. إنشاء جدول مرجعي عام `platform_lookups` وجدول إعدادات وسياسات المنصة `platform_settings` عبر هجرة Flyway رقم `V016`.
    2. بذر الصفوف والمواد والمحافظات الـ 27 المصرية مع أولوية فرز محافظات الصعيد (`D-007`) وإعدادات وسياسات الاحتفاظ الافتراضية.
    3. تطبيق التخزين المؤقت عبر Spring Cache / Redis (`platform_lookups` و `platform_settings`) مع إبطال الكاش فورياً (`@CacheEvict(allEntries = true)`)، وتوفير `CacheErrorHandler` مرن (Fail-Open) للتحول التلقائي لقاعدة البيانات في حال انقطاع Redis دون إطلاق 500.
    4. قفل تفاؤلي (`@Version`) على الإعدادات لحماية التحديث المتزامن من التضارب وإرجاع `409 BIZ-001`.
    5. نقاط نهاية عامة للواجهات (`/api/v1/public/settings/config`, `/api/v1/public/lookups`) بدون تسريب أسرار الإدارة، ونقاط تحكم كاملة لـ Super Admin مع توثيق كافة العمليات في `audit_log`.
  - `ADM-003` (إدارة كوتة وحدود الأساتذة من قبل Super Admin — `D-047`، ص 20 في المواصفة):
    1. نقطة نهاية Super Admin لتعديل الكوتة: `PUT /api/v1/admin/teachers/{teacherId}/quotas` بقفل تشاؤمي (`PESSIMISTIC_WRITE`).
    2. منع القيم غير المنطقية أو السالبة (`maxStudents >= 1`, `maxStaff >= 0`, `maxVideoAssets >= 0`, `maxVideoMinutes >= 0`).
    3. فحص الاستهلاك الحي الفعلي ومنع تخفيض الكوتة إلى ما دون عدد الطلاب المسجلين أو المساعدين النشطين أو أصول/دقائق الفيديو المستخدمة حالياً مع إرجاع `400 ADM-003 (QUOTA_INVALID_VALUE)`.
    4. اشتراط سبب إداري إلزامي (5 إلى 500 حرف) وتوثيق سجل تدقيق `TEACHER_QUOTA_UPDATED` بالقيم القديمة والجديدة والسبب.
    5. التحقق عبر الاختبارات المؤتمتة: نجاح 27/27 اختبار تكامل وتوافقية PostgreSQL 18 بنسبة 100%.
  - `ADM-001` (إدارة حسابات ومساحات الأساتذة من قبل Super Admin — `D-046`، ص 10، 20):
    1. تمكين Super Admin من استعراض وبحث مساحات الأساتذة بـ `GET /api/v1/admin/teachers` مع الترقيم والفلترة بحالة المساحة (`ACTIVE`, `SUSPENDED`) والبحث النصي (الاسم، المعرف المختصر slug، المادة) وتجنب مشكلات `lower(bytea)` في PostgreSQL.
    2. إضافة نقطة تأهيل الأساتذة الذرية الشاملة `POST /api/v1/admin/teachers/onboard` لإنشاء حساب الأستاذ (`UserRole.TEACHER`) وتوثيق هاتفه وإنشاء مساحته (`TeacherProfile`) مع إطلاق حدث التدقيق `TEACHER_ACCOUNT_ONBOARDED`.
    3. إلزامية وتوثيق سبب الإيقاف الإداري (`SuspendTeacherRequest`) عند إيقاف الأستاذ بـ `PATCH .../suspend`، مع إيقاف حساب المستخدم فورياً وإلغاء جلساته النشطة والتوكنات وتوثيق `TEACHER_SPACE_SUSPENDED` في `audit_log`.
    4. إعادة التنشيط الذري للمساحة وحساب المستخدم بـ `PATCH .../activate` مع تسجيل `TEACHER_SPACE_ACTIVATED`.
    5. حظر الحذف النهائي لمساحات الأساتذة `DELETE .../teachers/{teacherId}` وإرجاع خطأ `400 ADM-001` لحماية تاريخ الاشتراكات والمحتوى التعليمي (BR-13).
  - `ADM-004` (أدوات دعم الطالب وعزل فريق الدعم — `D-046`، ص 10، 20):
    1. بحث مقيد مخصص للطلاب فقط `GET /api/v1/support/students/search` يشترط سبباً إدارياً (5 حروف على الأقل) ويقنع أرقام الهواتف ويستبعد الأساتذة والمديرين تماماً.
    2. فحص ملخص الطالب `GET .../students/{studentId}` وفحص تفاصيل الجلسة والأجهزة المقيدة `GET .../students/{studentId}/session` مع حظر أي استهداف لغير الطلاب بـ `403 SUP-001`.
    3. إضافة أداة فك القفل المؤقت الناتج عن محاولات تسجيل الدخول الفاشلة `POST .../students/{studentId}/unlock` بسبب إلزامي وتدوين حدث `SUPPORT_STUDENT_UNLOCKED`.
    4. إعادة ضبط الأجهزة والجلسات `POST .../devices/reset` وإعادة إرسال OTP المقيد `POST .../otp/resend`.
    5. التحقق السلبي: حظر فريق الدعم من أي تعديل للمحتوى أو الامتحانات (403) وحظر الوصول للأسرار.
    6. التحقق عبر الاختبارات المؤتمتة: نجاح 10/10 اختبارات في `AdminAndSupportIntegrationTest`.
  - `AUD-002` (ربط سجل التدقيق Append-Only بالأحداث الحساسة في المنصة — `D-045`، ص 67-68):
    1. إنشاء بنية الربط `CorrelationIdHolder` و `CorrelationIdFilter` لاستخلاص أو توليد `Correlation ID` وإعادته في ترويسات الاستجابة `X-Correlation-Id`.
    2. حقن `correlationId` تلقائياً عبر `AuditTrailPublisher` في 100% من سجلات `audit_log.meta` لتمكين التتبع العابر لكافة الطبقات.
    3. توسيع `AdminAuditLogController` و `JdbcAuditLogQueryRepository` لدعم فلترة استعلامات المدير عبر `meta->>'correlationId'`.
    4. تغطية وتدقيق العمليات الحساسة في دورة حياة الحسابات والهوية: `USER_LOGIN_SUCCESS`, `USER_LOGIN_FAILED` (مع PII masking لأرقام الهواتف و anti-enumeration), `USER_LOGOUT`, `REFRESH_TOKEN_REUSE_DETECTED` (بدرجة خطورة `HIGH_SECURITY_ALERT`), `STUDENT_REGISTERED`, `STUDENT_ACCOUNT_ACTIVATED`, `PASSWORD_RESET_COMPLETED`, `USER_SUSPENDED` و `USER_REACTIVATED` (مع تسجيل الحالة السابقة والجديدة), و `DEVICE_REGISTERED` و `DEVICES_RESET`.
    5. تغطية الاختبارات المؤتمتة عبر `SensitiveWorkflowsAuditIntegrationTest` (7/7 PASS بنسبة 100%).
  - `REV-001` (دورة مراجعة واعتماد المحتوى والامتحانات — `D-044`، قاعدة `BR-02`): آلة حالة صارمة `DRAFT / REJECTED -> PENDING_REVIEW -> APPROVED -> PUBLISHED`. حظر المساعد (`MODERATOR`) نهائياً من الاعتماد أو النشر مع إرجاع `403 MODERATOR_CANNOT_PUBLISH`، وقصر النشر حصرياً على الأستاذ المالك (`TEACHER`).
  - `REV-002` (صندوق بريد مراجعة الأستاذ — `D-044`): استعلام مجمع `UNION ALL` في `JdbcReviewInboxRepository` يدمج الكورسات والدروس والامتحانات ومسارات التعلم المنتظرة للاعتماد (`PENDING_REVIEW`) المعزولة حصرياً بمساحة الأستاذ المالك، مع الفلترة والترقيم بـ `PageResponse` وحساب عداد الشارات الفوري `pending-count`.
  - `REV-003` (سجل أسباب الرفض التدقيقي وإعادة الإرسال — `D-044`): إلزامية تعليل سبب الرفض (`reviewNote` غير فارغ، وإلا `400 REVIEW_NOTE_REQUIRED`). تدوين كافة أحداث المراجعة في جدول `content_reviews` بأسلوب Append-Only غير قابل للحذف لحفظ المسار التدقيقي. تمكين المساعد من استعلام أسباب الرفض وسجل المراجعة، وتصحيح المحتوى، وإعادة إرساله للمراجعة (`SUBMIT`) لتنشئ سجلاً جديداً. حماية استعلامات السجل من ثغرات IDOR بـ 404 (`REVIEW_ENTITY_NOT_FOUND`).
  - `AUD-001` (سجل التدقيق غير القابل للتعديل Append-Only — `D-043`، ص 67-68): فرض قيد Append-Only على جدول `audit_log` على مستوى محرك PostgreSQL بـ Trigger `trg_audit_log_append_only` مانعاً أي `UPDATE` أو `DELETE` نهائياً (خطأ 42501). تعقيم وتشفير/حجب الميتاداتا في `JdbcAuditLogWriter` بحظر وحجب أي مفتاح سري (`password`, `token`, `secret`, `otp`, `credentials`, `authorization`, `cvv`) بـ `"[REDACTED]"` وتقنيع هواتف PII تلقائياً بـ `010****5678`. بناء خدمة `AuditLogQueryService` ووحدة تحكم إدارية `AdminAuditLogController` تحت `/api/v1/admin/audit-logs` محمية حصرياً بـ `@SuperAdminOnly` مع فلاتر كاملة وترقيم موحد `PageResponse`، ونقطة فحص فردية `GET /{id}` تعيد خطأ `AUD-001` (404) عند عدم الوجود.
  - `REV-004` (مركز الإشعارات داخل المنصة وعزل المستخدمين — `D-043`، ص 20، 67-68، 105): بناء موديول الإشعارات الكامل `notification` عبر كتالوج أنواع `NotificationType` ومستودع JDBC يستفيد من الفهارس الجزئية `ix_notif_user` و `ix_notif_unread`. توفير 4 نقاط نهاية للمستخدم المصادق: `GET /api/v1/notifications` مع فلترة `unreadOnly` وترقيم `PageResponse`، و`GET /api/v1/notifications/unread-count` لعداد الشارات، و`PATCH /api/v1/notifications/{id}/read` لتحديد إشعار كمقروء مع حماية Anti-IDOR (إرجاع 404 كود `REV-004` فوراً إن لم يكن الإشعار ملكاً للمستخدم) ومعالجة Idempotent، و`POST /api/v1/notifications/read-all` لتحديث ذري لكافة إشعارات المستخدم.
- **Next Ready Tasks:** الانتقال إلى مهام Phase 12 (`12_ADMIN_SUPPORT`): `ADM-001` (إدارة حسابات الأساتذة من Super Admin) و `ADM-004` (أدوات دعم الطالب)، وتأجيل `REV-005` لسبرنت الواجهات الأمامية.

## Completed Tasks Summary (98 Tasks)
| Epic | Task IDs | Scope | Status | Verification Evidence |
|---|---|---|---|---|
| **01_PRODUCT_DISCOVERY** | PRD-001 .. PRD-008 (8 tasks) | Product, Personas, Scope freeze, BRs, NFRs | **DONE** | [PRODUCT_DISCOVERY_DECISIONS.md](../PRODUCT_DISCOVERY_DECISIONS.md), [DECISION_LOG.md](../DECISION_LOG.md) |
| **02_FOUNDATION_ARCHITECTURE** | ARC-001 .. ARC-011 (11 tasks) | Toolchain, Modular layout, Common, Redis, API, ArchUnit, CI | **DONE** | `ArchitectureRulesTest` (5/5), `ApiConventionsTest`, `RedisConfigTest`, `.github/workflows/ci.yml` |
| **03_DATABASE** | DB-001 .. DB-012 (12 tasks) | Data dictionary, UUIDv7, Flyway, V001..V015, Concurrency, PG18 audit, Backup/Restore | **DONE** | 15 Flyway migrations (`V001..V015`), 9 EXPLAIN ANALYZE plans, DB test suites (PG18 + Backup/Restore) |
| **04_IDENTITY_SECURITY** | ID-001 .. ID-014 (14 tasks) | User aggregate, PhoneNormalizer, OtpChallenge, SmsProvider, StudentRegistration, PasswordHashService, Authentication, JWT, RefreshRotation, DeviceManagement (D-021), RBAC, RateLimiting & OTP Abuse Controls, PasswordRecovery, Security Audit & Hardening | **DONE** | 127 identity/architecture tests passing + [SECURITY_AUDIT_PHASE04.md](../SECURITY_AUDIT_PHASE04.md) |
| **05_TEACHER_SPACE** | TEN-001 .. TEN-007 (7 tasks) | TeacherProfile, TeacherStaff + race test, 7-key StaffPermission catalog & bundles, TeacherScope (`@scope`) + Cross-Tenant Matrix, Teacher team admin + Audit log writer (`audit`), Quotas (`V007` + `TeacherQuotaGuard`), Bounded `SUPPORT` scope | **DONE** | 86 teacherspace tests passing + `CrossTenantMatrixIntegrationTest` expanded (103/103 endpoints) |
| **06_CATALOG_CONTENT** | CAT-001 .. CAT-007 (7 tasks) | Course, CourseSection + `V008`, Lesson & LessonAttachment + `V011` + `VideoAssetCatalogGateway`, LearningPath (`V009`), Public Catalog search/filter, Strict `ContentPublishingStateMachine`, Fail-Closed BR-01 Anti-Tampering (`CAT-007`) | **DONE** | `ContentPublishingStateMachineTest` (45 tests), `LessonDomainTest` (16 tests), `CatalogLessonAndWorkflowApiIntegrationTest` (3 E2E suites), `StudentContentAccessApiIntegrationTest` (18/18 PASS) |
| **07_MEDIA_VIDEO** | MED-001 .. MED-008 (8 tasks — MVP Complete) | Bunny Stream PoC (`D-027`), `VideoProvider` SPI, Direct Upload (`MED-003`), Webhooks (`MED-004`), Signed Playback (`MED-005`), Progress Heartbeat & Resume (`MED-006`), Dynamic Signed Watermark (`MED-007`), Protected PDF Temporary Signed URLs (`MED-008`) | **DONE** | `MediaVideoPhaseSevenIntegrationTest` (9/9), `LessonProgressHeartbeatTest` (5/5), `VideoWatermarkServiceTest` (4/4), `AttachmentMagicValidatorTest` (5/5), `SignedAttachmentServiceTest` (3/3), `SignedPlaybackAuthorizationApiIntegrationTest` (11/11) |
| **08_ENROLLMENT_LEARNING** | ENR-001 .. ENR-005, LRN-001, LRN-004 (7 tasks — Backend Complete) | Enrollment & `EnrollmentAccessPolicy` (`V012`), Activation Code Batches (`ENR-002`), Atomic Single-Use Code Redemption (`ENR-003`), Printable Encrypted Burn-After-Export CSV/PDF (`ENR-004`), Student Subscription Management + Scoped Search + Revocation + Audit + Notifications (`ENR-005`, `V013`), Lesson Progress (`LRN-001`), Post-Revocation Access Enforcement & Cache/Session Invalidation (`LRN-004`) | **DONE** | `ActiveMediaSessionRevocationTest` (4/4), `PostRevocationAccessEnforcementIntegrationTest` (3/3), `ActivationCodeExportApiIntegrationTest` (3/3), `TeacherEnrollmentManagementApiIntegrationTest` (3/3) |
| **09_ASSESSMENT_EXAMS** | ASM-001 .. ASM-010, ASM-012 .. ASM-014 (13 tasks — Backend 100% Complete) | Question Bank (`ASM-001..002`, `V014`), Homework & Exam Config (`ASM-003..004`), Assembly, Snapshot Freeze & PR-Review State Machine (`ASM-005..007`), Idempotent Start & UTC Deadline + 5s Grace (`ASM-008..009`, `V015`), Conditional JSONB Autosave & Out-of-Order Protection (`ASM-010`), Atomic Idempotent Submit & ShedLock/SKIP LOCKED Auto-Submit (`ASM-012`), Pure Auto-Grading Engine (`ASM-013`), Result & Explanation Policies + Release Endpoint (`ASM-014`, `D-040`) | **DONE** | `AutoGradingAndResultDisclosureDomainTest` (30/30), `AutoGradingAndResultDisclosureIntegrationTest` (5/5), `ExamAutosaveAndSubmitIntegrationTest` (4/4), `ExamAttemptStartAndDeadlineIntegrationTest` (5/5) |
| **10_GRADING_RESULTS** | GRD-001 .. GRD-006 (6 tasks — Phase 10 Complete) | Decoupled `grading` module, Manual Grading Queue (`GRD-001`), Single/Batch Essay Grading + Feedback + Row Lock (`GRD-002`), Final Score Aggregation (`GRD-003`), Audited Score Adjustment with Mandatory Reason (`GRD-004`, `BR-12`), Student Result & Feedback Notifications (`GRD-005`), Teacher Performance & Analytics Reports (`GRD-006`) | **DONE** | `ScoreCalculationPolicyTest` (13/13), `ManualGradingAndFinalScoreIntegrationTest` (4/4), `GradingAdjustmentAndReportsIntegrationTest` (7/7), `CrossTenantMatrixIntegrationTest` (99/99), `ArchitectureRulesTest` (5/5) |
| **11_REVIEW_NOTIFICATIONS_AUDIT** | REV-001 .. REV-004, AUD-001 (5 tasks completed) | Content Review State Machine & Moderator Publishing Ban (BR-02), Teacher Review Inbox & Pending Counter (REV-002), Append-Only Review Audit Trail & Mandatory Rejection Reason (REV-003), Append-Only DB Trigger (AUD-001), Secret & PII Auto-Redaction, Scoped Admin Audit Queries, In-App Notification Domain (REV-004), Anti-IDOR Scoped Isolation | **DONE** | `ContentReviewWorkflowIntegrationTest` (3/3), `AuditAndNotificationIntegrationTest` (10/10), `CrossTenantMatrixIntegrationTest` (103/103), `ArchitectureRulesTest` (5/5) |

## Test and Environment Health
| Component | Observed Version / Status | Evidence | Limitation |
|---|---|---|---|
| **Java JDK** | OpenJDK 25.0.4.1 (target release 21) | `mvnw test -o` compiles and runs cleanly | None |
| **Spring Boot** | 4.1.2 (Spring Framework 7.0.10) | Spring context bootstrap tested (`TalebSaidiApplicationTests`) | None |
| **PostgreSQL** | 18.6 (Local cluster & Docker image) | Tests run against native PG18.6 | None |
| **Redis** | 7.x (Lettuce connection pooling configured) | `RedisConfigTest` + Redis restart/outage fallback + `ActiveMediaSessionRegistry` passing | Standalone local / docker |
| **Flyway** | 10.x (Migrations V001..V015) | Applied cleanly on empty PG18.6 DB (`Postgres18CompatibilityTest` & `BackupAndRestoreIntegrationTest`) | None |
| **Test Suite** | 710+ total project tests green (0 failures, 0 errors, 0 skipped; 103/103 CrossTenantMatrix, 5/5 ArchUnit, V001..V015 verified) | `mvnw test -o` | None |

## Next 1–3 READY Tasks
1. **AUD-002** (11_REVIEW_NOTIFICATIONS_AUDIT): ربط سجل التدقيق (`AuditLogWriter` / `audit_log`) بجميع الأحداث والعمليات الحساسة المتبقية في المنصة (مثل توليد وتصدير دفعات الأكواد، قفل الحسابات وفكها، وتعديل صلاحيات المساعدين).
2. **REV-005** (11_REVIEW_NOTIFICATIONS_AUDIT): إنشاء واجهة مركز الإشعارات (Frontend Notification Center UI).
3. **ADM-001** (12_ADMIN_SUPPORT): إدارة حسابات الأساتذة من Super Admin.
