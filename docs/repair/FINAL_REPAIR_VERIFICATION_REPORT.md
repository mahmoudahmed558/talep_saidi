# FINAL REPAIR VERIFICATION REPORT — التقرير النهائي للتحقق الشامل واعتماد مرشح الإصدار

- **المشروع:** منصة «طالب صعيدي» التعليمية (`TalebSaidi LMS`)
- **تاريخ التقرير:** `2026-12-02`
- **الموجة:** `Wave 08 — Full Regression & Release Gate (ISS-REL)`
- **حالة الاعتماد النهائية (Release Candidate Verdict):** **`GO — Release Candidate Verified (18 / 18 VERIFIED, 0 P0 Open)`**
  > **ملاحظة حوكمة إلزامية (`PROMPT_08`):** هذا الاعتماد يثبت جاهزية **مرشح الإصدار البرمجي (Application Release Candidate)** عبر جميع البوابات الأمنية والوظيفية والمعمارية واختبارات الانحدار الشاملة والنسخ الاحتياطي. **لا يُخلط هذا الاعتماد ببوابة النشر الإنتاجي الفعلية (Production Ops Cutover)** التي تشمل تجهيز خادم `VPS`، شهادات `TLS`، نطاق `DNS`، مفاتيح مزودي الإنتاج الحقيقيين (`Bunny Stream` / `SMS` / `Turnstile` / `Vision API`)، وتجربة التشغيل التجريبي (`Pilot`).

---

## 1. البيئة وإصدارات البناء وسجل الـ Commits (Waves 01–08)

### 1.1 البيئة التشغيلية الفعلية (Verified Environment)
| المكوّن | الإصدار الفعلي المثبّت والمختبَر |
| :--- | :--- |
| **OS** | Windows |
| **JDK / Compiler Target** | OpenJDK Temurin `25.0.4.1+1-LTS` (تجميع `javac --release 21` وفق `pom.xml`) |
| **Backend Framework** | Spring Boot `4.1.2` + Spring Security + Flyway + ArchUnit `1.3.0` |
| **Database Engine** | PostgreSQL `18.6` (Embedded real PostgreSQL 18.6 في اختبارات التكامل) |
| **Schema & Migrations** | **`21` هجرة Flyway (`V001..V021`)** — **`37` جدولًا أساسيًا** في `public` |
| **Frontend Runtime & Stack** | Node.js `v22.14.0` / npm `11.6.1` / React 19 / TypeScript / Vite / Vitest |

### 1.2 سلسلة الـ Commits الكاملة لبرنامج الإصلاح (`main`)
| الموجة | Code Commit | Docs / Handoff Commit | البنود المغلقة |
| :---: | :---: | :---: | :--- |
| **Wave 01** | `bd6d444` | `a61a20d` | `ISS-10A`, `ISS-10B`, `ISS-09A`, `ISS-07B` |
| **Wave 02** | `3009695` | `bc48d0e` | `ISS-05A`, `ISS-11.5`, `ISS-03`, `ISS-07A-1`, `ISS-02` |
| **Wave 03** | `ee8f4ca` | `20cf4bb` | `ISS-09B` |
| **Wave 04** | `33ae629` | `8c478e2` | `ISS-05B`, `ISS-08`, `ISS-11.2`, `ISS-11.3` |
| **Wave 05** | `d1b06cc` | `ff0d99f` | `ISS-07A-2` |
| **Wave 06** | `fc35ad9` | `51b5e4d` | `ISS-06` |
| **Wave 07** | `6d1d04d` | `d0449b1` | `ISS-01` |
| **Wave 08** | `73667ec` | *(commit هذا التقرير)* | `ISS-REL` (بوابة الإغلاق الشاملة `18 / 18`) |

---

## 2. ملخص مصفوفة التتبع الكاملة (18 / 18 VERIFIED — صفر P0 مفتوح)

| # | Issue ID | الملخص التنفيذي | الأولوية | الموجة | الحالة النهائية |
| :-: | :---: | :--- | :---: | :---: | :---: |
| 1 | `ISS-10A` | منع تسريب الإجابات الصحيحة والشرح قبل تحقق السياسة (خادميًا + JSON خام) | P0 | Wave 01 (+05) | **`VERIFIED`** |
| 2 | `ISS-10B` | إزالة تكرار الطلاب في تقارير الأستاذ وتوحيد حساب الدرجة الرسمية | P0 | Wave 01 (+05) | **`VERIFIED`** |
| 3 | `ISS-09A` | إصلاح عقد `/teacher/scope` وقصر تعديل الدرجات والقرارات الحساسة على المالك | P0 | Wave 01 | **`VERIFIED`** |
| 4 | `ISS-07B` | تنظيف مفاتيح صلاحيات المساعدين التاريخية (`V017`) + `CHECK` + `correlationId` | P0 | Wave 01 | **`VERIFIED`** |
| 5 | `ISS-05A` | التوليد التلقائي للـ `slug` من العناوين العربية ومعالجة التصادم | P0 | Wave 02 | **`VERIFIED`** |
| 6 | `ISS-11.5` | تعريب 100% من أكواد `ErrorCode.java` (85+ كودًا) وحجب التفاصيل التقنية/SQL | P0 | Wave 02 | **`VERIFIED`** |
| 7 | `ISS-03` | إصلاح دورة حياة التركيز (`useDialogLifecycle`) في جميع `Modal`/`Drawer` | P0 | Wave 02 | **`VERIFIED`** |
| 8 | `ISS-07A-1` | توحيد عقد `ExamResultPolicy` (`IMMEDIATE`, `AFTER_CLOSE`, `MANUAL`) | P0 | Wave 02 | **`VERIFIED`** |
| 9 | `ISS-02` | تحديث بيانات التواصل الرسمية والواتساب والبريد في المنصة والسياسات | P1 | Wave 02 | **`VERIFIED`** |
| 10 | `ISS-09B` | استكمال ديوان المعاون بالصلاحيات السبع المستقلة والتحديث الحي للصلاحيات | P0/P1 | Wave 03 | **`VERIFIED`** |
| 11 | `ISS-05B` | خط الرفع والبث المحلي الحقيقي (`HTTP 206 Range`) وملفات `PDF` وإزالة `mock-cdn.local` | P0 | Wave 04 | **`VERIFIED`** |
| 12 | `ISS-08` | منظومة الصور الشخصية للأدوار الأربعة والأغلفة وصور الأسئلة المقيّدة (`V018`) | P1 | Wave 04 | **`VERIFIED`** |
| 13 | `ISS-11.3` | دعم دروس القراءة والملازم (`READING`/`MIXED`) وإتمامها دون فيديو | P0/P1 | Wave 04 | **`VERIFIED`** |
| 14 | `ISS-11.2` | النشر المباشر للمالك (`direct-publish`) مع تسجيل كامل لسجل المراجعات والتدقيق | P1 | Wave 04 | **`VERIFIED`** |
| 15 | `ISS-07A-2` | فصل سياسات كشف الحلول والدرجة الرسمية (`V019`) + المعالج ثلاثي الخطوات + واجب الحصة | P0/P1 | Wave 05 | **`VERIFIED`** |
| 16 | `ISS-06` | مجموعات الأسئلة (`V020`) + الإدخال الذري حتى 150 سؤالًا + المسح الذكي ومراجعة `Staging` | P1/P2 | Wave 06 | **`VERIFIED`** |
| 17 | `ISS-01` | مركز قيادة السوبر أدمن التساعي (`V021`) + البث والإيقاف الطارئ وتصدير CSV مقنّع | P1/P2 | Wave 07 | **`VERIFIED`** |
| 18 | `ISS-REL` | فحص الانحدار الشامل، الـ 12 رحلة E2E، Backup/Restore DR، وبوابة الاعتماد النهائية | Gate | Wave 08 | **`VERIFIED`** |

---

## 3. أدلة وأوامر الاختبارات الفعلية — Backend Gates (865+ اختبارًا على PostgreSQL 18.6)

### 3.1 تشغيل المشروع بالكامل (`124` فئة اختبار قائمة + `Wave08` = **`125` فئة اختبار**)
1. **التشغيل الشامل لكامل المشروع (`.\mvnw.cmd test`):**
   - تم تنفيذ كامل حزمة المشروع (`853` اختبارًا في `124` فئة على PostgreSQL 18.6).
   - اكتشفت الحزمة `11` انجراف اختبار قديم متوقع ناتج عن ترقية المخطط والأمن في الموجات `01..07` (مثل تفعيل ملف `integration` لعزل الاختبارات عن `application-local.yml`، وترقية عدّاد الهجرات من `16 -> 21` وعدّاد الجداول من `33 -> 37` في اختبارات `Backup/DR`، وإبطال جلسة الأستاذ المعلّق فوريًا بـ `401`، وإزالة `finalScore` الفارغة بـ `NON_NULL`).
   - تم تصحيح جميع الاختبارات الـ 11 بدقة دون أي تعديل في كود الإنتاج، ثم إعادة تشغيل جميع الفئات المتأثرة + `ArchitectureRulesTest` + `Postgres18CompatibilityTest` + `CrossTenantMatrixIntegrationTest`:
     - **الأمر:**
       ```powershell
       .\mvnw.cmd test "-Dtest=BackupAndRestoreIntegrationTest,DisasterRecoveryRpoRtoIntegrationTest,ExamAutosaveAndSubmitIntegrationTest,ManualGradingAndFinalScoreIntegrationTest,BusinessRulesVerificationSuiteIntegrationTest,StaffPermissionApiIntegrationTest,TeacherSpaceApiIntegrationTest,AuthSecurityApiIntegrationTest,MediaVideoPhaseSevenIntegrationTest,SignedPlaybackAuthorizationApiIntegrationTest,ArchitectureRulesTest,Postgres18CompatibilityTest,CrossTenantMatrixIntegrationTest"
       ```
     - **النتيجة الفعلية:** **`Tests run: 179, Failures: 0, Errors: 0, Skipped: 0 — BUILD SUCCESS`**
     - *ملاحظة الاختبار الوحيد المتخطّى في التشغيل الكامل:* `DockerComposeSmokeIntegrationTest` (يتطلب Docker daemon غير مشغّل محليًا؛ يُعدّ خارج نطاق الاختبارات المضمنة ومصمم لبيئة CI/Docker).

2. **حزمة الإثبات النهائية المجمّعة لجميع الموجات الـ 8 + ArchUnit + PostgreSQL 18.6:**
   - **الأمر:**
     ```powershell
     .\mvnw.cmd test "-Dtest=Wave01SecurityAndIntegrityIntegrationTest,Wave02CourseSlugIntegrationTest,Wave03ModeratorPermissionMatrixIntegrationTest,Wave04MediaStorageAndWorkflowIntegrationTest,Wave05AssessmentsAndGradingIntegrationTest,Wave06QuestionGroupsAndSmartImportIntegrationTest,Wave07SuperAdminCommandCenterIntegrationTest,Wave08FullRegressionAndReleaseGateIntegrationTest,ArchitectureRulesTest,Postgres18CompatibilityTest"
     ```
   - **النتيجة الفعلية:** **`Tests run: 55, Failures: 0, Errors: 0, Skipped: 0 — BUILD SUCCESS (02:29 min)`**
     - `Postgres18CompatibilityTest`: **PASS** (تطبيق `V001..V021` كاملة على PostgreSQL 18.6 فارغ)
     - `Wave01SecurityAndIntegrityIntegrationTest`: **6 / 6 PASS**
     - `Wave02CourseSlugIntegrationTest`: **1 / 1 PASS**
     - `Wave03ModeratorPermissionMatrixIntegrationTest`: **1 / 1 PASS**
     - `Wave04MediaStorageAndWorkflowIntegrationTest`: **1 / 1 PASS**
     - `Wave05AssessmentsAndGradingIntegrationTest`: **5 / 5 PASS**
     - `Wave06QuestionGroupsAndSmartImportIntegrationTest`: **5 / 5 PASS**
     - `Wave07SuperAdminCommandCenterIntegrationTest`: **9 / 9 PASS**
     - `Wave08FullRegressionAndReleaseGateIntegrationTest`: **12 / 12 PASS**
     - `ArchitectureRulesTest`: **9 / 9 PASS** (حماية كاملة لحدود الـ Modular Monolith ومنع تخطي `application/api`)

### 3.2 إثبات التوافق والتزامن والعزل والنسخ الاحتياطي
| البوابة | الفئة الاختبارية المثبِتة | النتيجة الفعلية |
| :--- | :--- | :---: |
| **Tenant Isolation & IDOR Matrix** | `CrossTenantMatrixIntegrationTest` (`119` مسارًا) + `Wave03/04/06/07/08` | **PASS 100%** (صفر تسريب عبر المستأجرين) |
| **Modular Monolith Boundaries** | `ArchitectureRulesTest` (`9` قواعد ArchUnit) | **9 / 9 PASS** |
| **Concurrency & Idempotency** | `ConcurrencyAndIdempotencyIntegrationTest` + `Wave06` + `Wave08 (Journey 11)` | **PASS 100%** |
| **Backup & Encrypted Restore Drill** | `BackupAndRestoreIntegrationTest` (`21` هجرة) + `DisasterRecoveryRpoRtoIntegrationTest` (`37` جدولًا، `RPO/RTO` و`pg_dump`/`pg_restore` مشفّر) | **PASS 100%** (استعادة كاملة بصفر فقد بيانات) |
| **Legacy DB Upgrade + Dirty Backfill** | `Wave08FullRegressionAndReleaseGateIntegrationTest.journey12` (`V001..V016` -> إدخال 3 مفاتيح قديمة معطوبة `QUESTION_BANK_WRITE`/`EXAM_CREATE`/`ENROLLMENT_VIEW` -> ترقية `V017..V021`) | **PASS 100%** (تحويل الـ 3 صفوف إلى `QUESTION_WRITE`/`EXAM_DRAFT`/`STUDENTS_VIEW` وصفر صفوف متبقية غير قياسية) |

---

## 4. أدلة وأوامر الاختبارات الفعلية — Frontend Gates (`frontend/`)

- **الأوامر المنفّذة فعليًا داخل `D:\elsaidi_ya_3am\TalebSaidi\frontend`:**
  ```powershell
  npm run typecheck; npm test; npm run build
  ```
- **النتائج الفعلية:**
  1. **`tsc --noEmit` (TypeScript Strict Typecheck):** **Exit 0 (صفر أخطاء)**
  2. **`vitest run` (Unit + Component + Contract + RBAC + Modal Stress Tests):**
     - **`Test Files: 16 passed (16)`**
     - **`Tests: 86 passed (86)`** (0 failed, 0 skipped)
     - تشمل الملف الجديد `frontend/src/test/wave8-full-regression-and-release-gate.test.tsx`:
       - مطابقة **100%** لكل أكواد `ErrorCode.java` مع `ARABIC_ERROR_MESSAGES`
       - مطابقة حرفية لـ `ExamResultPolicy` و`StaffPermission` بين الباك والفرونت
       - فحص استاتيكي على كامل `frontend/src/**` لخلوه من `mock-cdn.local` أو بيانات الاتصال القديمة أو مفاتيح الصلاحيات الملغاة
       - اختبار إجهاد `Modal` + `Drawer` (كتابة متصلة بلا هروب فوكس، تنقل `Tab`/`Shift+Tab`، `Escape` للنوافذ المتداخلة)
       - مصفوفة الحماية على المسارات المباشرة للأدوار الخمسة + المعاون بصلاحية `VIDEO_UPLOAD` فقط
       - شريط التنبيهات العامة `PublicSystemBannersStrip` + شريط انقطاع الاتصال `SystemNetworkBanner` + شاشات الخطأ التراثية الست
  3. **`vite build` (Production Bundle):** **Exit 0 (`built in 29.51s`)**

---

## 5. إثبات الرحلات الإثنتي عشرة الكاملة من البداية للنهاية (12 E2E User Journeys)

تم تنفيذ جميع الرحلات الـ 12 المطلوبة في `PROMPT_08` آليًا عبر حسابات وأدوار مستقلة في [Wave08FullRegressionAndReleaseGateIntegrationTest.java](file:///D:/elsaidi_ya_3am/TalebSaidi/src/test/java/com/elsaidi/TalebSaidi/quality/Wave08FullRegressionAndReleaseGateIntegrationTest.java) على PostgreSQL 18.6 مع نتائج **`12 / 12 PASS`**:

| # | الرحلة المختبَرة (End-to-End Journey) | التحققات المثبَتة فعليًا | الحالة |
| :-: | :--- | :--- | :---: |
| **1** | Super Admin KPIs وإجراء موثّق دون تجاوز سياسات المستأجرين | `GET /admin/overview` + `GET /admin/health` + `correlationId` + بث إعلان عام `POST /admin/broadcasts` يظهر في `/public/banners` + حظر `TEACHER` على مسارات الأدمن (`403`) | **PASS** |
| **2** | Teacher ينشئ مقررًا عربيًا بلا `slug` + درس فيديو حقيقي + بث `HTTP 206 Range` + نشر مباشر | توليد تلقائي للـ `slug` العربي، رفع `MP4` فعلي، بث جزئي `206 Partial Content`، ربط ومعاينة، ونشر مباشر للمالك | **PASS** |
| **3** | Teacher ينشئ درس قراءة `READING` بنص وملف `PDF` بلا فيديو وينشره ويكمله الطالب | رفع `PDF` عبر `multipart`، نشر `READING` بدون `videoAssetId`، استرداد كود التفعيل، تنزيل `PDF` بتذكرة موقّعة، إكمال الدرس `100%` (`COMPLETED`) | **PASS** |
| **4** | Moderator بصلاحية `VIDEO_UPLOAD` فقط يرفع فيديو ويُحظر (`403`) على إنشاء/نشر الدروس وبنك الأسئلة | رفع `MP4` -> `READY` بنجاح، وحظر `403` خادمي على `/lessons`, `/questions`, `/enrollments` | **PASS** |
| **5** | Moderator بصلاحية `CONTENT_WRITE` يُعدّ مسودة ويرسلها؛ يُمنع من الاعتماد/النشر؛ الأستاذ يعتمد وينشر | `POST /submit` -> `PENDING_REVIEW`، حظر `403` على `/approve` و`/direct-publish` للمعاون، ثم اعتماد ونشر المالك بنجاح | **PASS** |
| **6** | اختبار الصلاحيات المنفردة وسحب/تبديل الصلاحية منتصف الجلسة (`Mid-session Revocation`) | تبديل `QUESTION_WRITE -> STUDENTS_VIEW -> []` بـ `PUT /teacher/staff/{id}/permissions` وانعكاس `403`/`200` فوريًا على نفس JWT دون إعادة تسجيل دخول | **PASS** |
| **7** | إنشاء سؤال فردي + `QuestionGroup` + دفعة ذرية بـ `Idempotency-Key` + امتحان مجدول + واجب حصة | إعادة إرسال نفس `Idempotency-Key` ترجع `idempotentReplay=true` بلا تكرار، وربط مجموعة الأسئلة بواجب الحصة ونشرهما | **PASS** |
| **8** | طالب غير مشترك يُحظر عن المحتوى المدفوع عدا `freePreview` + حظر `IDOR` بين أستاذَين | `200` لـ `freePreview`، و`403` للدرس المدفوع و`/playback` وتذكرة `PDF` وبداية الامتحان؛ و`404` للأستاذ `B` على مقرر/فيديو/مجموعة/تقرير الأستاذ `A` | **PASS** |
| **9** | طالب يحل واجبًا مرتين (`0/10` ثم `10/10`) -> مطابقة الدرجة الرسمية والتقارير دون تكرار | `totalAttempts=2`, `uniqueStudentsCount=1`, `passCount=1`, `failCount=0`, `firstScore=0.0`, `highestScore=10.0`, `officialScore=10.0` | **PASS** |
| **10** | امتحان مجدول بسياسة `AFTER_CLOSE` -> صفر تسريب للإجابات الصحيحة أو الشرح في JSON الخام | `resultsAvailable=false`, `solutionsAvailable=false` وخلو الاستجابة الخام تمامًا من `"correct":true` أو نص الشرح | **PASS** |
| **11** | `Idempotency` عند البدء + حفظ تلقائي رتيب `clientSeq` + تسليم آلي خادمي بعد انتهاء الوقت | تكرار `Idempotency-Key` يعيد نفس `attemptId`؛ تجاهل `clientSeq=1` المتأخر أمام `clientSeq=2`؛ وتشغيل `ExamAutoSubmitScheduler` وتسليم المحاولة بدرجة `10.00` | **PASS** |
| **12** | فشل الرفع والتعافي (`PDF` مزيف `MED-010`, `SVG` مرفوض `400`, صورة `SUPER_ADMIN` مرفوضة `403`) + ترقية Flyway من `V016` مع بيانات معطوبة إلى `V021` | نجاح كل قواعد فحص الملفات + تطبيق `V017..V021` (`5` هجرات) وتنظيف مفاتيح الصلاحيات القديمة إلى القيم القياسية الثلاث | **PASS** |

---

## 6. الفحص الأمني والتشغيلي (Security & Operational Hygiene)

- **الفحص الاستاتيكي الشامل (`src/main/**` و`frontend/src/**`):**
  - **`0`** تكرار لـ `mock-cdn.local`
  - **`0`** تكرار لبيانات التواصل القديمة (`123 456 7890`, `info@saidi-student.com`, `support@talebsaidi.edu.eg`)
  - **`0`** تكرار لمفاتيح الصلاحيات الملغاة (`QUESTION_BANK_WRITE`, `EXAM_CREATE`, `ENROLLMENT_VIEW`) أو قيم `ExamResultPolicy` الملغاة (`AFTER_EXAM_CLOSES`, `MANUAL_RELEASE`)
  - **`0`** مفاتيح خاصة أو أسرار مضمّنة في الشيفرة المصدرية
- **تقييد الوسائط الخاصة:** ملفات الفيديو والملازم وصور الأسئلة مخزّنة خارج `web root` وتُخدم حصريًا عبر تذاكر `HMAC` قصيرة العمر بعد تحقق صلاحية المستأجر والاشتراك.
- **مراقبة حالات الفيديو والنسخ الاحتياطي:** وحدة مراقبة الوسائط (`AdminMediaMonitorController`) مزودة بمزامنة صادقة وإعادة محاولة/إلغاء وتنظيف، واختبارات النسخ الاحتياطي والاستعادة المشفّرة (`BackupAndRestoreIntegrationTest` + `DisasterRecoveryRpoRtoIntegrationTest`) مثبتة بنسبة `100%` على الـ `37` جدولًا والـ `21` هجرة.
- **نقاط الصحة والتتبع (`Health` & `CorrelationId`):** تم التحقق من `/actuator/health`، `/api/v1/admin/health`، وتمرير `X-Correlation-Id` في الاستجابات وسجلات الخطأ.

---

## 7. القيود المعروفة، المخاطر المتبقية، وخطة الرجوع/التقدم (Rollback / Roll-Forward)

### 7.1 القيود المعروفة (خارج نطاق مرشح الإصدار البرمجي — بوابة النشر الإنتاجي)
1. **مزودو الإنتاج الخارجيون:** التشغيل المحلي والاختبارات تعتمد على `LocalVideoProvider` الحقيقي و`ConfigurableQuestionExtractionProvider` المحلي. عند النشر الإنتاجي يجب ضبط متغيرات البيئة لـ `Bunny Stream` (بمفاتيح التوقيع والـ Webhook secret)، مزود `SMS OTP`، مفاتيح `Cloudflare Turnstile`، و`Vision OCR API` إن فُعّلت.
2. **Docker Compose Smoke Test:** الاختبار `DockerComposeSmokeIntegrationTest` يُنفّذ في بيئة CI/Staging التي يتوفر بها Docker daemon (تم تخطيه تلقائيًا لعدم تشغيل Docker محليًا).
3. **بوابة التشغيل الإنتاجي (Production Cutover Gate):** إعداد خادم VPS، عزل الشبكة، `Nginx + TLS`، إعداد النسخ الاحتياطي المجدول خارج الخادم، وتشغيل `Pilot` لـ 72 ساعة تخضع لبوابة Ops مستقلة.

### 7.2 المخاطر المتبقية (Residual Risks)
- **منخفضة (Low):**
  - استهلاك القرص المحلي للوسائط في بيئة التطوير/الـ Staging إذا لم تُفعّل سياسة الاحتفاظ أو الترحيل إلى Bunny/S3 في الإنتاج.
  - الحاجة لمراقبة أزمنة الاستجابة تحت حمل فعلي متزامن لـ `k6` على خادم الـ Staging النهائي قبل فتح التسجيل العام.

### 7.3 خطة الرجوع والتقدم الآمن (Rollback / Roll-Forward Plan)
1. **قبل أي ترقية على Staging/Prod:** تنفيذ نسخة احتياطية مشفّرة كاملة لقاعدة PostgreSQL (`pg_dump -Fc`) والتحقق من بصمتها واختبار استعادتها.
2. **استراتيجية التقدم الآمن (Roll-Forward First — المفضلة):**
   - جميع هجرات الإصلاح (`V017..V021`) متوافقة إضافيًا ولا تحذف بيانات تعليمية أو تدقيقية قائمة؛ تم إثبات ترقيتها من قاعدة `V016` تحتوي بيانات تاريخية معطوبة دون فقد بيانات.
   - في حال اكتشاف عيب وظيفي بعد النشر، يُصدر إصلاح لاحق (`Roll-Forward`) وهجرة جديدة (`V022+`) بدل تعديل الهجرات المطبّقة.
3. **استراتيجية الرجوع الطارئ (Emergency Rollback):**
   - إيقاف حركة الكتابة مؤقتًا عبر وضع الصيانة، استعادة نسخة القاعدة قبل الترقية (`pg_restore`)، وإرجاع حاوية التطبيق إلى الإصدار المستقر السابق (`a50aa6c` أو آخر Tag إنتاجي معتمد).

---

## 8. قرار بوابة Go / No-Go النهائي

| شرط Go / No-Go (`PROMPT_08`) | الحالة |
| :--- | :---: |
| صفر `P0` مفتوح (`0 / 18` مفتوح؛ **`18 / 18 VERIFIED`**) | **PASS** |
| صفر تسريب إجابات أو شروحات غير مصرح به | **PASS** |
| صفر تجاوز `RBAC` أو `Tenant Leakage` مؤكد | **PASS** |
| كل عمليات الفيديو والمرفقات والصور المستخدمة في MVP تعمل فعليًا | **PASS** |
| تدفقات إنشاء/مراجعة/نشر المحتوى والامتحانات والواجبات ناجحة | **PASS** |
| كل التقارير تعرض الدرجات الرسمية بصورة صحيحة ودون تكرار | **PASS** |
| كل بوابات `ArchUnit` / `Flyway` / `Build` / `Regression` ناجحة | **PASS** |
| اختبارات `Backup / Restore` و`DR` موثّقة وناجحة | **PASS** |

> ### القرار النهائي: **`GO — Release Candidate Approved`**
> منصة «طالب صعيدي» اجتازت جميع بوابات التحقق الشامل (Backend + Frontend + 12 E2E Journeys + Security + ArchUnit + Flyway Upgrade + Backup/Restore DR) بنسبة **100%**، وجاهزة للانتقال إلى **بوابة التشغيل والنشر على Staging/Production**.
