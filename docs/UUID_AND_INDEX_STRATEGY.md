# استراتيجية المعرّفات (UUID / Identity) والفهارس — منصة طالب صعيدي (`DB-002`)

- **المهمة:** `DB-002` — تثبيت استراتيجية UUID والفهارس
- **الاعتماديات:** `DB-001` (`docs/DATA_DICTIONARY.md`)
- **المصدر المرجعي:** `final.pdf` (ص 41–48، ص 134–143) + `DECISION_LOG.md` (`D-003`, `D-010`, `D-014`)
- **النطاق:** جميع الجداول الثلاثين (`V001`–`V006`) + طبقة JPA (`BaseEntity.java`)

---

## 1. استراتيجية المفاتيح الأساسية (Primary Key Taxonomy)

تم تصنيف جميع جداول المنصة (30 جدولاً) إلى **4 فئات واضحة** للمفاتيح الأساسية بناءً على: (1) الظهور الخارجي في الـ API، (2) معدل الكتابة وحجم الجدول، (3) طبيعة العلاقة.

### الفئة أ: `UUID` (استراتيجية **UUIDv7** — مرتبة زمنياً RFC 9562) — **18 جدولاً**
تُستخدم لكل كيان يظهر في روابط الـ API أو يمثل جذر تجميع (Aggregate Root) أو مرجع جلسة/أمان؛ لمنع تخمين المعرّفات (`IDOR Enumeration`) وعدم كشف أعداد الطلاب أو الكورسات أو المحاولات.

| Migration | الجداول (18 جدولاً) | نمط التوليد |
|---|---|---|
| `V001` | `users`, `teacher_staff`, `devices`, `refresh_tokens`, `otp_challenges` + Shared PK: `student_profiles`, `teacher_profiles` | UUIDv7 (للجداول المستقلة) + Shared PK `FK -> users(id)` للملفات |
| `V002` | `courses`, `course_sections`, `video_assets`, `lessons`, `lesson_attachments`, `learning_paths` | UUIDv7 |
| `V003` | `enrollments`, `activation_code_batches` | UUIDv7 |
| `V004` | `questions`, `exams`, `exam_attempts` | UUIDv7 |

### الفئة ب: `BIGINT GENERATED ALWAYS AS IDENTITY` — **8 جداول**
تُستخدم للجداول الداخلية عالية الحجم أو كثيفة الصفوف أو الـ Append-only التي لا تحتاج إخفاء تعدادها في مسار API مستقل، مما يوفر **50% من حجم المفتاح الأساسي والفهارس الثانوية** (8 بايت بدلاً من 16 بايت) مع كتابة متسلسلة مثالية على طرف شجرة B-Tree.

| Migration | الجداول (8 جداول) | مبرر `BIGINT IDENTITY` |
|---|---|---|
| `V003` | `activation_codes` | عشرات/مئات الآلاف من الأكواد؛ البحث يتم بـ `code_hash` وليس بـ `id` |
| `V004` | `question_options` | 4 اختيارات لكل سؤال بنك (نمو خطي مرتفع) |
| `V004` | `exam_questions` | نسخة مجمّدة داخل الامتحان؛ تُقرأ دائماً عبر `exam_id` |
| `V004` | `exam_question_options` | 4× عدد أسئلة الامتحانات؛ مرجعية مصفوفة `BIGINT[]` في `attempt_answers` أصغر بـ 2× من `UUID[]` |
| `V004` | `attempt_answers` | **أكبر جدول في المنصة** (≈ 30 صفاً × ملايين المحاولات) |
| `V005` | `content_reviews` | سجل تاريخي متنامٍ Append-only |
| `V005` | `notifications` | سجل متنامٍ ومرتب زمنياً لكل المستخدمين |
| `V005` | `audit_log` | سجل تدقيق Append-only متنامٍ ومُرشح للتقسيم الشهري |

### الفئة ج: مفاتيح أساسية مركبة (`Composite PK`) — **3 جداول**
جداول ربط/حالة نقية تضمن الفرادة بطبيعتها دون الحاجة لعمود `id` صناعي إضافي:
1. `staff_permissions` — `(staff_id, permission)`
2. `learning_path_courses` — `(path_id, course_id)`
3. `lesson_progress` — `(student_id, lesson_id)`

### الفئة د: مفتاح طبيعي نصي (`VARCHAR(64)`) — **جدول واحد**
1. `shedlock` — `(name)` وفق المواصفة الرسمية لمكتبة ShedLock.

---

## 2. مراجعة `UUIDv7` في PostgreSQL 18 مقارنة بـ `UUIDv4` (`gen_random_uuid()`)

### لماذا نعتمد `UUIDv7` بدلاً من `UUIDv4` العشوائي؟
في `UUIDv4` (`gen_random_uuid()`), تكون كل البتات عشوائية، مما يعني عند إدراج 800–2,000 محاولة امتحان متزامنة في `exam_attempts` أو تسجيل آلاف الاشتراكات في `enrollments`:
- كل عملية `INSERT` تقع في صفحة عشوائية داخل فهرس B-Tree.
- يؤدي ذلك إلى **تفتيت الصفحات (Page Splits)**، و**تضخم الفهرس (Index Bloat)**، وزيادة معدل كتابة الـ **WAL**، وهبوط نسبة الإصابة في الذاكرة (`Buffer Cache Hit Ratio`).

أما **`UUIDv7` (المعيار RFC 9562)**:
- أول **48 بت** تمثل طابعاً زمنياً بالملي ثانية (`Unix Epoch ms`) متبوعة بـ 4 بت إصدار (`0111`) وبتات عشوائية رتيبة (`Monotonic Random`).
- النتيجة: إدراج متسلسل في الطرف الأيمن للـ B-Tree (**Append-like Locality**) مثل `BIGINT IDENTITY` تماماً، مع الحفاظ على عدم قابلية التخمين وفرادة التوزيع العالمي (`128-bit`).

### القرار الهندسي المزدوج (Dual-Layer UUIDv7 Strategy)
1. **في طبقة التطبيق (Spring Boot 4.1.2 / Hibernate 7.4):**
   - تم توحيد `BaseEntity.java` لاستخدام **`@UuidGenerator(style = UuidGenerator.Style.VERSION_7)`** بدلاً من `@GeneratedValue(strategy = GenerationType.UUID)` (الذي يولد UUIDv4 عشوائياً افتراضياً).
   - **الميزة الحاسمة:** يعمل توليد UUIDv7 من Java/Hibernate 7 بدقة RFC 9562 على **كلا الإصدارين PostgreSQL 17 وPostgreSQL 18** بنفس الكفاءة، ويتيح معرفة الـ ID قبل `flush` في الـ Batch Inserts.
2. **في طبقة قاعدة البيانات (`V001`–`V004` DDL):**
   - عند تثبيت صورة البيئة على **PostgreSQL 18 (`postgres:18-alpine`)** في `DB-003` و`DB-011`: نستخدم `DEFAULT uuidv7()` مباشرة كـ Default للإدراجات المباشرة عبر SQL/Seed.
   - إذا اضطررنا مؤقتاً لتشغيل بيئة على PostgreSQL 17 (`docker-compose.yml` الحالي يستخدم `postgres:17-alpine`): نستخدم `DEFAULT gen_random_uuid()` في DDL فقط كاحتياط للإدراج اليدوي بينما يولّد التطبيق `UUIDv7` في كل عمليات الإنتاج.
   - **التوصية المعتمدة قبل `DB-004`:** ترقية `docker-compose.yml` إلى `postgres:18-alpine` (وفق `D-003` و`DB-011`) لاعتماد `DEFAULT uuidv7()` أصيلاً في كل الطبقات.

### خريطة ربط الكيانات مع `BaseEntity.java`
- **الكيانات التي ترث من `BaseEntity`** (`UUIDv7 id`, `created_at`, `updated_at`, `version`):
  `users`, `courses`, `lessons`, `exams`.
- **كيانات UUIDv7 بدون `updated_at` أو بدون `version`:**
  تُعرّف حقولها صراحةً مع `@Id @UuidGenerator(style = UuidGenerator.Style.VERSION_7)` لتجنب أعمدة غير موجودة في الجداول (`teacher_staff`, `devices`, `refresh_tokens`, `otp_challenges`, `course_sections`, `video_assets`, `lesson_attachments`, `learning_paths`, `enrollments`, `activation_code_batches`, `questions`, `exam_attempts`).
- **كيانات `BIGINT IDENTITY`:** تستخدم `@Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;`.

---

## 3. كتالوج الفهارس الكامل ومبرراتها (Complete Index Catalog)

> **قاعدة ذهبية (ص 45 من المرجع):** كل فهرس يسرّع القراءة لكنه يبطئ الكتابة ويزيد الحجم؛ لذلك **لا نضيف فهرساً إلا لاستعلام إنتاجي حقيقي مبرر**، ونستفيد من **قاعدة البادئة اليسرى (Leftmost Prefix Rule)** لتفادي الفهارس المكررة.

### 3.1 الفهارس الفريدة والفريدة الوظيفية والجزئية (Unique & Defense-in-Depth Indexes)

| # | الجدول | اسم الفهرس / القيد | الأعمدة والشرط | الغرض والاستعلام المخدوم |
|---|---|---|---|---|
| 1 | `users` | `ux_users_phone` | `(phone)` | منع تكرار رقم الموبايل + دخول سريع (`POST /auth/login`) |
| 2 | `users` | `ux_users_email` | `(lower(email)) WHERE email IS NOT NULL` | فهرس وظيفي جزئي يمنع تكرار البريد باختلاف الأحرف ويستثني `NULL` |
| 3 | `teacher_profiles` | `ux_teacher_slug` | `(slug)` | استعراض صفحة الأستاذ (`/teachers/{slug}`) ومنع تعارض الروابط |
| 4 | `teacher_staff` | `teacher_staff_staff_user_id_key` | `(staff_user_id)` | **قيد `BR-03`**: المساعد مرتبط بأستاذ واحد فقط + استخراج `teacher_id` للمساعد عند تسجيل الدخول |
| 5 | `devices` | `devices_user_id_fingerprint_hash_key` | `(user_id, fingerprint_hash)` | منع تكرار نفس الجهاز + يغطي بـ Leftmost Prefix استعلام أجهزة المستخدم `WHERE user_id = ?` |
| 6 | `refresh_tokens` | `refresh_tokens_token_hash_key` | `(token_hash)` | البحث الفوري عن توكن التجديد عند `POST /auth/refresh` |
| 7 | `courses` | `ux_course_slug` | `(teacher_id, slug)` | تفرد رابط الكورس داخل مساحة كل أستاذ فقط |
| 8 | `video_assets` | `video_assets_provider_provider_video_id_key` | `(provider, provider_video_id)` | منع تكرار تسجيل نفس الفيديو + معالجة Webhooks من المزود بسرعة |
| 9 | `enrollments` | `ux_enrollment` | `(student_id, course_id)` | منع الاشتراك المكرر تحت التزامن + يغطي بـ Leftmost Prefix استعلام `GET /me/enrollments` (`WHERE student_id = ?`) |
| 10 | `activation_codes` | `activation_codes_code_hash_key` | `(code_hash)` | **استهلاك الكود الذرّي (`BR-05`)**: وصول مباشر في O(log N) لجملة `UPDATE ... WHERE code_hash = :hash` |
| 11 | `exam_attempts` | `ux_attempt_no` | `(exam_id, student_id, attempt_no)` | فرض تسلسل المحاولات وعدم تكرار رقم المحاولة + يغطي استعلامات تقارير امتحان محدد (`exam_id`) |
| 12 | `exam_attempts` | `ux_attempt_one_active` | `(exam_id, student_id) WHERE status = 'IN_PROGRESS'` | **فهرس فريد جزئي (`BR-08`)**: يمنع وجود محاولتين جاريتين لنفس الطالب في نفس الامتحان على مستوى DB |
| 13 | `attempt_answers` | `ux_answer` | `(attempt_id, exam_question_id)` | إجابة واحدة لكل سؤال في المحاولة + يغطي استرجاع كل إجابات المحاولة (`WHERE attempt_id = ?`) |

### 3.2 الفهارس الجزئية عالية الكفاءة (Partial Indexes)

| # | الجدول | اسم الفهرس | الأعمدة والشرط | لماذا جزئي؟ (أثر الأداء والحجم) |
|---|---|---|---|---|
| 1 | `courses` | `ix_courses_listing` | `(grade_level, published_at DESC) WHERE status = 'PUBLISHED'` | يخدم تصفح الكورسات للطلاب بالصف مرتبة بالأحدث دون مسح المسودات أو المؤرشف |
| 2 | `lessons` | `ix_lessons_review` | `(course_id) WHERE status = 'PENDING_REVIEW'` | صغير جداً؛ يخدم طابور مراجعة الأستاذ للدروس المعلّقة فقط |
| 3 | `questions` | `ix_questions_teacher` | `(teacher_id, topic) WHERE status = 'ACTIVE'` | يخدم بحث بنك أسئلة الأستاذ مع استبعاد الأسئلة المؤرشفة |
| 4 | `exams` | `ix_exams_lesson` | `(lesson_id) WHERE lesson_id IS NOT NULL` | يربط الواجب/الامتحان بدرس محدد دون فهرسة الامتحانات الشاملة (`NULL`) |
| 5 | `exams` | `ix_exams_window` | `(starts_at, ends_at) WHERE status = 'PUBLISHED'` | يخدم قائمة الامتحانات المفتوحة/القادمة دون المسودات |
| 6 | `exam_attempts` | `ix_attempt_deadline` | `(deadline_at) WHERE status = 'IN_PROGRESS'` | **حاسم للأداء:** مهمة التسليم الآلي (كل دقيقة) تفحص فقط مئات المحاولات الجارية لا ملايين المحاولات القديمة |
| 7 | `exam_attempts` | `ix_attempt_grading` | `(exam_id, submitted_at) WHERE status = 'PENDING_MANUAL'` | يخدم طابور التصحيح اليدوي للمقالي مرتباً بالأقدم تسليماً (FIFO) |
| 8 | `attempt_answers` | `ix_answers_ungraded` | `(attempt_id) WHERE score IS NULL` | فحص سريع للتحقق هل ما زال في المحاولة أسئلة مقالية لم تُصحح لتحويلها إلى `GRADED` |
| 9 | `notifications` | `ix_notif_unread` | `(user_id) WHERE read_at IS NULL` | يجعل عدّاد الجرس (`COUNT(*)`) فائق السرعة دون مسح الإشعارات المقروءة |

### 3.3 الفهارس المركبة والقياسية (Composite & Standard B-Tree Indexes)

| # | الجدول | اسم الفهرس | الأعمدة | الاستعلام المخدوم وتجنّب الـ `Sort` |
|---|---|---|---|---|
| 1 | `users` | `ix_users_role_status` | `(role, status)` | لوحة الإدارة والدعم لتصفية الحسابات حسب الدور والحالة |
| 2 | `teacher_staff` | `ix_staff_teacher` | `(teacher_id)` | قائمة مساعدي الأستاذ في مساحة عمله |
| 3 | `refresh_tokens` | `ix_refresh_user` | `(user_id)` | إبطال جميع توكنات المستخدم عند الخروج أو تغيير الجهاز (`D-013`) |
| 4 | `refresh_tokens` | `ix_refresh_family` | `(family_id)` | إبطال سلسلة التجديد كاملة عند اكتشاف Token Reuse |
| 5 | `refresh_tokens` | `ix_refresh_expiry` | `(expires_at)` | مهمة التنظيف اليومية لحذف التوكنات المنتهية |
| 6 | `otp_challenges` | `ix_otp_phone_created` | `(phone, created_at DESC)` | جلب أحدث رمز OTP للرقم وحساب معدل الإرسال (Rate Limit) بدون فرز |
| 7 | `courses` | `ix_courses_teacher_status` | `(teacher_id, status)` | لوحة تحكم الأستاذ لتصفح كورساته (مسودة/معلق/منشور) |
| 8 | `course_sections` | `ix_sections_course` | `(course_id, sort_order)` | جلب أقسام الكورس مرتبة بدون عملية `Sort` |
| 9 | `video_assets` | `ix_video_teacher` | `(teacher_id, created_at DESC)` | مكتبة فيديوهات الأستاذ مرتبة بالأحدث |
| 10 | `lessons` | `ix_lessons_course` | `(course_id, section_id, sort_order)` | هيكل دروس الكورس مرتباً بالكامل دون `Sort` |
| 11 | `lesson_attachments` | `ix_attach_lesson` | `(lesson_id)` | مرفقات الدرس (PDFs) |
| 12 | `learning_paths` | `ix_paths_teacher` | `(teacher_id, status)` | مسارات الأستاذ حسب الحالة |
| 13 | `enrollments` | `ix_enroll_course` | `(course_id, status)` | قائمة الطلاب المشتركين في كورس للأستاذ وتقاريره (`T-07`) |
| 14 | `activation_code_batches` | `ix_batches_teacher` | `(teacher_id, created_at DESC)` | سجل دفعات الأكواد للأستاذ |
| 15 | `activation_codes` | `ix_codes_batch` | `(batch_id, status)` | إحصاء الأكواد الجديدة/المستخدمة/الملغاة لكل دفعة وتصديرها |
| 16 | `lesson_progress` | `ix_progress_lesson` | `(lesson_id)` | تقارير نسب المشاهدة لدرس محدد (`T-08`)؛ بينما استعلامات الطالب يغطيها PK `(student_id, lesson_id)` |
| 17 | `question_options` | `ix_qoptions_question` | `(question_id, sort_order)` | جلب اختيارات سؤال البنك مرتبة |
| 18 | `exams` | `ix_exams_course` | `(course_id, status)` | امتحانات وواجبات الكورس في لوحة الأستاذ والطالب |
| 19 | `exam_questions` | `ix_examq_exam` | `(exam_id, sort_order)` | تحميل أسئلة الامتحان المجمّدة بالترتيب |
| 20 | `exam_question_options` | `ix_examopt_question` | `(exam_question_id, sort_order)` | تحميل اختيارات سؤال الامتحان بالترتيب |
| 21 | `exam_attempts` | `ix_attempt_student` | `(student_id, started_at DESC)` | صفحة «نتائجي» ومحاولات الطالب مرتبة بالأحدث |
| 22 | `content_reviews` | `ix_reviews_entity` | `(entity_type, entity_id, created_at DESC)` | سجل تاريخ مراجعات كورس/درس/امتحان |
| 23 | `notifications` | `ix_notif_user` | `(user_id, created_at DESC)` | قائمة إشعارات المستخدم مرتبة بالأحدث (يدعم Keyset Pagination) |
| 24 | `audit_log` | `ix_audit_actor` | `(actor_id, created_at DESC)` | تدقيق أنشطة مستخدم معين |
| 25 | `audit_log` | `ix_audit_entity` | `(entity_type, entity_id, created_at DESC)` | تدقيق تاريخ التغييرات على كيان معين (مثل تعديل درجة) |

### 3.4 مراجعة تغطية الفهارس (Gap & Leftmost-Prefix Audit)
تم فحص كل استعلام أساسي في كتالوج الـ API (`final.pdf` ص 50) وتبين:
- `GET /me/enrollments`: مغطّى بـ Leftmost Prefix لفهرس `ux_enrollment (student_id, course_id)` — لا نحتاج فهرساً مكرراً على `(student_id)`.
- `GET /attempts/{id}` و`PATCH /attempts/{id}/answers`: وصول مباشر بـ PK `exam_attempts(id)` (UUIDv7) + تحديث `answers_draft` على نفس الصفحة عبر `fillfactor = 80` (**HOT Update** دون تعديل أي فهرس!).
- **نقطة مراقبة لاحقة (`D-014`):** إذا تم تفعيل عمود `last_seen_at` في `V004` (`DB-007`) لفرض مهلة انقطاع 60 ثانية من القاعدة (وليس Redis فقط)، يُضاف فهرس جزئي `(last_seen_at) WHERE status = 'IN_PROGRESS'` أو يُدمج ضمن مهمة التسليم الآلي.
- **نقطة مراقبة `otp_challenges` Cleanup:** مهمة التنظيف اليومية ستمسح حسب `expires_at`؛ وبما أن حجم `otp_challenges` صغير ومُنظّف يومياً لا يلزم فهرس إضافي حالياً، ويُراقب بـ `pg_stat_statements`.

---

## 4. استراتيجية النمو والتقسيم وضبط الأداء (Scaling & Tuning)

| الجدول | نمط النمو | الضبط في MVP (`V006`) | التوسع المستقبلي (عند تجاوز عشرات الملايين) |
|---|---|---|---|
| `exam_attempts` | ملايين الصفوف + تحديثات `answers_draft` كثيفة أثناء الامتحان | `fillfactor = 80` + `autovacuum_vacuum_scale_factor = 0.02` + 4 فهارس جزئية | `PARTITION BY RANGE (started_at)` + أرشفة بعد 6 أشهر (`D-012`) |
| `attempt_answers` | الأكبر حجماً (~30× المحاولات) | `BIGINT IDENTITY` + `BIGINT[]` + فهرس جزئي `WHERE score IS NULL` + تفريغ اختياري لـ `answers_draft` بعد التسليم | `PARTITION BY RANGE` بالتاريخ تبعاً للمحاولة |
| `audit_log` | Append-only مستمر | `BIGINT IDENTITY` + صلاحيات `INSERT/SELECT` فقط للتطبيق | تقسيم شهري (`PARTITION BY RANGE (created_at)`) + نقل للأرشيف البارد |
| `refresh_tokens` / `otp_challenges` | بيانات مؤقتة | مهمة تنظيف يومية تحذف المنتهي | — |
| `notifications` | متنامٍ | فهرس جزئي لغير المقروء + حذف المقروء الأقدم من 90 يوماً | — |

---

## 5. خطة التحقق بـ `EXPLAIN (ANALYZE, BUFFERS)`

تم إعداد سكريبت التحقق الجاهز للتنفيذ في:
- [`docs/sql/db002_explain_verification.sql`](sql/db002_explain_verification.sql)

يغطي السكريبت **9 استعلامات إنتاجية حرجة**:
1. تصفح الكورسات المنشورة لصف دراسي (`ix_courses_listing` — Index Scan، بلا Sort).
2. جلب دروس الكورس مرتبة (`ix_lessons_course` — Index Scan، بلا Sort).
3. طابور مراجعة الأستاذ (`ix_lessons_review` — Partial Index Scan).
4. الاستهلاك الذرّي لكود التفعيل (`activation_codes_code_hash_key` — Index Scan).
5. مهمة التسليم الآلي بـ `FOR UPDATE SKIP LOCKED` (`ix_attempt_deadline` — Partial Index Scan).
6. طابور التصحيح اليدوي (`ix_attempt_grading` — Partial Index Scan).
7. صفحة «نتائجي» للطالب (`ix_attempt_student` — Index Scan، بلا Sort).
8. فحص الإجابات غير المصححة (`ix_answers_ungraded` — Partial Index Only Scan).
9. عدّاد الإشعارات غير المقروءة (`ix_notif_unread` — Partial Index Only Scan).

### حالة تنفيذ `EXPLAIN ANALYZE` الفعلي (بصدق وشفافية):
- **الحالة الحالية:** لم يُشغَّل `EXPLAIN (ANALYZE, BUFFERS)` فعلياً بعد لسببين موضوعيين:
  1. ملفات الترحيل `V001`–`V006` لم تُنشأ بعد (مقررة في المهام التالية `DB-003` حتى `DB-009`).
  2. محرك `Docker Desktop` متوقف حالياً على الجهاز المحلي (`docker info` أرجع Exit Code 1) ولا يوجد خادم PostgreSQL محلي يعمل.
- **نقطة الإغلاق الفعلية:** سيُشغّل السكريبت `docs/sql/db002_explain_verification.sql` على PostgreSQL 18 (مع بيانات اختبار حجمية عبر `generate_series` وتفعيل `pg_stat_statements`) فور تطبيق `V001`–`V006` في **`DB-009` / `DB-011`** وتوثيق مخرجات `EXPLAIN (ANALYZE, BUFFERS)` الفعلية.
