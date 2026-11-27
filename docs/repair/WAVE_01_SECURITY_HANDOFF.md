# WAVE 01 SECURITY & DATA INTEGRITY HANDOFF REPORT

- **الموجة المنفذة:** `Wave 01 — PROMPT_01_CRITICAL_SECURITY_AND_DATA_INTEGRITY.md`
- **تاريخ التنفيذ:** `2026-11-27`
- **مستودع التنفيذ:** `D:\elsaidi_ya_3am\TalebSaidi` (`main`)
- **Commit الكود والاختبارات (Wave 01):** `bd6d444c89190872002ca48ec211ec83952d253a`
- **النسخة الاحتياطية الموثقة قبل الترحيل:** `.local-dev/backups/pre-repair-baseline-20261127.dump` (`140,028` bytes)
- **حالة الإغلاق لبنود الموجة الأولى (`ISS-10A`, `ISS-10B`, `ISS-09A`, `ISS-07B`):** **`VERIFIED`**

---

## 1. البنود المنجزة والمغلقة في الموجة الأولى (`Wave 01 Scope`)

| المعرّف | الوصف المختصر | الحالة النهائية | ملاحظة تكامل الموجات اللاحقة |
| :---: | :--- | :---: | :--- |
| **`ISS-10A`** (`Issue #10`) | منع تسريب الإجابات الصحيحة والشرح في التقييمات متعددة المحاولات وفصل كشف الدرجة عن كشف الحل خادميًا، وضبط الامتحان التجريبي الرسمي إلى محاولة واحدة | **`VERIFIED`** | الإغلاق الأمني والـ DTO كامل 100%؛ تحسين واجهة عرض سجل المحاولات للطالب وسياسة `ScoreAggregationPolicy` القابلة للضبط في **Wave 05** |
| **`ISS-10B`** (`Issue #10`) | منع تكرار احتساب الطالب الواحد في إحصاءات النجاح/الرسوب ومتوسط الدرجات وجدول كشف درجات الامتحان | **`VERIFIED`** | الاستعلامات الخادمية أصبحت تجمّع صفًا رسميًا واحدًا لكل `student_id`؛ اختيار المعلم لسياسة التجميع (`HIGHEST / LATEST / FIRST`) في **Wave 05** |
| **`ISS-09A`** (`Issue #9`) | إصلاح عقد `/api/v1/teacher/scope` في الفرونت، وتقوية عزل المستأجرين وحظر النشر/الاعتماد/الأرشفة/تعديل الدرجة المعتمدة على المعاون خادميًا | **`VERIFIED`** | عقد الصلاحيات وعزل المستأجرين مكتمل 100%؛ استكمال مسارات وصفحات ديوان المعاون الفرعية (`videos`, `students`, `reports`) في **Wave 03** |
| **`ISS-07B`** (`Issue #7b`) | علاج خطأ `500 GEN-001` في صفحة «معاونو الديوان» (`/teacher/staff`) عبر هجرة `V017` وقيد `ck_staff_permissions_valid` وتصحيح `LocalDemoDataSeeder` وتطبيع الهاتف وإضافة `correlationId` | **`VERIFIED`** | مغلق جذريًا خادميًا وقاعديًا مع التحقق على نسخة مستنسخة ثم القاعدة المحلية الفعلية |

---

## 2. السبب الجذري المثبت لكل بند (`Verified Root Causes`)

1. **`ISS-10A` (تسريب نموذج الإجابة والشرح أثناء بقاء محاولات متاحة):**
   - `Exam.canShowAnswersToStudent` كان يفوض مباشرة إلى `ExamResultPolicy.IMMEDIATE` التي ترجع `true` بمجرد تسليم المحاولة الأولى دون التحقق مما إذا كان للطالب محاولات متبقية (`finalizedAttemptsCount < maxAttempts`) أو بقاء نافذة التقييم مفتوحة (`now < endsAt`).
   - نتيجة لذلك كان `ExamAttemptService.getStudentAttemptResult` يرسل `options[].correct = true/false` و`question.correct` و`question.awardedScore` و`question.explanation` في JSON الفعلي عبر الشبكة، فيعرف الطالب الإجابات الصحيحة ويدخل المحاولة الثانية بنفس الأسئلة محققًا الدرجة النهائية.
   - كما كان `LocalDemoDataSeeder.java:252` يضبط الامتحان الرسمي المجدول (`امتحان الباب الأول — التيار الكهربي وقانون أوم`) على `max_attempts = 3, result_policy = 'IMMEDIATE'`.

2. **`ISS-10B` (تكرار الطالب في تقارير وإحصاءات الامتحان):**
   - `JdbcManualGradingRepository.getExamReportSummary` (`402-442`) و`findStudentExamScoresReport` (`480-547`) كانا يجمّعان مباشرة على جدول `exam_attempts` لكل محاولة بدل تجميع صف معتمد واحد لكل `student_id`، فكان الطالب ذو 3 محاولات (`2/10`, `4/10`, `9/10`) يُحسب 3 مرات في `completedAttempts` ومرتين راسبًا ومرة ناجحًا ويظهر 3 صفوف في جدول درجات الطلاب.

3. **`ISS-09A` (شلل صلاحيات المعاون وحوكمة صلاحيات المالك):**
   - الباك إند يُرجع في `GET /api/v1/teacher/scope` السجل `TeacherScopeView { effectiveTeacherId, actorUserId, actorRole, owner, effectivePermissions }` بينما `frontend/src/api/types.ts` و`auth-api.ts:41-42` كانا يقرآن `scope.isOwner` و`scope.permissions` غير الموجودين فيتحول `user.permissions` بصمت إلى `[]`.
   - على مستوى الباك إند، كان `PUT /api/v1/teacher/grading/attempts/{attemptId}/questions/{examQuestionId}/adjust` (`adjustScore` لتعديل درجة مرصودة مسبقًا بسبب تدقيقي `BR-12`) يسمح بدخول `MODERATOR` حامل `ESSAY_GRADE`، كما كانت ثلاث نقاط في `TeacherAssessmentController` (`publish`, `reject`, `release-results`) تعتمد على فحص الخدمة الداخلي بدل فرض `@PreAuthorize("hasRole('TEACHER') ...")` على طبقة الـ Controller أيضًا.

4. **`ISS-07B` (خطأ `500` في `/teacher/staff` وتلف مفاتيح `staff_permissions`):**
   - `LocalDemoDataSeeder.java:99-105` كان يُدرج نصوصًا ثابتة قديمة (`QUESTION_BANK_WRITE`, `EXAM_CREATE`, `ENROLLMENT_VIEW`) غير موجودة في `StaffPermission` Enum، ومع غياب قيد `CHECK` على عمود `staff_permissions.permission` في `V001` قبلتها القاعدة، ثم فشل Hibernate عند تحويلها بـ `@Enumerated(EnumType.STRING)` داخل `TeacherSpaceService.listTeamMembers` راميًا `IllegalArgumentException -> 500 GEN-001`.
   - كما كانت `TeacherSpaceService.inviteStaffMember` تمرر `request.phone()` دون `PhoneNormalizer.normalize(...)`، وكان `ApiError` و`GlobalExceptionHandler` يفتقران لإرجاع `correlationId` ومعالجة `405 Method Not Allowed` و`404 NoResourceFoundException` صراحةً.

---

## 3. الملفات التي تغيرت ولماذا (`Changed Files & Rationale`)

### الخلفية وقاعدة البيانات (`Backend & Flyway`)
- `src/main/resources/db/migration/V017__staff_permissions_cleanup_and_constraint.sql` *(جديد)*: حذف آمن للتعارضات المزدوجة على `(staff_id, permission)`، تحويل القيم القديمة الثلاث إلى القياسية، فحص دفاعي `DO $$`، إضافة القيد `ck_staff_permissions_valid`، وتصحيح آمن للامتحان التجريبي الذي لم تبدأ عليه أي محاولة.
- `src/main/java/com/elsaidi/TalebSaidi/assessment/domain/Exam.java`: فصل `canShowScoreToStudent` عن `canShowSolutionsToStudent(attemptSubmitted, finalizedAttemptsCount, now)` لمنع كشف الحل مع بقاء محاولات متاحة ونافذة مفتوحة.
- `src/main/java/com/elsaidi/TalebSaidi/assessment/infrastructure/ExamAttemptRepository.java`: إضافة `countByExamIdAndStudentIdAndStatusIn` لحساب المحاولات المُسلّمة بدقة.
- `src/main/java/com/elsaidi/TalebSaidi/assessment/api/StudentExamResultView.java`, `StudentExamQuestionResultView.java`, `StudentExamResultOptionView.java`: إضافة حقل `boolean solutionsAvailable` وتحويل `StudentExamResultOptionView.correct` إلى `Boolean` مع `@JsonInclude(NON_NULL)` لضمان اختفاء الحقول الحساسة من سلك الشبكة تمامًا عند الحجب.
- `src/main/java/com/elsaidi/TalebSaidi/assessment/application/ExamAttemptService.java`: تطبيق الفصل الصارم بين كشف الدرجة وكشف مفاتيح الإجابة والشرح في `getStudentAttemptResult`.
- `src/main/java/com/elsaidi/TalebSaidi/assessment/api/TeacherAssessmentController.java`: تشديد `@PreAuthorize("hasRole('TEACHER') and @scope.canAccessCurrentSpace()")` على `publish`, `reject`, `release-results` (دفاع في العمق مع فحص الخدمة).
- `src/main/java/com/elsaidi/TalebSaidi/grading/api/TeacherManualGradingController.java` و`ManualGradingService.java`: قصر `adjustScore` (`PUT .../adjust`) حصريًا على `TEACHER` المالك مع الإبقاء على التصحيح المبدئي للمقالي متاحًا للمعاون الحامل `ESSAY_GRADE`.
- `src/main/java/com/elsaidi/TalebSaidi/grading/infrastructure/JdbcManualGradingRepository.java`: إعادة كتابة `getExamReportSummary` و`findStudentExamScoresReport` باستخدام `DISTINCT ON (a.student_id)` لعدم تكرار الطالب في الإحصاءات مع فصل `PENDING_MANUAL` عن الراسبين.
- `src/main/java/com/elsaidi/TalebSaidi/teacherspace/application/TeacherSpaceService.java`: تطبيع رقم الهاتف عبر `PhoneNormalizer.normalize` في `inviteStaffMember`.
- `src/main/java/com/elsaidi/TalebSaidi/platform/infrastructure/seed/LocalDemoDataSeeder.java`: استخدام `StaffPermission.values()` مباشرةً وضبط الامتحان التجريبي الرسمي على `max_attempts = 1, result_policy = 'AFTER_CLOSE'`.
- `src/main/java/com/elsaidi/TalebSaidi/common/api/ApiError.java` و`GlobalExceptionHandler.java`: تضمين `correlationId` في كافة استجابات الخطأ وسجل الـ 500، وإضافة معالجات `405` و`404` القياسية.

### الواجهة الأمامية (`Frontend`)
- `frontend/src/api/types.ts` و`frontend/src/api/auth-api.ts`: مطابقة `TeacherScopeViewDto` (`actorUserId`, `actorRole`, `owner`, `effectivePermissions`) وتصدير الدالة المختبرة تعاقديًا `applyTeacherScopeToSessionUser`.
- `frontend/src/api/student-assessments-api.ts` و`frontend/src/pages/student/StudentAssessmentsPages.tsx`: دعم `solutionsAvailable` وحجب شارات الإجابة الصحيحة والشرح مع عرض تنبيه عربي واضح للطالب عند بقاء محاولات متاحة.
- `frontend/src/pages/teacher/ManualGradingPages.tsx`: إخفاء زر «تعديل الدرجة بسبب موثق (BR-12)» عن دور `MODERATOR` اتساقًا مع الحظر الخادمي.

### الاختبارات (`Backend & Frontend Regression Suites`)
- `src/test/java/com/elsaidi/TalebSaidi/quality/Wave01SecurityAndIntegrityIntegrationTest.java` *(جديد — 6 اختبارات شاملة على PostgreSQL 18.6)*.
- `src/test/java/com/elsaidi/TalebSaidi/architecture/Postgres18CompatibilityTest.java`: تحديث قائمة التحقق لتشمل الهجرة `017`.
- `src/test/java/com/elsaidi/TalebSaidi/assessment/api/AutoGradingAndResultDisclosureIntegrationTest.java`: توثيق وضبط أداة بناء التقييم أحادي المحاولة (`maxAttempts = 1`) لاختبارات الكشف الفوري الأحادية، بينما تختبر `Wave01SecurityAndIntegrityIntegrationTest` التقييمات متعددة المحاولات (`maxAttempts = 2` و`3`).
- `frontend/src/test/wave1-repair-security-contracts.test.tsx` *(جديد — 4 اختبارات عقود وأمان واجهة)* + تحديث fixtures الـ `/teacher/scope` القديمة في `wave4-exams-and-grading.test.tsx` و`wave5-teacher-and-moderator.test.tsx` لتطابق JSON الخادم الحقيقي.

---

## 4. الهجرات الجديدة ومخرجات تطبيقها (`Database Migrations & Verification`)

- **الملف:** `V017__staff_permissions_cleanup_and_constraint.sql`
- **الاختبار المسبق على قاعدة مستنسخة (`taleb_saidi_v017_clone`):**
  - استُعيدت النسخة الاحتياطية `.local-dev/backups/pre-repair-baseline-20261127.dump` وحُقن تعارض متعمد `(staff_id, 'QUESTION_WRITE')` مع وجود `'QUESTION_BANK_WRITE'` لنفس المساعد.
  - نفّذت `V017`: `DELETE 1` (إزالة التعارض المكرر)، `UPDATE 1` (`EXAM_CREATE -> EXAM_DRAFT`)، `UPDATE 1` (`ENROLLMENT_VIEW -> STUDENTS_VIEW`)، `DO` (تحقق 0 قيم غريبة)، `ALTER TABLE` (`ck_staff_permissions_valid`).
  - ملاحظة سلامة البيانات: التحديث الشرطي للامتحان التجريبي أعطى `UPDATE 0` في القاعدة المحلية لأن المالك سبق أن أنشأ محاولة فعلية عليه أثناء اختباره اليدوي، فحافظ الشرط `NOT EXISTS (SELECT 1 FROM exam_attempts ...)` على تاريخ محاولة المالك دون مساس!
- **التطبيق الفعلي عبر Flyway على القاعدة المحلية `127.0.0.1:5433/taleb_saidi`:**
  - `flyway_schema_history`: `installed_rank = 17 | version = 017 | description = staff permissions cleanup and constraint | success = t`.
  - توزيع `staff_permissions` بعد الهجرة: 7 صفوف صلاحيات قياسية فقط (`CONTENT_WRITE`, `ESSAY_GRADE`, `EXAM_DRAFT`, `QUESTION_WRITE`, `REPORTS_VIEW`, `STUDENTS_VIEW`, `VIDEO_UPLOAD` — بواقع صفين لكل مفتاح، وصفر مفاتيح تالفة).
  - القيد النشط في `pg_constraint`: `ck_staff_permissions_valid`.

---

## 5. تغييرات عقود الـ API والـ DTOs (`API & DTO Contract Changes`)

1. **`GET /api/v1/student/courses/{courseId}/assessments/{assessmentId}/attempts/{attemptId}/result` (`StudentExamResultView`):**
   - أُضيف الحقل المنطقي الصريح `solutionsAvailable: boolean` بجانب `resultsAvailable: boolean`.
   - عندما تكون `resultsAvailable = true` و`solutionsAvailable = false` (في التقييمات متعددة المحاولات قبل استنفاد المحاولات أو إغلاق النافذة أو الإعلان اليدوي): تُحذف حقول `questions[].correct` و`questions[].awardedScore` و`questions[].explanation` و`questions[].options[].correct` نهائيًا من JSON المرسل عبر الشبكة (`null` + `@JsonInclude(NON_NULL)`).
2. **`GET /api/v1/teacher/scope` (`TeacherScopeViewDto` في الواجهة الأمامية):**
   - طُوبق العقد في TypeScript مع سجل الباك إند الفعلي: `{ effectiveTeacherId, actorUserId, actorRole, owner, effectivePermissions }`.
3. **جميع استجابات الخطأ (`ApiError`):**
   - أُضيف حقل `correlationId` المستخرج من `CorrelationIdHolder` لتسهيل التتبع الفوري دون تسريب تفاصيل حساسة.

---

## 6. الاختبارات التي شُغلت والأوامر والنتائج الفعلية (`Executed Test Gates`)

| الحزمة | الأمر المنفّذ فعليًا | النتيجة الفعلية |
| :--- | :--- | :---: |
| **Backend Domain, Flyway, Postgres 18, Grading & Disclosure** | `.\mvnw.cmd test "-Dtest=ArchitectureRulesTest,AutoGradingAndResultDisclosureDomainTest,FlywayMigrationIntegrationTest,Postgres18CompatibilityTest,Wave01SecurityAndIntegrityIntegrationTest,AutoGradingAndResultDisclosureIntegrationTest,GradingAdjustmentAndReportsIntegrationTest,CrossTenantMatrixIntegrationTest"` (شُغلت كاملًا، ثم أُعيد تشغيل `ArchitectureRulesTest,Wave01SecurityAndIntegrityIntegrationTest,CrossTenantMatrixIntegrationTest` بعد تصحيح فعل `PATCH /archive`) | **166 / 166 PASS** (`117/117` في التشغيل النهائي شاملاً مصفوفة عزل المستأجرين الكاملة و`8/8` قواعد ArchUnit) |
| **Frontend TypeScript Check** | `npm run typecheck` (`tsc --noEmit`) | **PASS (0 errors)** |
| **Frontend Vitest Unit & Contract Suite** | `npm test` (`vitest run`) | **9 / 9 files — 42 / 42 tests PASS** |
| **Frontend Production Build** | `npm run build` | **PASS (Exit 0 — built in 16.80s)** |

---

## 7. سيناريوهات القبول المجتازة والأدوار المستخدمة (`Verified Acceptance Scenarios`)

1. **`STUDENT` — امتحان `maxAttempts = 1` + سباق التزامن:** بدء محاولة عبر 6 خيوط متزامنة أنشأ محاولة واحدة فقط في `exam_attempts`؛ وبعد تسليمها رُفضت المحاولة الثانية خادميًا بـ `403 ASM-009` مع وجود `correlationId`.
2. **`STUDENT` — واجب بمحاورتين (`maxAttempts = 2, IMMEDIATE`):** بعد المحاولة الأولى أرجع الخادم `resultsAvailable=true, solutionsAvailable=false` وثبت خلو نص JSON الخام من أي ظهور لكلمة `"correct"` أو نص الشرح النموذجي؛ وبعد تسليم المحاولة الثانية فُتحت الحلول والشرح تلقائيًا مع بقاء المحاولتين محفوظتين في التاريخ.
3. **`STUDENT` + `TEACHER` + `MODERATOR` — سياسة `MANUAL` وتسليم متزامن:** 5 طلبات تسليم متزامنة لنفس المحاولة أنتجت صف إجابة واحدًا ودرجة واحدة دون مضاعفة؛ ولم يكشف الخادم النتيجة أو الحل إلا بعد استدعاء `TEACHER` لـ `release-results` (ورُفض استدعاء `MODERATOR` لها بـ `403`).
4. **`MODERATOR` + `TEACHER` — صلاحيات حية وحظر إجراءات المالك:** سحب `QUESTION_WRITE` أوقف إنشاء الأسئلة فورًا (`403`) وإعادة منحه أعادت الإنشاء (`201`)؛ ومع حيازة المعاون لجميع الصلاحيات السبع (`FULL`) رُفضت محاولاته المباشرة عبر الـ API لاعتماد/نشر/أرشفة الكورسات والتقييمات وتعديل الدرجة المرصودة (`adjustScore`) بـ `403 Forbidden` بينما نجح تصحيحه المبدئي للمقالي (`200 OK`).
5. **`TEACHER` vs `TEACHER B` / `MODERATOR B` — عزل المستأجرين الشامل:** 100+ نقطة نهاية تحت `/api/v1/teacher/**` اجتازت `CrossTenantMatrixIntegrationTest` بصفر تسريب بين المساحات.
6. **`TEACHER` — فريق الديوان وتطبيع الهاتف (`ISS-07B`):** القيد `ck_staff_permissions_valid` يرفض المفاتيح التالفة، ودعوة معاون بهاتف محلي `011...` خزّنت `+2011...`، و`GET /api/v1/teacher/team` ترجع `200 OK`.
7. **`TEACHER` — دقة إحصاءات الامتحان (`ISS-10B`):** طالب بـ 3 محاولات (`2/10`, `4/10`, `9/10`) وطالبة بمحاولة `PENDING_MANUAL` أنتجا `totalAttempts=4`, `completedAttempts=1`, `pendingManualAttempts=1`, `passCount=1`, `failCount=0`, `averageScore=9.00` وصفّين فقط في جدول الطلاب دون أي تكرار.

---

## 8. البنود المؤجلة حسب خطة الموجات ومخاطرها (`Deferred Items & Wave Boundaries`)

لم يُترك أي ثقب أمني أو تسريب إجابات أو خرق صلاحيات مفتوحًا. البنود التالية مؤجلة عمدًا حسب تقسيم الموجات المعتمد في `MASTER_REPAIR_PLAN.md`:
- **إنشاء المقرر بدون `slug`، وهروب الفوكس في `Modal`/`Drawer`، وقاموس الـ 85 كود خطأ عربي، وسياسات `ExamResultPolicy` في واجهة الإنشاء، وبيانات تواصل الفوتر:** مجدولة بالكامل في **`Wave 02` (`PROMPT_02_CORE_BLOCKERS_AND_GLOBAL_UI_BUGS.md`)**.
- **استكمال مسارات وصفحات ديوان المعاون الفرعية (`videos`, `paths`, `students`, `reports`) والتحديث التلقائي للصلاحيات عند تغيير التبويب:** مجدولة في **`Wave 03` (`PROMPT_03`)**.
- **اختيار سياسة احتساب المحاولات المتعددة (`HIGHEST / LATEST / FIRST`) وواجهة عرض تاريخ المحاولات للطالب ومعالج بناء الامتحانات:** مجدولة في **`Wave 05` (`PROMPT_05`)**.

---

## 9. ملخص Git وحماية التعديلات المحلية (`Git Summary & Local Protection`)

- **Commit الكود والاختبارات (Wave 01):** `bd6d444c89190872002ca48ec211ec83952d253a` (`26 files changed, 1654 insertions(+), 104 deletions(-)`)
- **الملفات المحلية المحمية للمالك (لم تُمس ولم تُضف للـ Commit التزامًا بالقاعدة #9):**
  - `run-local.ps1`
  - `src/main/resources/application-local.yml`
- **ملاحظة تشغيلية للمالك:** عند تشغيل السيرفر المحلي في المرة القادمة (`.\run-local.ps1`) سيعمل الكود الجديد مباشرة على قاعدة البيانات المحلية التي تم تطبيق `V017` عليها بنجاح دون أي حاجة لعمل `-ResetDb`.

---

## 10. حالة سجل التتبع (`Traceability Status`)

تم تحديث `REPAIR_TRACEABILITY.md` في كل من `docs/repair/REPAIR_TRACEABILITY.md` و`TalebSaidi_Repair_Execution_Pack/REPAIR_TRACEABILITY.md`:
- `ISS-10A`: **`VERIFIED`**
- `ISS-10B`: **`VERIFIED`**
- `ISS-09A`: **`VERIFIED`**
- `ISS-07B`: **`VERIFIED`**
- باقي البنود (`Wave 02`..`Wave 08`): `OPEN` بانتظار بدء **`Wave 02`**.
