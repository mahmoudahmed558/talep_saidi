# BASELINE REPORT — Wave 00 (`PROMPT_00_BASELINE_AND_REPAIR_CONTROL`)

- **تاريخ التثبيت:** `2026-11-27 17:18 (+02:00 Cairo)`
- **مستودع التنفيذ:** `D:\elsaidi_ya_3am\TalebSaidi` (الواجهة الأمامية: `D:\elsaidi_ya_3am\TalebSaidi\frontend`)
- **حزمة خطة الإصلاح الحاكمة:** `D:\elsaidi_ya_3am\TalebSaidi_Repair_Execution_Pack`
- **المرجع البصري المحمي (للقراءة فقط):** `D:\elsaidi_ya_3am\Complete Taleb Saidi LMS Frontend` (لم ولن يُمس)
- **تغييرات كود الإنتاج في هذه الموجة:** **صفر (`0 files`)** — التزامًا صارمًا ببوابة `PROMPT_00`.

---

## 1. حالة Git وشجرة العمل (Git & Working Tree Baseline)

| البند | القيمة المثبتة فعليًا |
| :--- | :--- |
| **الفرع الحالي (`Branch`)** | `main` |
| **آخر Commit (`HEAD`)** | `a50aa6cc25570724aba98db1a1f56ffc2c48defa` |
| **ملفات محلية معدلة غير ملتزم بها (`Protected Local Edits`)** | 1. `run-local.ps1` (`+9/-1` — إضافة علم `-InfraOnly` لتشغيل قاعدة البيانات المعزولة لـ IntelliJ)<br>2. `src/main/resources/application-local.yml` (`+1/-1` — إعداد محلي خاص ببيئة المالك على جهازه) |
| **قرار إدارة الفرع في Wave 00** | التزامًا بقاعدة `PROMPT_00` (*"احمِ أي تعديلات Git محلية؛ لا تعمل checkout/clean/reset أو stash تلقائيًا"*): لم يتم تبديل الفروع أو عمل `stash` حفاظًا على إعدادات تشغيل المالك في `application-local.yml` و`run-local.ps1`. يمكن إنشاء فرع `fix/repair-waves` عبر `git switch -c fix/repair-waves` (الذي يحمل التعديلات المحلية بأمان دون فقدها) عند بدء `Wave 01` بموافقة المالك. |

---

## 2. تثبيت الأدوات والإصدارات الفعلية (Toolchain & Runtime Matrix)

| المكون | الإصدار المعتمد في ملفات البناء / CI / Docker | الإصدار المشغّل محليًا على جهاز التطوير | الملاحظات الهندسية الحاكمة |
| :--- | :--- | :--- | :--- |
| **Java / JDK** | **`Java 21`** (`pom.xml:30` `<java.version>21</java.version>`، `Dockerfile:8,20` `eclipse-temurin:21.0.5_11`، `ci.yml:33`) | `OpenJDK Temurin 25.0.4.1+1 LTS` | **تصحيح تناقض مع التقرير التشخيصي:** الهدف المعتمد للمشروع هو **Java 21** وليس Java 25. المترجم المحلي يعمل على JDK 25 ويخرج bytecode متوافقًا مع Java 21 بنجاح؛ يُمنع رفع `pom.xml` إلى 25 حتى لا ينكسر Docker وCI. |
| **Spring Boot** | **`4.1.2`** (`pom.xml:8`) | `4.1.2` (على المنفذ `:8080` محليًا) | `open-in-view: false`, `ddl-auto: validate`, `virtual-threads: true`. |
| **PostgreSQL** | **`PostgreSQL 18`** (`UUIDv7` الأصلي `DEFAULT uuidv7()`) | `PostgreSQL 18.6 on x86_64-windows` (منفذ محلي `:5433`) | قاعدة التطوير المحلية نشطة وتحتوي على 16 هجرة مطبقة بنجاح. |
| **Flyway** | `flyway-database-postgresql` (مدمج مع Boot 4.1.2) | مطبق فعليًا من `V001` حتى `V016` (`16/16 success=t`) | `clean-disabled: true`, `validate-on-migrate: true`. أول رقم متاح للهجرات القادمة هو **`V017`**. |
| **Redis** | `redis:7-alpine` (اختياري محليًا بفضل `Fail-Open`) | غير مشغّل محليًا (`DEGRADED / Fail-Open active`) | يعمل النظام محليًا بكفاءة عبر PostgreSQL fallback؛ اختبارات التكامل تستخدم `RedisTestServer` / Testcontainers. |
| **Node.js / npm** | `Node 22` (`ci.yml:67`) | `Node v22.14.0` / `npm 11.6.1` | متطابق مع خط أنابيب CI. |
| **Frontend Stack** | `React 19.0.0` + `TypeScript 5.7.3` + `Vite 6.2.0` + `Tailwind CSS 4.0.9` + `Vitest 3.0.7` | يعمل حيًا على `:5173` | تقسيم حزم كسول `React.lazy` مفعل في `App.tsx`. |
| **Video Provider** | `app.video.provider: ${VIDEO_PROVIDER:mock}` (`application.yml:136`) | `mock` | المزود المحلي الحالي يولّد روابط وهمية `mock-video.local` و`mock-cdn.local` (مثبت للإصلاح في `Wave 04`). |

---

## 3. نتائج اختبارات خط الأساس الفعلية (Executed Baseline Gates)

### 3.1 اختبارات الباك إند والمعمارية (`Backend & ArchUnit`)
- **الأمر المنفّذ:**
  ```powershell
  .\mvnw.cmd -B test "-Dtest=ArchitectureRulesTest,AutoGradingAndResultDisclosureDomainTest,ScoreCalculationPolicyTest,ContentPublishingStateMachineTest"
  ```
- **النتيجة الفعلية:** **`BUILD SUCCESS` — `Tests run: 96, Failures: 0, Errors: 0, Skipped: 0`** (الزمن: `25.98s`):
  - `ArchitectureRulesTest`: **8 / 8 PASS**
  - `AutoGradingAndResultDisclosureDomainTest`: **30 / 30 PASS** (`5` سياسات إفصاح + `25` تصحيح آلي)
  - `ContentPublishingStateMachineTest`: **45 / 45 PASS**
  - `ScoreCalculationPolicyTest`: **13 / 13 PASS**

### 3.2 اختبارات الواجهة الأمامية والبناء الإنتاجي (`Frontend Typecheck, Vitest & Build`)
- **الأوامر المنفّذة داخل `TalebSaidi/frontend`:**
  ```powershell
  npm run typecheck
  npm test
  npm run build
  ```
- **النتيجة الفعلية:** **`Exit Code 0` بالكامل**:
  - `tsc --noEmit`: **`0 errors`**
  - `vitest run`: **`8 passed test files (38 / 38 tests PASS)`** (`design-system-and-errors`, `wave2-auth-and-public`, `wave3-learning-and-notifications`, `wave4-exams-and-grading`, `wave5-teacher-and-moderator`, `wave6-admin-support-pwa`, `wave9-legal-and-release`, إلخ).
  - `vite build`: **`built in 8.24s`** (`dist/index.html` + الحزم المقسمة).

---

## 4. جرد قاعدة البيانات المحلية الحية والنسخة الاحتياطية (`Live DB Inventory & Backup`)

تم الفحص المباشر على `PostgreSQL 18.6` (`127.0.0.1:5433/taleb_saidi`) بدون تعديل أي صف:

1. **جدول `flyway_schema_history`**:
   - مطبّق بالكامل من `001` (`identity`) حتى `016` (`platform settings and lookups`) — إجمالي **16 صفًا** جميعها `success = true`.
2. **جدول `staff_permissions` (إثبات عملي للمشكلة `#7b` و`#9`)**:
   - القيم الموجودة فعليًا في القاعدة الآن (13 صفًا موزعة على معاونَين):
     - قيم قانونية مطابقة لـ `StaffPermission`: `CONTENT_WRITE (2)`, `VIDEO_UPLOAD (2)`, `ESSAY_GRADE (2)`, `REPORTS_VIEW (2)`, `QUESTION_WRITE (1)`, `EXAM_DRAFT (1)`, `STUDENTS_VIEW (1)`.
     - **قيم تالفة غير معرّفة في `StaffPermission` (أدخلها `LocalDemoDataSeeder`):** `ENROLLMENT_VIEW (1)`, `EXAM_CREATE (1)`, `QUESTION_BANK_WRITE (1)`.
   - **ملاحظة حاسمة لـ `Wave 01`:** نظرًا لأن المفتاح الأساسي هو `PRIMARY KEY (staff_id, permission)`، يجب أن تحذف هجرة `V017` أولًا أي صف قديم تالف إذا كان نفس الـ `staff_id` يملك بالفعل المسمى الصحيح المقابل، ثم تجري `UPDATE`، ثم تضيف `CONSTRAINT ck_staff_permissions_valid CHECK (...)`.
3. **جدول `video_assets` (إثبات عملي للمشكلة `#5B`)**:
   - `READY | mock`: **8 صفوف** (من البذر التجريبي).
   - `UPLOADING | mock`: **3 صفوف يتيمة/عالقة** نتجت عن محاولات المالك اليدوية لإصدار تذاكر رفع فيديو دون وجود آلية نقل ملفات فعلية.
4. **النسخة الاحتياطية الإلزامية قبل أي هجرة (`Pre-Repair Backup`)**:
   - تم أخذ نسخة احتياطية كاملة بصيغة PostgreSQL Custom Format والتحقق من وجودها وحجمها:
   - المسار: `D:\elsaidi_ya_3am\TalebSaidi\.local-dev\backups\pre-repair-baseline-20261127.dump` (**`140,028 bytes`**).

---

## 5. الفروقات والتدقيقات المكتشفة بين التقرير التشخيصي والكود الفعلي (Verified Discrepancies)

تطبيقًا للمخرج الإلزامي رقم 3 في `PROMPT_00`، تم تدقيق كل اسم Enum وDTO وجدول ومقارنته بالتقرير الأصلي:

| # | ما ورد في التقرير الأصلي | الحقيقة المثبتة من الكود والـ DB في المستودع | الأثر على خطة الإصلاح |
| :-: | :--- | :--- | :--- |
| 1 | ذكر التقرير أن المشروع `Java 25` | `pom.xml:30`، `Dockerfile:8`، و`ci.yml:33` تعتمد **`Java 21`** رسميًا (فقط جهاز المطور المحلي مثبت عليه JDK 25) | الالتزام التام بمزايا وتوافقية **Java 21** وعدم تغيير `<java.version>21</java.version>`. |
| 2 | ذكر التقرير `12 موديولًا شاملة common` | يوجد فعليًا **12 موديول أعمال + `common` = 13 حزمة عليا** (الموديول الثاني عشر هو **`review`** المستقل لصندوق المراجعة `REV-001..003` بجانب الـ 11 الأخرى) | احترام حدود موديول `review` في `ArchitectureRulesTest.java:35-48`. |
| 3 | اقترح التقرير إضافة `avatar_key` في كلٍ من `users` و`teacher_profiles` | `TeacherSpaceService` يجلب بيانات حساب الأستاذ من `UserLifecycleService` (`users`) بالفعل | اعتماد **`users.avatar_key` كمصدر حقيقة موحد (`Single Source of Truth`)** لكل الأدوار المسموحة وتمريره عبر `UserSummaryView` دون تكرار العمود في `teacher_profiles` (مطابق لتوجيه `MASTER_REPAIR_PLAN.md` §4.5). |
| 4 | حالات الفيديو المقترحة (`CREATED / UPLOADED / CANCELED`) | `VideoProcessingStatus.java` يحتوي على `UPLOADING, PROCESSING, READY, FAILED, ARCHIVED`، بينما قيد القاعدة `ck_video_status` في `V002:64` يسمح فقط بـ `('UPLOADING','PROCESSING','READY','FAILED')`! | في `Wave 04`: يجب مزامنة قيد قاعدة البيانات `ck_video_status` بهجرة Flyway قبل استخدام `ARCHIVED` أو أي حالة إضافية مثل `UPLOADED / CANCELED`. |
| 5 | عدد أكواد الأخطاء في `ErrorCode.java` مقابل `http.ts` | `ErrorCode.java` يضم **89 ثابت Enum** تمثل **85 كود نصي فريد** (لأن `ADM-002` مشترك بين 3 ثوابت `SETTING_NOT_FOUND`, `LOOKUP_NOT_FOUND`, `LOOKUP_CODE_ALREADY_EXISTS`)، بينما `http.ts` يترجم **42 كودًا** فقط | في `Wave 02`: تغطية الـ **85 كود نصي الفريدة** بالكامل في `http.ts` + اختبار عقد آلي يقرأ `ErrorCode.java` ويمنع أي فجوة مستقبلية. |

---

## 6. تقسيم الموجات المعتمد وترتيب التنفيذ المقترح (Segmented 9-Wave Execution Roadmap)

وفق `README_FIRST.md` و`MASTER_REPAIR_PLAN.md`، ينقسم العمل إلى **9 موجات متسلسلة ومستقلة** (تُنفذ موجة واحدة أو موجتان صغيرتان فقط في كل خطوة بعد مراجعة المالك):

| الموجة | ملف البرومبت الحاكم | التصنيف والأولوية | البنود المغطاة (`Issue IDs`) | الاعتماديات | الحالة |
| :---: | :--- | :---: | :--- | :--- | :---: |
| **Wave 00** | `PROMPT_00_BASELINE_AND_REPAIR_CONTROL.md` | تثبيت خط الأساس والتحكم | جرد شامل + فحص البيئة + نسخ احتياطي + خرائط التتبع | — | **مكتملة الآن (`DONE`)** |
| **Wave 01** | `PROMPT_01_CRITICAL_SECURITY_AND_DATA_INTEGRITY.md` | **Security & Data Integrity (P0)** | `#10` (سد تسريب الإجابات والـ Attempt integrity)، `#9` (إصلاح عقد `/teacher/scope` وعزل المستأجر)، `#7b` (هجرة `V017` لإصلاح `staff_permissions` وخطأ 500 وتطبيع الهاتف)، وتقارير عدم تكرار الطالب المبدئية | Wave 00 | جاهزة للبدء (`NEXT`) |
| **Wave 02** | `PROMPT_02_CORE_BLOCKERS_AND_GLOBAL_UI_BUGS.md` | **Core Workflow & Global UI (P0)** | `#5A` (`slug` الاختياري في إنشاء المقرر)، `#11.5` (تغطية كل `ErrorCode` و`fieldErrors` بالعربية)، `#3` (إصلاح هروب الفوكس في كل الـ 26 `Modal` والـ `Drawer`)، `#7a-part1` (توحيد `ExamResultPolicy` Enum)، `#2` (بيانات الفوتر والواتساب) | Wave 01 | معلقة بانتظار Wave 01 |
| **Wave 03** | `PROMPT_03_MODERATOR_COMPLETE_EXPERIENCE.md` | **Moderator RBAC & Routes (P0/P1)** | `#9` + `#11.6` (استكمال المسارات السبعة لديوان المعاون: `videos`, `paths`, `questions`, `exams`, `students`, `reports` + تحديث الصلاحيات الحي + مصفوفة اختبار الـ 7 صلاحيات منفردة ومجتمعة) | Wave 01, 02 | معلقة |
| **Wave 04** | `PROMPT_04_MEDIA_UPLOAD_STORAGE_AND_IMAGES.md` | **Media, PDF, Reading & Images (P0/P1)** | `#5B` + `#11.1` (رفع وبث الفيديو المحلي الحقيقي `HTTP Range` + Bunny TUS + مكتبة الفيديو + PDF upload)، `#8` + `#11.7` (`Avatar` للأربعة المسموحين ومنع السوبر أدمن + `Thumbnails` + `resolveMediaUrl`)، `#11.3` (دروس القراءة بلا فيديو)، `#11.2` (النشر المباشر للأستاذ المالك) | Wave 01–03 | معلقة |
| **Wave 05** | `PROMPT_05_ASSESSMENTS_EXAMS_HOMEWORK_AND_GRADING.md` | **Assessments Wizard & Grading (P0/P1)** | `#7a` + `#10` + `#11.4` (معالج الـ 3 خطوات للامتحان والواجب + البحث والاختيار المتعدد + سياسات الدرجة الرسمية `FIRST/HIGHEST/LATEST` + ربط الواجب من بطاقة الحصة + تعديل المسودات وتوحيد التقارير) | Wave 01, 02, 04 | معلقة |
| **Wave 06** | `PROMPT_06_QUESTION_GROUPS_AND_AI_IMPORT.md` | **Product Extension (P1/P2)** | `#6` (جدول `question_groups` + `QuestionExtractionProvider` بالذكاء الاصطناعي والبديل النصي + شاشة المراجعة `Staging` للسؤال المفرد والمجموعة بدون اختراع مفتاح إجابة + الحفظ الذري) | Wave 05 | معلقة |
| **Wave 07** | `PROMPT_07_SUPER_ADMIN_COMMAND_CENTER.md` | **Admin Governance Expansion (P1/P2)** | `#1` + `#11.4` (مؤشرات الأعمال التنفيذية + إدارة المستخدمين وموظفي باب العون وحماية آخر Super Admin + رقابة الكورسات الطارئة + مراقبة الأكواد والاشتراكات + الإذاعة العامة + مراقبة الوسائط وتصدير سجل التدقيق المقنّع) | Wave 01–05 | معلقة |
| **Wave 08** | `PROMPT_08_FULL_REGRESSION_AND_RELEASE_GATE.md` | **Final Verification & Release Gate** | فحص الانحدار الشامل على كل البوابات والرحلات الـ 12 من البداية للنهاية وإصدار `FINAL_REPAIR_VERIFICATION_REPORT.md` (`Go/No-Go`) | Wave 01–07 | معلقة |
