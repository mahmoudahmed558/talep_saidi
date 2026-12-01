# WAVE 06 HANDOFF — مجموعات الأسئلة، الإدخال الجماعي الذري، والاستيراد الذكي من الصور وPDF (`ISS-06`)

- **تاريخ الإنجاز:** `2026-12-01`
- **الموجة:** `Wave 06` (`PROMPT_06_QUESTION_GROUPS_AND_AI_IMPORT.md`)
- **البند المغلق نهائيًا:** **`ISS-06` (`#6`) -> `VERIFIED`** (`16 / 18` بندًا مغلقًا بدليل آلي كامل)
- **Commit الكود والاختبارات:** `fc35ad9` (`44` ملفًا)
- **ترحيل قاعدة البيانات المضاف:** `src/main/resources/db/migration/V020__question_groups_and_batch_idempotency.sql`

---

## 1. التشخيص الجذري (`Root Cause`)
كان بنك الأسئلة (`questions`) يفتقر إلى:
1. كيان **مجموعة أسئلة (`QuestionGroup`)** يجمع أسئلة الباب/الوحدة بإعدادات افتراضية (`defaultType`, `defaultDifficulty`, `defaultMarks`, `tag`, `topic`) مع السماح باستثناءات فردية لكل سؤال وإدراج المجموعة دفعة واحدة في مسودات الامتحانات والواجبات.
2. نقطة **إدخال جماعي ذري (`Atomic Bounded Batch Create`)** مزودة بآلية عدم تكرار (`Idempotency-Key`) تضمن عدم مضاعفة الأسئلة عند إعادة إرسال الطلب أو انقطاع الشبكة، وتضمن التراجع الكامل (`100% Rollback`) إذا فشل سؤال واحد من أصل `50` أو `150` سؤالًا.
3. طبقة استخراج مهيكلة (`QuestionExtractionProvider`) تفصل منطق التطبيق عن مزودي الذكاء البصري الخارجيين، وتوفر مسارًا احتياطيًا فوريًا (`PDF` نصي متعدد الصفحات + لصق نص مهيكل عربي/رياضي) مع **ساحة مراجعة بشرية إلزامية (`Staging Review UX`)** تمنع الحفظ التلقائي وتمنع تخمين أي إجابة غير موضحة في المصدر.

---

## 2. مخطط قاعدة البيانات (`V020`) وعزل الملكية المركب
أضاف الملف `V020__question_groups_and_batch_idempotency.sql`:
1. جدول **`question_groups`**:
   - `id UUID PRIMARY KEY DEFAULT uuidv7()`
   - `teacher_id UUID NOT NULL REFERENCES teacher_profiles (user_id)`
   - `name VARCHAR(200) NOT NULL`, `tag VARCHAR(60)`, `topic VARCHAR(100)`
   - `default_type VARCHAR(20) NOT NULL`, `default_difficulty VARCHAR(10) NOT NULL DEFAULT 'MEDIUM'`, `default_marks NUMERIC(6,2) NOT NULL DEFAULT 1.00`
   - `status VARCHAR(10) NOT NULL DEFAULT 'ACTIVE'` (`ACTIVE` / `ARCHIVED` — بدون حذف نهائي حفاظًا على السجل التاريخي)
   - قيد فريد مركب **`ux_qgroup_id_teacher UNIQUE (id, teacher_id)`**
2. تحديث جدول **`questions`**:
   - عمود اختياري `group_id UUID`
   - مفتاح أجنبي مركب **`fk_question_group_teacher FOREIGN KEY (group_id, teacher_id) REFERENCES question_groups (id, teacher_id)`** يمنع رياضيًا على مستوى `PostgreSQL` ربط أي سؤال بمجموعة تابعة لأستاذ آخر حتى عبر SQL المباشر، مع الإبقاء على آلية النسخ المجمّد (`ExamQuestion` Copy-on-Add Snapshot) مستقلة تمامًا عن أرشفة السؤال أو المجموعة.
3. جدول **`question_batch_imports`**:
   - سجل عدم التكرار مقيد بـ **`ux_question_batch_idempotency UNIQUE (teacher_id, idempotency_key)`** ومفتاح مركب `fk_qbatch_group_teacher`، يخزّن معرّف المجموعة ومعرّفات الأسئلة المنشأة بترتيبها لإرجاع نفس النتيجة في طلبات الإعادة (`idempotentReplay = true`, `HTTP 200`).

---

## 3. العقود البرمجية (`API Contracts`) وحدود البنية المعمارية (`ArchUnit`)

### أ. واجهات مجموعات الأسئلة والدفعات والاستخراج (محمية بـ `QUESTION_WRITE` وعزل `TeacherScope`)
| المسار | الوظيفة والضمانات |
| :--- | :--- |
| `POST /api/v1/teacher/question-groups` | إنشاء مجموعة أسئلة بإعدادات افتراضية (`name`, `tag`, `topic`, `defaultType`, `defaultDifficulty`, `defaultMarks`). |
| `GET /api/v1/teacher/question-groups` | عرض وبحث وترشيح مجموعات الأستاذ مع عداد الأسئلة النشطة (`activeQuestionCount`) باستعلام مجمّع بدون `N+1`. |
| `GET / PUT /api/v1/teacher/question-groups/{groupId}` | قراءة وتحديث المجموعة مع دعم القفل التفاؤلي `expectedVersion`. |
| `PATCH /api/v1/teacher/question-groups/{groupId}/archive` & `/restore` | أرشفة واستعادة ناعمة (`?archiveQuestions=true|false`) دون المساس بنسخ التقييمات المنشورة. |
| `POST /api/v1/teacher/questions/batch` | إنشاء ذري لـ `1..150` سؤالًا (`ASM-013` عند التجاوز) مع دعم `Idempotency-Key` وإنشاء مجموعة جديدة أو الربط بمجموعة قائمة ضمن نفس المعاملة، ورفض أي `groupId` أو `imageKey` عابر للمستأجرين بـ `403 SEC-003`. |
| `GET /api/v1/teacher/questions/extract/capabilities` | كشف حالة تفعيل مزود الرؤية والحدود القصوى للملفات والحجم والصفحات والدفعات. |
| `POST /api/v1/teacher/questions/extract` | استخراج مسودات الأسئلة إلى ساحة المراجعة (`Staging`) من صور متعددة / `PDF` متعدد الصفحات / نص مهيكل دون حفظ أي صف في قاعدة البيانات. |
| `POST /api/v1/teacher/assessments/{assessmentId}/questions/from-group/{groupId}` | (`EXAM_DRAFT`) نسخ جميع الأسئلة النشطة في المجموعة إلى مسودة امتحان أو واجب (`DRAFT` / `REJECTED` فقط — يُرفض المنشور بـ `400 ASM-005`) مع منع التكرار وإعادة حساب `totalMarks`. |

### ب. فصل مزود الذكاء البصري (`QuestionExtractionProvider`)
- الواجهة المجردة وعقود الاستخراج تقع حصريًا داخل `assessment.application.extraction`.
- المحولات التنفيذية (`ConfigurableQuestionExtractionProvider`, `DocumentMediaInspector`, `StructuredQuestionTextParser`) معزولة داخل `assessment.infrastructure.extraction`.
- أضيفت قاعدة `ArchUnit` صريحة (`assessmentApplicationAndDomainMustNotDependOnExtractionVendorAdapters`) تتحقق آليًا من عدم تسرب أي تبعية لمزود خارجي إلى `domain` أو `application`.

---

## 4. ضوابط الخصوصية، التكلفة، الحدود، وسياسة عدم الاحتفاظ بالملفات المؤقتة
1. **صفر بيانات شخصية (`Zero Student/Teacher PII`):** الطلب المرسل لمزود الرؤية الخارجي (عند ضبط `QUESTION_IMPORT_VISION_API_KEY`) يحتوي حصريًا على بايتات ورقة الأسئلة وتعليمات الهيكل الصارم بصفر بيانات طلاب أو أسماء أو هواتف أو معرّفات حسابات (مثبت آليًا في `Wave06QuestionGroupsAndSmartImportIntegrationTest.test02`). كما يُقنّع `visionApiKey` بـ `[REDACTED]` في `AppProperties.QuestionImportProperties#toString()`.
2. **منع اختراع الإجابات (`Anti-Hallucination Invariant`):** إذا لم يظهر مفتاح الإجابة صراحةً في الورقة، يعود الحقل `suggestedCorrectIndices = null` و`suggestedAnswer = null` مع تحذير عربي صريح، وتُعطّل واجهة المراجعة زر الحفظ النهائي حتى يختار الأستاذ أو المعاون الإجابة الصحيحة يدويًا.
3. **تنبيهات المعادلات وجودة الصور:** يفحص `DocumentMediaInspector` أبعاد الصورة وتباين الحواف ونسبة العرض للارتفاع لرصد الصور الضبابية أو منخفضة الدقة أو المائلة، كما يرصد `StructuredQuestionTextParser` الرموز والمعادلات العلمية (`√`, `∑`, `∫`, `^`, الصيغ الكيميائية/الفيزيائية) ويفرض مربع تأكيد مراجعة بشرية قبل الحفظ.
4. **حدود الحماية والتكلفة (`Rate & Resource Limits`):**
   - حد أقصى `10` ملفات و`15 MB` للطلب الواحد و`20` صفحة `PDF` و`150` سؤالًا للدفعة (`ASM-013` / `ASM-014`).
   - فحص البايتات السحرية (`Magic Bytes`: `JPEG`, `PNG`, `WebP`, `%PDF-`) ورفض الملفات المنتحلة أو `SVG/HTML` بـ `400 MED-010`.
   - تحديد معدل الاستخدام بـ `30` عملية استخراج لكل أستاذ في الساعة عبر `RateLimitStore` (`429 SEC-010`).
5. **صفر ملفات مؤقتة على القرص (`Zero Temp File Retention`):** تتم كافة عمليات الفحص وفك ضغط تدفقات `PDF` والترميز في الذاكرة ضمن الميزانية المحدودة دون إنشاء أي ملفات مؤقتة على القرص الصلب.

---

## 5. نتائج التحقق الفعلي
- **الباك إند (`9` حزم اختبار على `PostgreSQL 18.6` حقيقي):**
  - الأمر: `.\mvnw.cmd test "-Dtest=Wave06QuestionGroupsAndSmartImportIntegrationTest,CrossTenantMatrixIntegrationTest,ArchitectureRulesTest,DatabaseDesignSpecTest,Postgres18CompatibilityTest,QuestionBankApiIntegrationTest,QuestionDomainTest,ExamAssemblyAndFreezeIntegrationTest,Wave05AssessmentsAndGradingIntegrationTest"`
  - النتيجة: **`163 / 163 PASS` (`0 Failures`, `0 Errors`)**.
- **الواجهة الأمامية (`TypeScript` + `Vitest` + `Vite Production Build`):**
  - `npm run typecheck` -> **`Exit 0`**
  - `npm test` -> **`74 / 74 PASS`** عبر `14` ملف اختبار (شاملة `wave6-question-groups-and-smart-import.test.tsx` و`wave2-core-blockers.test.tsx`).
  - `npm run build` -> **`Exit 0`**.
- **المخاطر المتبقية:** صفر مخاطر مفتوحة ضمن نطاق `ISS-06`. (عند الرغبة بتشغيل الاستخراج البصري المباشر للصور الفوتوغرافية غير النصية في الإنتاج، يُزوّد المتغير البيئي `QUESTION_IMPORT_VISION_API_KEY` فقط دون أي تعديل برمجي).
