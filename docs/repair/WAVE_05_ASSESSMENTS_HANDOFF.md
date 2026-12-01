# WAVE 05 HANDOFF — الامتحانات والواجبات والسياسات المنفصلة والدرجة الرسمية الموحدة

- **الموجة:** `Wave 05` (`PROMPT_05_ASSESSMENTS_EXAMS_HOMEWORK_AND_GRADING.md`)
- **البند المغلق:** **`ISS-07A-2`** (`#7a` الجزء الثاني + `#10` تجربة وتجميع النتائج + `#11.4` تعديل المسودات) -> **`VERIFIED`**
- **التاريخ:** `2026-12-01`
- **Commit الكود:** `d1b06cc` (`feat(wave-05): separated assessment policies, 3-step wizard, lesson homework linking, canonical official scoring & grouped results (ISS-07A-2)`)
- **إجمالي البنود المغلقة حتى الآن:** **`15 / 18 VERIFIED`** (يتبقى `ISS-06` في Wave 06، و`ISS-01` في Wave 07، و`ISS-REL` في Wave 08)

---

## 1. قرار معماري مختصر (ADR — سياسات التقييم الثلاث المنفصلة والقيم الافتراضية الآمنة)

لتجنب خلط «توقيت ظهور الدرجة» مع «كشف نموذج الإجابة» أو «اختيار المحاولة الرسمية»، تم الفصل الصريح في قاعدة البيانات (`V019`) ونموذج النطاق (`Exam.java`) وعقد الـ API والواجهة الأمامية إلى 3 سياسات مستقلة تمامًا:

1. **سياسة توقيت ظهور الدرجة (`ExamResultPolicy`):**
   - القيم الموحدة بين Java وTypeScript: `IMMEDIATE`, `AFTER_CLOSE`, `MANUAL`.
   - **الافتراضي الآمن:** `AFTER_CLOSE` للامتحان المجدول (`EXAM`)، و`IMMEDIATE` لواجب الحصة (`HOMEWORK`).
2. **سياسة كشف نموذج الإجابة والشرح (`AnswerRevealPolicy` — جديد في `V019`):**
   - القيم: `AFTER_EACH_ATTEMPT`, `AFTER_ALL_ATTEMPTS`, `AFTER_CLOSE`, `AFTER_RELEASE`, `NEVER`.
   - **القاعدة الحاكمة (`Exam.canShowSolutionsToStudent`):** لا تُكشف `isCorrect` أو `options[].correct` أو `awardedScore` أو `explanation` أبدًا ما لم تتحقق أولًا سياسة `ExamResultPolicy` **ثم** تتحقق سياسة `AnswerRevealPolicy`؛ وتُحذف فعليًا من JSON الخام عبر `@JsonInclude(NON_NULL)`.
   - **الافتراضي الآمن:** `AFTER_CLOSE` للامتحان المجدول (`EXAM`)، و`AFTER_ALL_ATTEMPTS` لواجب الحصة (`HOMEWORK`) للحفاظ على حماية منع تسريب الإجابات عند تعدد المحاولات (`ISS-10A`).
   - عند ضبط `AFTER_CLOSE` على `HOMEWORK` يلزم وجود `dueAt` (`endsAt != null`).
3. **سياسة احتساب الدرجة الرسمية (`ScoreAggregationPolicy` — جديد في `V019`):**
   - القيم: `FIRST_ATTEMPT`, `HIGHEST_SCORE`, `LATEST_ATTEMPT`.
   - **الافتراضي الآمن:** `FIRST_ATTEMPT` للامتحان المجدول (`EXAM` — مع افتراضي `maxAttempts = 1`)، و`HIGHEST_SCORE` لواجب الحصة التطبيقي (`HOMEWORK` — مع افتراضي `maxAttempts = 3`).
   - تُطبّق نفس القاعدة الموحدة في استعلامات `JdbcManualGradingRepository` (`getExamReportSummary` و`findStudentExamScoresReport` و`findStudentAttemptsForExam`) وفي تجميع نتائج الطالب بالواجهة (`groupAttemptsByAssessment`)، وتظهر صراحةً للأستاذ والطالب دون افتراض صامت.

---

## 2. هجرة قاعدة البيانات (`Flyway V019`)

- الملف: `src/main/resources/db/migration/V019__assessment_policies_and_options.sql`
- التغييرات الإضافية الخالصة (دون أي تعديل على `V001..V018`):
  - إضافة الأعمدة على `exams`:
    - `answer_reveal_policy VARCHAR(30) NOT NULL DEFAULT 'AFTER_ALL_ATTEMPTS'` مع قيد `ck_exam_answer_reveal_policy`.
    - `score_aggregation_policy VARCHAR(20) NOT NULL DEFAULT 'HIGHEST_SCORE'` مع قيد `ck_exam_score_aggregation_policy`.
    - `shuffle_options BOOLEAN NOT NULL DEFAULT FALSE`.
  - تعبئة الصفوف القائمة (`Backfill`) بقيم محافظة مطابقة لسلوكها السابق (`FIRST_ATTEMPT` لـ `EXAM` و`HIGHEST_SCORE` لـ `HOMEWORK`).

---

## 3. أبرز التغييرات المنفّذة (Backend + Frontend)

### أ) الخلفية (`Spring Boot` / `PostgreSQL 18.6`)
- **النطاق والسياسات:**
  - `AnswerRevealPolicy.java`, `ScoreAggregationPolicy.java`, `Exam.java`: دعم السياسات الثلاث المستقلة، و`shuffleOptions`، وتعديل المسودات في حالتَي `DRAFT` و`REJECTED` مع رفض أي تعديل على `PUBLISHED`/`ARCHIVED` (`400 ASM-005`) وحماية `forbid_frozen_exam_change` DB trigger، والسماح للأستاذ المالك بالنشر المباشر من `DRAFT`/`REJECTED`/`PENDING_REVIEW` مع اشتراط وجود سؤال واحد على الأقل.
- **عقود الـ API وإثراء البيانات دون `N+1`:**
  - تحديث `CreateExamRequest`, `CreateHomeworkRequest`, `UpdateAssessmentRequest` (مع منشئات متوافقة خلفيًا لكل الاختبارات القائمة).
  - إثراء `TeacherAssessmentView` بـ `courseTitle`, `lessonTitle`, `questionCount`, `answerRevealPolicy`, `scoreAggregationPolicy`, `shuffleOptions` عبر استعلامات مجمّعة في `AssessmentManagementService`, `CourseCatalogGateway.findLessonTitlesByIds`, و`ExamQuestionRepository.countGroupedByExamId`.
  - منع تكرار نفس سؤال البنك تلقائيًا في `batchAddQuestionsToExam` عبر `ExamQuestionRepository.findSourceQuestionIdsByExamId` مع استمرار التحقق الأمني الكامل من ملكية المستأجر وحالة السؤال `ACTIVE`.
  - دعم خلط الاختيارات الحتمي لكل `(attemptId, questionId)` في `ExamAttemptService` وإدراج السياسات في `StudentAssessmentView`, `StudentAssessmentEntryView`, `StudentExamResultView`.
- **الدرجة الرسمية الموحدة والتقارير (`grading` + `learning`):**
  - تحديث `JdbcManualGradingRepository` لاختيار المحاولة الرسمية حسب `e.score_aggregation_policy` (`FIRST_ATTEMPT` / `HIGHEST_SCORE` / `LATEST_ATTEMPT`) وإرجاع `uniqueStudentsCount` في الملخص و`officialScore`, `firstScore`, `highestScore`, `latestScore`, `attemptsCount` لكل طالب في صف واحد فقط، وفصل `PENDING_MANUAL` تمامًا عن الرسوب والمتوسط.
  - إضافة نقطة `GET /api/v1/teacher/grading/reports/exams/{examId}/students/{studentId}/attempts` (`StudentAttemptReportDetailView`) لاستعراض جميع محاولات طالب محدد مع وسم المحاولة الرسمية، وتسجيلها في `CrossTenantMatrixIntegrationTest`.
  - إثراء `StudentDashboardView` و`JdbcStudentDashboardQueryRepository` بـ `lessonTitle`, `maxAttempts`, `scoreAggregationPolicy`, `answerRevealPolicy`، وتصحيح كشف النتيجة المبكر في `AFTER_CLOSE` عند الإعلان اليدوي (`resultsReleasedAt != null`).

### ب) الواجهة الأمامية (`React` / `TypeScript`)
- **معالج موحد من 3 خطوات (`frontend/src/components/assessments/AssessmentWizardModal.tsx`):**
  - **الخطوة 1:** اختيار واضح بين «لجنة امتحان مجدولة» و«واجب حصة تطبيقي»، المقرر/الحصة، التوقيت والمدة أو موعد التسليم، عدد المحاولات، التعليمات، خلط الأسئلة والاختيارات، والسياسات الثلاث المستقلة بقيم افتراضية ذكية؛ حفظ المسودة والانتقال التلقائي فورًا إلى الخطوة 2؛ ودعم تعديل المسودات (`PUT`).
  - **الخطوة 2:** إزالة قائمة الـ `<select>` ذات الـ 50 سؤالًا واستبدالها بمنتقي بنك أسئلة قابل للبحث والتصفية (النوع، الصعوبة، الموضوع) ومُقسّم بصفحات (`Pagination`) مع اختيار متعدد (`Checkboxes`) وإضافة دفعة واحدة (`batchAddQuestionsToExam`) + نموذج «إنشاء سؤال جديد وإضافته فورًا» داخل المعالج دون مغادرة الشاشة.
  - **الخطوة 3:** معاينة حقيقية لورقة الطالب (عدد الأسئلة، مجموع الدرجات، المواعيد، السياسات، نص الأسئلة واختياراتها) + **نشر مباشر وتجميد للأستاذ المالك** أو **إرسال للاعتماد فقط للمعاون (`BR-02`)**.
- **تطوير صفحة «بندر الامتحانات» (`TeacherExamsPage`):**
  - 5 تبويبات: «الكل»، «لجان الامتحانات»، «واجبات الحصص»، «المسودات»، «قيد المراجعة»، وبطاقات غنية باسم المقرر والحصة وعدد الأسئلة والسياسات وأزرار التعديل والنشر المباشر وإعلان النتائج والأرشفة.
- **ربط واجب الحصة مباشرة من محرر المنهج (`CourseBuilderPage`):**
  - زر **«إنشاء واجب الحصة» / «تعديل واجب الحصة» / «معاينة واجب الحصة»** داخل كل بطاقة حصة يفتح المعالج مربوطًا حتميًا بـ `courseId` و`lessonId` الخاصين بالحصة، مع عرض شارة الواجب المرتبط وعدد أسئلته.
- **تقارير الأستاذ وتاريخ محاولات الطالب المجمّع:**
  - `TeacherReportsPage`: عرض بانر سياسة الدرجة الرسمية المعتمدة، وعمود الدرجة الرسمية + (الأولى / الأعلى / عدد المحاولات) + نافذة «تفاصيل المحاولات» الفردية لكل طالب.
  - `ResultsListPage`, `StudentExamCenterPage`, `HomeworkPage`, `ResultDetailPage`: تجميع محاولات الطالب لكل تقييم في بطاقة واحدة تعرض الدرجة الرسمية وسياسة التقييم وروابط مراجعة المحاولات الفردية (`محاولة ١، محاولة ٢...`)، مع شريط التبديل بين المحاولات داخل `HomeworkPage`.

---

## 4. نتائج التحقق والاختبارات الفعلية

### أ) الخلفية على `PostgreSQL 18.6` الحقيقي (`Postgres18TestServer`)
- **إجمالي الاختبارات المنفذة:** **`162 / 162 PASS`** (`0 failures, 0 errors, 0 skipped`) عبر `11` حزمة اختبار:
  - `Wave05AssessmentsAndGradingIntegrationTest` (**5 / 5 PASS**): منع نشر الامتحان الفارغ، تعديل المسودة + إزالة التكرار في `batch` + النشر المباشر + تجميد الـ Snapshot بالـ API وDB trigger، ربط واجب الحصة ورفض حصة مقرر/مستأجر آخر + ظهوره للطالب، مصفوفة السياسات المنفصلة (`AFTER_EACH_ATTEMPT` / `AFTER_ALL_ATTEMPTS` / `AFTER_RELEASE` / `NEVER`)، مصفوفة الدرجة الرسمية (`FIRST_ATTEMPT` / `HIGHEST_SCORE` / `LATEST_ATTEMPT`) + صف واحد لكل طالب + تفاصيل المحاولات + عزل `PENDING_MANUAL` + `adjustScore`، وحظر `MODERATOR` (`403`).
  - `Wave01SecurityAndIntegrityIntegrationTest` (**6 / 6 PASS**)
  - `ExamAssemblyAndFreezeIntegrationTest` (**4 / 4 PASS**)
  - `ExamConfigurationDomainTest` + `ExamLifecycleAndAssemblyDomainTest` + `HomeworkAndExamConfigApiIntegrationTest` + `AutoGradingAndResultDisclosureIntegrationTest` + `GradingAdjustmentAndReportsIntegrationTest` (**PASS 100%**)
  - `ArchitectureRulesTest` (**8 / 8 PASS**), `DatabaseDesignSpecTest` (**3 / 3 PASS**), `CrossTenantMatrixIntegrationTest` (**111 / 111 PASS** شاملة مسار تفاصيل محاولات الطالب الجديد).

### ب) الواجهة الأمامية (`frontend/`)
- `npm run typecheck` (`tsc --noEmit`): **Exit 0** (`0` أخطاء)
- `npm test` (`vitest run`): **`71 / 71 PASS`** عبر **13 ملف اختبار** (تشمل **`wave5-assessments-wizard-and-grouping.test.tsx`** بـ `6 / 6 PASS`: عقد التطابق الحرفي للسياسات مع Java enums، المعالج ثلاثي الخطوات، حظر النشر عن المعاون، ربط واجب الحصة من `CourseBuilderPage`، التقارير المحدثة + تفاصيل المحاولات، وتجميع نتائج الطالب في بطاقة واحدة لكل تقييم).
- `npm run build` (`vite build`): **Exit 0** (حزمة إنتاج نظيفة خلال `33.97s`).

---

## 5. المخاطر المتبقية والخطوة التالية
- **المخاطر المتبقية في نطاق Wave 05:** صفر (`0`) — لم يُمس أي ملف محلي محمي (`run-local.ps1`, `application-local.yml`) ولم تُعدّل أي هجرة سابقة (`V001..V018`).
- **الخطوة التالية:** الانتقال إلى **`Wave 06`** (`PROMPT_06_QUESTION_GROUPS_AND_AI_IMPORT.md` — `ISS-06`: مجموعات الأسئلة والإدخال الجماعي الذري والاستيراد الذكي من الصور وPDF مع شاشة `Staging Review`).
