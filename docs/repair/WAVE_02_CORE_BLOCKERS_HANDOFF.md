# WAVE 02 CORE BLOCKERS & GLOBAL UI BUGS HANDOFF REPORT

- **الموجة المنفذة:** `Wave 02 — PROMPT_02_CORE_BLOCKERS_AND_GLOBAL_UI_BUGS.md`
- **تاريخ التنفيذ:** `2026-11-27`
- **مستودع التنفيذ:** `D:\elsaidi_ya_3am\TalebSaidi` (`main`)
- **Commit الكود والاختبارات (Wave 02):** `3009695d30fe19da03333f3b64a69e2c7a06c441`
- **حالة الإغلاق لبنود الموجة الثانية (`ISS-05A`, `ISS-11.5`, `ISS-03`, `ISS-07A-1`, `ISS-02`):** **`VERIFIED`**

---

## 1. البنود المنجزة والمغلقة في الموجة الثانية (`Wave 02 Scope`)

| المعرّف | الوصف المختصر | الحالة النهائية |
| :---: | :--- | :---: |
| **`ISS-05A`** (`Issue #5A`) | جعل `slug` اختياريًا في إنشاء المقرر وتوليده تلقائيًا بالعربية/الإنجليزية في الخادم مع حل التصادم لكل مساحة أستاذ (`-2`, `-3`) دون `500` | **`VERIFIED`** |
| **`ISS-11.5`** (`Issue #11.5`) | تغطية جميع أكواد `ErrorCode.java` (100%) بقاموس عربي موحد وترجمة `fieldErrors` مع حجب أي تفاصيل تقنية أو SQL | **`VERIFIED`** |
| **`ISS-03`** (`Issue #3`) | إصلاح هروب الفوكس إلى زر الإغلاق `(X)` أثناء الكتابة داخل جميع النوافذ (`Modal`) والقوائم الجانبية (`Drawer`) في 32 موضع استخدام بالموقع | **`VERIFIED`** |
| **`ISS-07A-1`** (`Issue #7a` ج1) | توحيد قيم `ExamResultPolicy` بين الفرونت والباك (`IMMEDIATE`, `AFTER_CLOSE`, `MANUAL`) مع اختبارات عقد تسلسلية شاملة | **`VERIFIED`** |
| **`ISS-02`** (`Issue #2`) | توحيد بيانات التواصل الرسمية (`01146928851` + واتساب `wa.me/201146928851` + بريد `mahmoudaahmedo404@gmail.com`) في مصدر واحد وفي الفوتر وشاشات الخطأ والخصوصية والـ `.env.example` | **`VERIFIED`** |

---

## 2. السبب الجذري المثبت لكل بند (`Verified Root Causes`)

1. **`ISS-05A` (فشل إنشاء المقرر برسالة `Validation failed for request parameters`):**
   - كان `CreateCourseRequest.java` يفرض `@NotBlank` و`@Size(min=2)` على `slug`، بينما واجهة الإنشاء في `TeacherContentPages.tsx` ترسل عنوان المقرر فقط دون حقل `slug` ولم يكن الخادم يولد `slug` تلقائيًا للعناوين العربية.
2. **`ISS-11.5` (تسرب رسائل إنجليزية تقنية عند الأخطاء):**
   - كان قاموس `ARABIC_ERROR_MESSAGES` داخل `frontend/src/api/http.ts` يغطي 42 كودًا فقط من أصل أكواد `ErrorCode.java` الفعلية، ويفتقد `GEN-002` و`CAT-002` وغيرها، كما لم يكن ينسّق `error.fieldErrors` بالعربية وكان يرجع `error.message` الإنجليزي الخام عند غياب الكود.
3. **`ISS-03` (هروب الفوكس إلى زر `(X)` مع كل حرف يُكتب في 32 موضع `Modal`/`Drawer`):**
   - كان `useEffect(..., [open, onClose])` داخل `Modal` و`Drawer` في `frontend/src/components/ui/index.tsx` يعتمد على مرجع `onClose`، وبما أن صفحات React تمرر دالة سهمية جديدة `onClose={() => ...}` مع كل `re-render` ناتج عن الكتابة، كان الـ `effect` يعيد التشغيل بعد كل حرف ويركز على أول عنصر قابل للتركيز داخل النافذة وهو زر الإغلاق `(X)`.
4. **`ISS-07A-1` (رفض إنشاء الامتحان بـ `400` لسياسات إظهار النتيجة غير الفورية):**
   - كان `frontend/src/api/student-learning-api.ts` و`TeacherReviewAndExamsPages.tsx` يستخدمان القيمتين الخاطئتين `'AFTER_EXAM_CLOSES'` و`'MANUAL_RELEASE'` بينما الـ Enum الخادمي `ExamResultPolicy` يعتمد `'IMMEDIATE'` و`'AFTER_CLOSE'` و`'MANUAL'`.
5. **`ISS-02` (بقاء بيانات التواصل التجريبية القديمة):**
   - كانت القيم `+20 123 456 7890` و`info@saidi-student.com` و`support@talebsaidi.edu.eg` متفرقة في `frontend/src/api/config.ts` و`frontend/.env.example` و`docs/release/PRIVACY_AND_TERMS_AR.md` دون روابط `mailto:` و`tel:` و`wa.me` موحدة.

---

## 3. الملفات التي تغيرت ولماذا (`Changed Files & Rationale`)

### الخلفية (`Backend`)
- `src/main/java/com/elsaidi/TalebSaidi/catalog/domain/CourseSlugGenerator.java` *(جديد)*: تحويل العناوين العربية واللاتينية إلى `slug` صالح ومستقر (`^[a-z0-9]+(?:-[a-z0-9]+)*$`) مع ترجمة صوتية للأحرف والأرقام العربية، وبديل hash مستقر للرموز غير القابلة للتحويل، ومعالجة التصادم (`-2`, `-3`, ...).
- `src/main/java/com/elsaidi/TalebSaidi/catalog/api/CreateCourseRequest.java`: جعل `slug` اختياريًا (`^$|^[a-z0-9]+(?:-[a-z0-9]+)*$`) مع الإبقاء على التحقق الصارم عند تمريره يدويًا.
- `src/main/java/com/elsaidi/TalebSaidi/catalog/application/CatalogCourseService.java`: توليد الـ `slug` خادميًا عبر `CourseSlugGenerator.uniqueFromTitle` عند غيابه أو فراغه داخل نطاق `effectiveTeacherId` مع الإبقاء على `409 CAT-002` عند تمرير `slug` مكرر يدويًا.
- `src/test/java/com/elsaidi/TalebSaidi/catalog/domain/CourseSlugGeneratorTest.java` *(جديد)* + `src/test/java/com/elsaidi/TalebSaidi/quality/Wave02CourseSlugIntegrationTest.java` *(جديد)* + `src/test/java/com/elsaidi/TalebSaidi/catalog/api/CatalogCourseApiIntegrationTest.java` (عزل `app.dev-seed.enabled=false`).

### الواجهة الأمامية والوثائق (`Frontend & Docs`)
- `frontend/src/components/ui/index.tsx`: إنشاء `useDialogLifecycle` المشترك لـ `Modal` و`Drawer` باستخدام `onCloseRef` واعتماد `[open]` فقط، واختيار التركيز الابتدائي بـ `pickInitialFocus` (`[data-autofocus]` -> أول حقل إدخال -> أول عنصر غير زر الإغلاق `data-dialog-close` -> لوحة الحوار)، مع `dialogStack` لدعم النوافذ المتداخلة، وحفظ واستعادة الفوكس للزر الأصلي، و`Tab / Shift+Tab` trap، وتوافق كامل مع React StrictMode.
- `frontend/src/api/error-messages.ts` *(جديد)* و`frontend/src/api/http.ts`: تغطية 100% لكل أكواد `ErrorCode.java` + ترجمة أسماء الحقول (`FIELD_LABELS_AR`) وتنسيق `GEN-002 fieldErrors` + حجب أي رسالة إنجليزية/SQL خام في الأكواد المستقبلية المجهولة.
- `frontend/src/api/student-learning-api.ts` و`frontend/src/pages/teacher/TeacherReviewAndExamsPages.tsx`: تعريف `EXAM_RESULT_POLICIES = ['IMMEDIATE', 'AFTER_CLOSE', 'MANUAL'] as const` وتسمياتها العربية واستخدامها كمصدر وحيد.
- `frontend/src/api/config.ts`, `frontend/.env.example`, `frontend/src/layouts/Layouts.tsx`, `frontend/src/components/feedback/SaidiErrorScreens.tsx`, `frontend/src/pages/public/LegalPolicyPage.tsx`, `docs/release/PRIVACY_AND_TERMS_AR.md`: توحيد `SUPPORT_CONTACT` (`01146928851` / `tel:01146928851` / `https://wa.me/201146928851` / `mahmoudaahmedo404@gmail.com` / `mailto:mahmoudaahmedo404@gmail.com`) في كافة المواضع وإزالة كل القيم القديمة.
- `frontend/src/test/wave2-core-blockers.test.tsx` *(جديد — 12 اختبارًا)* + تحديث قيم `AFTER_CLOSE` في `wave3-learning-and-notifications.test.tsx` و`wave4-exams-and-grading.test.tsx`.

---

## 4. الهجرات (`Database Migrations`)

- **لا توجد Migration جديدة مطلوبة في الموجة الثانية:** فهرس التفرد لكل أستاذ `ux_course_slug ON courses (teacher_id, slug)` وقيود `ExamResultPolicy` في `V002` و`V004` سليمة ومطابقة تمامًا للتصميم.

---

## 5. تغييرات عقود الـ API والـ DTOs (`API & DTO Contract Changes`)

1. **`POST /api/v1/teacher/courses` (`CreateCourseRequest`):** أصبح `slug` اختياريًا (`null` أو `""` يولّدان `slug` فريدًا داخل مساحة الأستاذ تلقائيًا؛ وتمرير `slug` غير صالح يرجع `400 GEN-002` مع `fieldErrors.slug`؛ وتمرير `slug` مكرر يرجع `409 CAT-002`).
2. **`ExamResultPolicy` (Frontend <-> Backend):** تم توحيد القيم الحرفية على `IMMEDIATE | AFTER_CLOSE | MANUAL` في الطرفين.

---

## 6. الاختبارات التي شُغلت والأوامر والنتائج الفعلية (`Executed Test Gates`)

| الحزمة | الأمر المنفّذ فعليًا | النتيجة الفعلية |
| :--- | :--- | :---: |
| **Backend Wave 02 + Catalog + ArchUnit** | `.\mvnw.cmd test "-Dtest=CourseSlugGeneratorTest,Wave02CourseSlugIntegrationTest,CatalogCourseApiIntegrationTest,ArchitectureRulesTest"` | **13 / 13 PASS** (`0 failures`) |
| **Backend Cross-Tenant & Wave 01 Regression** | `.\mvnw.cmd test "-Dtest=CourseSlugGeneratorTest,Wave02CourseSlugIntegrationTest,ArchitectureRulesTest,CatalogCourseApiIntegrationTest,CrossTenantMatrixIntegrationTest,Wave01SecurityAndIntegrityIntegrationTest"` (على نفس كود الإنتاج) | **Wave01: 6/6 PASS, CrossTenantMatrix: 103/103 PASS** (إجمالي **122 / 122 PASS**) |
| **Frontend TypeScript Check** | `npm run typecheck` (`tsc --noEmit`) | **PASS (0 errors)** |
| **Frontend Vitest Suite** | `npm test` (`vitest run`) | **10 / 10 files — 54 / 54 tests PASS** (`12/12` جديدة لـ Wave 02) |
| **Frontend Production Build** | `npm run build` | **PASS (Exit 0 — built in 29.27s)** |

---

## 7. سيناريوهات القبول المجتازة (`Verified Acceptance Scenarios`)

1. إنشاء مقرر بعنوان عربي (`فيزياء ٣ ثانوي — الباب الأول`) دون `slug` -> `201 Created` بـ `slug` صالح (`fyzya-3-thanwy-albab-alawl`).
2. إنشاء مقرر ثانٍ وثالث بنفس العنوان العربي دون `slug` أو بـ `slug=""` داخل نفس الأستاذ -> توليد `-2` و`-3` تلقائيًا؛ وتمرير `slug` مكرر يدويًا -> `409 CAT-002` (وليس `500`)؛ ونفس العنوان لدى أستاذ آخر -> يأخذ نفس الـ `slug` الأساسي معزولًا تمامًا.
3. اختبار آلي يقرأ ملف `ErrorCode.java` مباشرة ويؤكد وجود رسالة عربية لـ 100% من الأكواد، وتنسيق `GEN-002 fieldErrors` بأسماء حقول عربية، وحجب رسائل `PSQLException/SELECT` للأكواد المجهولة.
4. اختبار كتابة متصلة (`userEvent.type`) داخل `Modal` مع `onClose` جديدة في كل render -> ثبات الفوكس داخل حقل الإدخال وعدم انتقاله لزر `(X)` أبدًا، مع نجاح `data-autofocus` و`Escape` و`Tab/Shift+Tab` و`nested dialogs` و`Drawer` واستعادة الفوكس للزر الفاتح.
5. إرسال واسترجاع جميع قيم `ExamResultPolicy` الثلاث (`IMMEDIATE`, `AFTER_CLOSE`, `MANUAL`) بنجاح (`201`/`200`) على الخادم مع رفض القيم القديمة (`AFTER_EXAM_CLOSES`, `MANUAL_RELEASE`) بـ `400 GEN-002`.
6. التحقق الآلي من توحيد `01146928851` و`https://wa.me/201146928851` و`mahmoudaahmedo404@gmail.com` واختفاء كل القيم القديمة من الكود والـ `.env.example` والوثيقة القانونية.

---

## 8. البنود المؤجلة حسب خطة الموجات (`Deferred by Wave Plan`)

- جميع بنود `Wave 02` أُنجزت وأُغلقت بنسبة 100%.
- المرحلة التالية المباشرة هي **`Wave 03` (`PROMPT_03_MODERATOR_ROLE_COMPLETE_EXPERIENCE.md` — `ISS-09B`)**: استكمال مسارات وصفحات ديوان المعاون الفرعية (`videos`, `paths`, `questions`, `exams`, `students`, `reports`) والتحديث الحي للصلاحيات واختبارات مصفوفة الصلاحيات السبع.

---

## 9. ملخص Git وحماية التعديلات المحلية (`Git Summary & Local Protection`)

- **Commit الكود والاختبارات (Wave 02):** `3009695d30fe19da03333f3b64a69e2c7a06c441` (`20 files changed, 940 insertions(+), 114 deletions(-)`)
- **الملفات المحلية المحمية للمالك (لم تُمس):** `run-local.ps1` و`src/main/resources/application-local.yml`.

---

## 10. حالة سجل التتبع (`Traceability Status`)

تم تحديث `REPAIR_TRACEABILITY.md` في كل من `docs/repair/REPAIR_TRACEABILITY.md` و`TalebSaidi_Repair_Execution_Pack/REPAIR_TRACEABILITY.md`:
- بنود `Wave 01` (`ISS-10A`, `ISS-10B`, `ISS-09A`, `ISS-07B`): **`VERIFIED`**
- بنود `Wave 02` (`ISS-05A`, `ISS-11.5`, `ISS-03`, `ISS-07A-1`, `ISS-02`): **`VERIFIED`**
- إجمالي البنود المغلقة حتى الآن: **9 / 18** (وجميع عوائق الأمان والاستخدام الأساسية P0 في الموجتين 1 و2 مغلقة).
