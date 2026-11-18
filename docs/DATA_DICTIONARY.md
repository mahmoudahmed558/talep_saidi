# قاموس بيانات منصة طالب صعيدي (Data Dictionary — DB-001)

- **المهمة:** `DB-001` — تحويل ERD إلى قاموس بيانات
- **المرحلة:** Sprint 0 / MVP (`03_DATABASE`)
- **المصدر المرجعي:** `final.pdf` (ص 41–48، ص 134–143) + `docs/PRODUCT_DISCOVERY_DECISIONS.md` + `DECISION_LOG.md` (`D-001`–`D-014`)
- **محرك قاعدة البيانات المستهدف:** PostgreSQL 18 (مع توثيق التوافق مع PostgreSQL 17 في `DB-002` و`DB-011`)
- **إجمالي الجداول:** **30 جدولاً** موزعة على **6 ملفات ترحيل (`V001`–`V006`)** و**11 موديول عمل**

---

## 1. المبادئ الحاكمة للـ Schema (Schema Design Principles)

1. **القيود في قاعدة البيانات أولاً (Defense in Depth):** جميع القواعد الحرجة (`NOT NULL`, `UNIQUE`, `CHECK`, `FK`, Partial Unique Indexes, Triggers) تُفرض في PostgreSQL مباشرة وليس في Java فقط.
2. **المعرفات (Identifiers):**
   - `UUID` (استراتيجية **UUIDv7** مرتبة زمنياً — تفصيلها في `docs/UUID_AND_INDEX_STRATEGY.md`) للكيانات الظاهرة في الـ API لمنع التخمين وكشف الأحجام.
   - `BIGINT GENERATED ALWAYS AS IDENTITY` للجداول الداخلية عالية الحجم وسجلات التدقيق والإشعارات.
   - مفاتيح مركبة (`Composite PK`) لجداول الربط النقية.
3. **التوقيتات (Timestamps):** دائماً `TIMESTAMPTZ` مخزنة بتوقيت **UTC** (`DEFAULT now()`), ويتم التحويل لتوقيت القاهرة (`Africa/Cairo`) في الواجهة فقط. الاستثناء الوحيد هو جدول مكتبة `shedlock` القياسي الذي يستخدم `TIMESTAMP(3)`.
4. **الحالات والأنواع (Enums):** استخدام `VARCHAR(n) + CHECK (...)` بدلاً من `PostgreSQL ENUM` لسهولة التطوير بدون إعادة بناء الأنواع وتوافقه المباشر مع `@Enumerated(EnumType.STRING)`.
5. **المبالغ والدرجات:**
   - الأسعار دائماً أعداد صحيحة بالقروش (`price_minor INT CHECK (price_minor >= 0)`).
   - الدرجات دائماً عشرية دقيقة (`NUMERIC(6,2)` للسؤال، `NUMERIC(7,2)` للامتحان/المحاولة) بدون `FLOAT/DOUBLE` مطلقاً.
6. **عزل المستأجرين (Multi-Tenant Isolation):** كل أستاذ يمثل Tenant مستقلاً (`teacher_id` يشير إلى `teacher_profiles.user_id`). في طبقة الكود (Modular Monolith)، لا يستورد أي موديول `Entity` أو `Repository` من موديول آخر، بل يحمل الـ `UUID` المرجعي بينما تحمي الـ Foreign Keys سلامة البيانات داخل PostgreSQL.
7. **الحذف المنطقي والاحتفاظ بالبيانات (BR-13 & D-012):**
   - المحتوى التعليمي والامتحانات المرتبطة بطلاب أو نتائج يُحذف منطقياً فقط (`status = 'ARCHIVED'` أو `'DELETED'`).
   - البيانات المؤقتة (`refresh_tokens`, `otp_challenges`, الإشعارات المقروءة الأقدم من 90 يوماً) تُحذف فعلياً بمهام تنظيف مجدولة.
   - طبقاً لقرار `D-012` (قانون حماية البيانات الشخصية المصري 151/2020): أرشفة 6 أشهر بعد انتهاء العام الدراسي، وحذف فوري/إخفاء كامل للبيانات الشخصية (`PII`) عند طلب الطالب حذف حسابه.
8. **القفل المتفائل (Optimistic Locking):** عمود `version BIGINT NOT NULL DEFAULT 0` في الجداول المعرّضة للتعديل المتزامن (`users`, `courses`, `lessons`, `learning_paths`, `exams`, `exam_attempts`).

---

## 2. ملخص ملكية الجداول على الموديولات والترحيلات (Table Ownership Map)

| Migration | الجدول | الموديول المالك | نوع PK | نطاق العزل (Tenant Scope) | سياسة الحذف |
|---|---|---|---|---|---|
| `V001` | `users` | `identity` | `UUID` | مستوى المنصة (Global) | Soft (`status='DELETED'`) + مسح PII فوري عند طلب الطالب (`D-012`) |
| `V001` | `student_profiles` | `identity` | `UUID` (Shared PK) | مستوى المنصة (حساب طالب موحد) | مسح PII فوري عند حذف الحساب (`D-012`) |
| `V001` | `teacher_profiles` | `teacherspace` | `UUID` (Shared PK) | الجذر الأساسي للـ Tenant (`user_id`) | Soft (`status='SUSPENDED'`) |
| `V001` | `teacher_staff` | `teacherspace` | `UUID` | `teacher_id` (`staff_user_id` فريد — `BR-03`) | Soft (`status='SUSPENDED'`) |
| `V001` | `staff_permissions` | `teacherspace` | Composite `(staff_id, permission)` | عبر `teacher_staff.teacher_id` | Hard Delete (`ON DELETE CASCADE` من `teacher_staff` أو سحب الصلاحية) |
| `V001` | `devices` | `identity` | `UUID` | `user_id` | Soft (`status='REVOKED'`) + Hard Delete عند حذف الحساب |
| `V001` | `refresh_tokens` | `identity` | `UUID` | `user_id` | Revoke (`revoked_at`) + Hard Delete دوري للمنتهي |
| `V001` | `otp_challenges` | `identity` | `UUID` | `phone` | Consume (`consumed_at`) + Hard Delete دوري للمنتهي |
| `V002` | `courses` | `catalog` | `UUID` | `teacher_id` | Soft (`status='ARCHIVED'`) — `BR-13` |
| `V002` | `course_sections` | `catalog` | `UUID` | عبر `courses.teacher_id` | Hard Delete فقط لو فارغ؛ وإلا يبقى تحت أرشفة الكورس |
| `V002` | `video_assets` | `media` | `UUID` | `teacher_id` | Soft/Retention عند الارتباط بدرس؛ تنظيف الأصول اليتيمة |
| `V002` | `lessons` | `catalog` | `UUID` | عبر `courses.teacher_id` | Soft (`status='ARCHIVED'`) — `BR-13` |
| `V002` | `lesson_attachments` | `media` | `UUID` | عبر `lessons -> courses.teacher_id` | Hard Delete للربط مع حذف مؤجل من Object Storage |
| `V002` | `learning_paths` | `catalog` | `UUID` | `teacher_id` | Soft (`status='ARCHIVED'`) — `BR-13` |
| `V002` | `learning_path_courses` | `catalog` | Composite `(path_id, course_id)` | عبر `learning_paths.teacher_id` | Hard Delete (`ON DELETE CASCADE` من `learning_paths`) |
| `V003` | `enrollments` | `enrollment` | `UUID` | عبر `courses.teacher_id` + `student_id` | Soft (`status='SUSPENDED'/'EXPIRED'`) |
| `V003` | `activation_code_batches` | `enrollment` | `UUID` | `teacher_id` + `course_id` | لا يُحذف (مرجع تدقيقي مالي/تشغيلي) |
| `V003` | `activation_codes` | `enrollment` | `BIGINT IDENTITY` | عبر `activation_code_batches.teacher_id` | Soft (`status='REVOKED'`)، لا يُحذف بعد الاستخدام |
| `V003` | `lesson_progress` | `learning` | Composite `(student_id, lesson_id)` | عبر `lessons -> courses.teacher_id` + `student_id` | أرشفة 6 شهور ثم تنظيف/مسح عند طلب الطالب (`D-012`) |
| `V004` | `questions` | `assessment` | `UUID` | `teacher_id` | Soft (`status='ARCHIVED'`) |
| `V004` | `question_options` | `assessment` | `BIGINT IDENTITY` | عبر `questions.teacher_id` | `ON DELETE CASCADE` من `questions` (للأسئلة غير المنشورة فقط) |
| `V004` | `exams` | `assessment` | `UUID` | `teacher_id` + `course_id` | Soft (`status='ARCHIVED'`) — `BR-13` |
| `V004` | `exam_questions` | `assessment` | `BIGINT IDENTITY` | عبر `exams.teacher_id` | **مجمّد بـ Trigger بعد النشر (`V006` / `BR-07`)**؛ `ON DELETE CASCADE` لمسودات فقط |
| `V004` | `exam_question_options` | `assessment` | `BIGINT IDENTITY` | عبر `exam_questions -> exams.teacher_id` | **مجمّد بـ Trigger بعد النشر (`V006` / `BR-07`)**؛ `ON DELETE CASCADE` لمسودات فقط |
| `V004` | `exam_attempts` | `assessment` | `UUID` | عبر `exams.teacher_id` + `student_id` | لا يُحذف؛ أرشفة بعد 6 شهور (`D-012`) |
| `V004` | `attempt_answers` | `grading` / `assessment` | `BIGINT IDENTITY` | عبر `exam_attempts -> exams.teacher_id` | لا يُحذف؛ مرتبط بـ `exam_attempts` (`ON DELETE CASCADE`) |
| `V005` | `content_reviews` | `review` | `BIGINT IDENTITY` | عبر `entity_type + entity_id` (سجل مراجعة الأستاذ) | Append-only (لا يُحذف) |
| `V005` | `notifications` | `notification` | `BIGINT IDENTITY` | `user_id` | Hard Delete للمقروء الأقدم من 90 يوماً |
| `V005` | `audit_log` | `audit` | `BIGINT IDENTITY` | `actor_id` / `entity_type` | **Append-only صارم** (حساب التطبيق يملك `INSERT` + `SELECT` فقط) |
| `V005` | `shedlock` | `common` (Platform) | `VARCHAR(64)` | مستوى المنصة (Distributed Lock) | تُدار تلقائياً بواسطة مكتبة ShedLock |

---

## 3. قاموس البيانات التفصيلي (Detailed Data Dictionary)

---

### الحزمة الأولى: `V001__identity.sql` — الهوية والمستخدمون ومساحة الأستاذ (`identity` + `teacherspace`)

#### 3.1 جدول `users`
- **الموديول المالك:** `identity`
- **الغرض:** جدول موحد لكل مستخدمي المنصة (طالب، أستاذ، مساعد، دعم، أدمن) لتوحيد بوابة المصادقة ومنع تكرار رقم الهاتف.
- **سياسة الحذف:** منطقي (`status = 'DELETED'`)، وعند طلب الطالب حذف حسابه (`D-012`) تُمسح/تُعمّى بياناته الشخصية (`phone`, `email`, `full_name`) فوراً.

| العمود | النوع | Nullable | Default | القيود (PK/FK/Unique/Check) | المعنى والوصف |
|---|---|---|---|---|---|
| `id` | `UUID` | `NOT NULL` | `uuidv7()` (PG18) / `gen_random_uuid()` | `PRIMARY KEY` | المعرّف الفريد للمستخدم |
| `phone` | `VARCHAR(20)` | `NOT NULL` | — | `UNIQUE` (`ux_users_phone`) | رقم الموبايل بصيغة موحدة E.164 (مفتاح الدخول الأساسي — `D-006`) |
| `email` | `VARCHAR(254)` | `NULL` | — | `UNIQUE` جزئي غير حساس لحالة الأحرف (`ux_users_email`) | البريد الإلكتروني (اختياري، يدعم أيضاً مسار بديل OTP عبر SMTP — `D-004`) |
| `password_hash` | `VARCHAR(100)` | `NOT NULL` | — | — | بصمة كلمة المرور مشفرة بـ BCrypt (`D-006`) |
| `full_name` | `VARCHAR(120)` | `NOT NULL` | — | — | الاسم الكامل للمستخدم |
| `role` | `VARCHAR(20)` | `NOT NULL` | — | `CHECK (role IN ('SUPER_ADMIN','SUPPORT','TEACHER','MODERATOR','STUDENT','PARENT'))` | الدور الأساسي (`PARENT` محجوز في الـ Schema ومؤجل وظيفياً لـ `M2` — `D-011`) |
| `status` | `VARCHAR(20)` | `NOT NULL` | `'PENDING'` | `CHECK (status IN ('PENDING','ACTIVE','SUSPENDED','DELETED'))` | حالة الحساب (`PENDING` قبل تأكيد OTP) |
| `phone_verified_at` | `TIMESTAMPTZ` | `NULL` | — | — | لحظة توثيق رقم الموبايل عبر OTP |
| `failed_login_count` | `INT` | `NOT NULL` | `0` | — | عداد محاولات الدخول الفاشلة المتتالية للحماية من التخمين |
| `locked_until` | `TIMESTAMPTZ` | `NULL` | — | — | وقت انتهاء القفل المؤقت بعد تجاوز محاولات الدخول الفاشلة |
| `active_session_id` | `UUID` | `NULL` | — | — | معرّف الجلسة النشطة الوحيدة (نسخة احتياطية لـ Redis `taleb:session:` — `D-013`) |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` | `now()` | — | وقت إنشاء الحساب (UTC) |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL` | `now()` | — | وقت آخر تحديث (UTC) |
| `version` | `BIGINT` | `NOT NULL` | `0` | Optimistic Lock (`@Version`) | رقم الإصدار لمنع تعارض التحديثات |

- **الفهارس:**
  - `ux_users_phone` (`UNIQUE` على `(phone)`)
  - `ux_users_email` (`UNIQUE` جزئي على `(lower(email)) WHERE email IS NOT NULL`)
  - `ix_users_role_status` (مركب على `(role, status)`)

---

#### 3.2 جدول `student_profiles`
- **الموديول المالك:** `identity`
- **الغرض:** البيانات الدراسية والجغرافية الإضافية لحساب الطالب (علاقة `1:1` مع `users`).
- **سياسة الحذف:** تُمسح بياناته الشخصية فوراً عند طلب الطالب حذف الحساب (`D-012`).

| العمود | النوع | Nullable | Default | القيود (PK/FK/Unique/Check) | المعنى والوصف |
|---|---|---|---|---|---|
| `user_id` | `UUID` | `NOT NULL` | — | `PRIMARY KEY`, `FK -> users(id)` | معرّف الطالب (Shared PK) |
| `grade_level` | `VARCHAR(20)` | `NOT NULL` | — | `CHECK (grade_level IN ('SEC_1','SEC_2','SEC_3'))` | الصف الدراسي: أولى / تانية / تالتة ثانوي فقط (`D-007`) |
| `governorate` | `VARCHAR(40)` | `NOT NULL` | — | — | المحافظة (جميع محافظات مصر مع أولوية فرز محافظات الصعيد — `D-007`) |
| `parent_phone` | `VARCHAR(20)` | `NULL` | — | — | رقم هاتف ولي الأمر (اختياري؛ جاهز لـ `M2`) |

---

#### 3.3 جدول `teacher_profiles`
- **الموديول المالك:** `teacherspace`
- **الغرض:** الجذر التعريفي لكل مساحة عمل أستاذ (**Tenant Root**) وحدود الاستخدام المخصصة له من الإدارة.
- **سياسة الحذف:** إيقاف منطقي فقط (`status = 'SUSPENDED'`).

| العمود | النوع | Nullable | Default | القيود (PK/FK/Unique/Check) | المعنى والوصف |
|---|---|---|---|---|---|
| `user_id` | `UUID` | `NOT NULL` | — | `PRIMARY KEY`, `FK -> users(id)` | معرّف الأستاذ (= `teacher_id` في باقي الجداول) |
| `display_name` | `VARCHAR(120)` | `NOT NULL` | — | — | الاسم المعروض للطلاب (مثل: أ/ محمود الصعيدي) |
| `slug` | `VARCHAR(80)` | `NOT NULL` | — | `UNIQUE` (`ux_teacher_slug`) | الرابط الصديق الفريد للأستاذ (`/teachers/{slug}`) |
| `subject` | `VARCHAR(60)` | `NOT NULL` | — | — | المادة الدراسية (جميع مواد الثانوية العامة — `D-007`) |
| `bio` | `TEXT` | `NULL` | — | — | نبذة تعريفية عن الأستاذ |
| `status` | `VARCHAR(20)` | `NOT NULL` | `'ACTIVE'` | `CHECK (status IN ('ACTIVE','SUSPENDED'))` | حالة مساحة الأستاذ |
| `max_students` | `INT` | `NOT NULL` | `20000` | `CHECK (max_students > 0)` | الحد الأقصى لعدد الطلاب المسموح به للأستاذ (`A-01`) |
| `max_staff` | `INT` | `NOT NULL` | `10` | `CHECK (max_staff >= 0)` | الحد الأقصى لعدد المساعدين (`A-01`) |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` | `now()` | — | وقت إنشاء مساحة الأستاذ |

- **الفهارس:** `ux_teacher_slug` (`UNIQUE` على `(slug)`).

---

#### 3.4 جدول `teacher_staff`
- **الموديول المالك:** `teacherspace`
- **الغرض:** ربط المساعد (`MODERATOR`) بأستاذ واحد فقط حصراً (**`BR-03`**).
- **سياسة الحذف:** إيقاف منطقي (`status = 'SUSPENDED'`).

| العمود | النوع | Nullable | Default | القيود (PK/FK/Unique/Check) | المعنى والوصف |
|---|---|---|---|---|---|
| `id` | `UUID` | `NOT NULL` | `uuidv7()` / `gen_random_uuid()` | `PRIMARY KEY` | معرّف سجل العضوية |
| `teacher_id` | `UUID` | `NOT NULL` | — | `FK -> teacher_profiles(user_id)` | معرّف الأستاذ المالك للـ Tenant |
| `staff_user_id` | `UUID` | `NOT NULL` | — | `UNIQUE`, `FK -> users(id)` | معرّف حساب المساعد؛ قيد `UNIQUE` يمنع تبعيته لأكثر من أستاذ (`BR-03`) |
| `status` | `VARCHAR(20)` | `NOT NULL` | `'ACTIVE'` | `CHECK (status IN ('ACTIVE','SUSPENDED'))` | حالة تفعيل المساعد |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` | `now()` | — | وقت الإضافة |

- **الفهارس:** `ix_staff_teacher` على `(teacher_id)` + قيد الفهرس الفريد التلقائي على `(staff_user_id)`.

---

#### 3.5 جدول `staff_permissions`
- **الموديول المالك:** `teacherspace`
- **الغرض:** الصلاحيات الدقيقة الممنوحة لكل مساعد على شكل صفوف مرنة (لا تشمل أبداً صلاحية النشر المباشر — `BR-02` / `M-07`).
- **سياسة الحذف:** حذف فعلي عند تعديل الصلاحيات أو عبر `ON DELETE CASCADE` من `teacher_staff`.

| العمود | النوع | Nullable | Default | القيود (PK/FK/Unique/Check) | المعنى والوصف |
|---|---|---|---|---|---|
| `staff_id` | `UUID` | `NOT NULL` | — | `PK (1)`, `FK -> teacher_staff(id) ON DELETE CASCADE` | معرّف سجل المساعد |
| `permission` | `VARCHAR(50)` | `NOT NULL` | — | `PK (2)` | كود الصلاحية (مثل `CONTENT_DRAFT`, `MEDIA_UPLOAD`, `QUESTION_EDIT`, `ESSAY_GRADE`) |

---

#### 3.6 جدول `devices`
- **الموديول المالك:** `identity`
- **الغرض:** تتبع بصمات الأجهزة المسجلة للمستخدم (`SHA-256` Hash بدون PII) لدعم متابعة الجلسات والدعم الفني (`BR-04`, `D-013`, `A-05`).
- **سياسة الحذف:** منطقي (`status = 'REVOKED'`)، وحذف فعلي عند حذف الحساب (`D-012`).

| العمود | النوع | Nullable | Default | القيود (PK/FK/Unique/Check) | المعنى والوصف |
|---|---|---|---|---|---|
| `id` | `UUID` | `NOT NULL` | `uuidv7()` / `gen_random_uuid()` | `PRIMARY KEY` | معرّف الجهاز |
| `user_id` | `UUID` | `NOT NULL` | — | `FK -> users(id)`, `UNIQUE(user_id, fingerprint_hash)` | معرّف المستخدم المالك |
| `fingerprint_hash` | `CHAR(64)` | `NOT NULL` | — | `UNIQUE(user_id, fingerprint_hash)` | بصمة الجهاز المجزأة (Hex SHA-256) |
| `label` | `VARCHAR(100)` | `NULL` | — | — | وصف مختصر للجهاز/المتصفح (مثل Chrome on Android) |
| `status` | `VARCHAR(20)` | `NOT NULL` | `'ACTIVE'` | `CHECK (status IN ('ACTIVE','REVOKED'))` | حالة الجهاز |
| `first_seen_at` | `TIMESTAMPTZ` | `NOT NULL` | `now()` | — | أول تسجيل دخول من هذا الجهاز |
| `last_seen_at` | `TIMESTAMPTZ` | `NOT NULL` | `now()` | — | آخر نشاط من هذا الجهاز |

---

#### 3.7 جدول `refresh_tokens`
- **الموديول المالك:** `identity`
- **الغرض:** إدارة توكنات التجديد مع التدوير واكتشاف إعادة الاستخدام/السرقة (`Token Family Rotation`).
- **سياسة الحذف:** إبطال عبر `revoked_at` ثم حذف فعلي دوري (`Cleanup Job`) للرموز المنتهية.

| العمود | النوع | Nullable | Default | القيود (PK/FK/Unique/Check) | المعنى والوصف |
|---|---|---|---|---|---|
| `id` | `UUID` | `NOT NULL` | `uuidv7()` / `gen_random_uuid()` | `PRIMARY KEY` | معرّف التوكن |
| `user_id` | `UUID` | `NOT NULL` | — | `FK -> users(id)` | صاحب التوكن |
| `family_id` | `UUID` | `NOT NULL` | — | — | معرّف سلسلة التجديد لاكتشاف Token Reuse وإبطال السلسلة كاملة |
| `device_id` | `UUID` | `NULL` | — | `FK -> devices(id)` | الجهاز المرتبط بالجلسة |
| `token_hash` | `CHAR(64)` | `NOT NULL` | — | `UNIQUE` | بصمة SHA-256 للتوكن (لا يُخزن التوكن النصي أبداً) |
| `expires_at` | `TIMESTAMPTZ` | `NOT NULL` | — | — | تاريخ انتهاء الصلاحية |
| `used_at` | `TIMESTAMPTZ` | `NULL` | — | — | لحظة استخدام التوكن لتوليد توكن جديد (التدوير) |
| `revoked_at` | `TIMESTAMPTZ` | `NULL` | — | — | لحظة الإلغاء (خروج، دخول جهاز آخر، أو اكتشاف سرقة) |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` | `now()` | — | وقت الإصدار |

- **الفهارس:** `ix_refresh_user (user_id)`، `ix_refresh_family (family_id)`، `ix_refresh_expiry (expires_at)`.

---

#### 3.8 جدول `otp_challenges`
- **الموديول المالك:** `identity`
- **الغرض:** حفظ تحديات رمز التحقق لمرة واحدة (`OTP`) مشفرة عند التسجيل واستعادة كلمة المرور (`D-004`, `D-006`).
- **سياسة الحذف:** استهلاك عبر `consumed_at` ثم حذف فعلي يومي للمنتهي.

| العمود | النوع | Nullable | Default | القيود (PK/FK/Unique/Check) | المعنى والوصف |
|---|---|---|---|---|---|
| `id` | `UUID` | `NOT NULL` | `uuidv7()` / `gen_random_uuid()` | `PRIMARY KEY` | معرّف التحدي |
| `phone` | `VARCHAR(20)` | `NOT NULL` | — | — | رقم الموبايل المستهدف |
| `purpose` | `VARCHAR(20)` | `NOT NULL` | — | `CHECK (purpose IN ('REGISTER','RESET_PASSWORD'))` | غرض رمز التحقق |
| `code_hash` | `CHAR(64)` | `NOT NULL` | — | — | بصمة HMAC/SHA-256 للرمز (لا يُخزن نصياً) |
| `attempts` | `INT` | `NOT NULL` | `0` | — | عدد محاولات الإدخال الخاطئة (لمنع التخمين) |
| `expires_at` | `TIMESTAMPTZ` | `NOT NULL` | — | — | وقت انتهاء صلاحية الرمز (قصير الأجل مثلاً 5 دقائق) |
| `consumed_at` | `TIMESTAMPTZ` | `NULL` | — | — | لحظة الاستخدام الناجح (يمنع إعادة الاستخدام) |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` | `now()` | — | وقت الإنشاء |

- **الفهارس:** `ix_otp_phone_created (phone, created_at DESC)`.

---

### الحزمة الثانية: `V002__catalog.sql` — الكتالوج والوسائط (`catalog` + `media`)

#### 3.9 جدول `courses`
- **الموديول المالك:** `catalog`
- **الغرض:** وحدة الاشتراك الأساسية (`PRD-005`) داخل مساحة الأستاذ مع دورة مراجعة ونشر صارمة (`BR-01`, `BR-02`).
- **سياسة الحذف:** منطقي (`status = 'ARCHIVED'`) — `BR-13`.

| العمود | النوع | Nullable | Default | القيود (PK/FK/Unique/Check) | المعنى والوصف |
|---|---|---|---|---|---|
| `id` | `UUID` | `NOT NULL` | `uuidv7()` / `gen_random_uuid()` | `PRIMARY KEY` | معرّف الكورس |
| `teacher_id` | `UUID` | `NOT NULL` | — | `FK -> teacher_profiles(user_id)` | الأستاذ المالك (Tenant ID) |
| `title` | `VARCHAR(200)` | `NOT NULL` | — | — | عنوان الكورس |
| `slug` | `VARCHAR(120)` | `NOT NULL` | — | `UNIQUE(teacher_id, slug)` (`ux_course_slug`) | الرابط الصديق داخل مساحة الأستاذ |
| `description` | `TEXT` | `NULL` | — | — | وصف الكورس |
| `grade_level` | `VARCHAR(20)` | `NOT NULL` | — | `CHECK (grade_level IN ('SEC_1','SEC_2','SEC_3'))` | الصف الدراسي المستهدف (`D-007`) |
| `cover_key` | `VARCHAR(300)` | `NULL` | — | — | مفتاح صورة الغلاف في Object Storage |
| `price_minor` | `INT` | `NOT NULL` | `0` | `CHECK (price_minor >= 0)` | السعر بالقروش (مثلاً 15000 = 150 جنيه) |
| `currency` | `CHAR(3)` | `NOT NULL` | `'EGP'` | — | رمز العملة ISO-4217 |
| `status` | `VARCHAR(20)` | `NOT NULL` | `'DRAFT'` | `CHECK (status IN ('DRAFT','PENDING_REVIEW','REJECTED','PUBLISHED','ARCHIVED'))` | حالة دورة النشر |
| `created_by` | `UUID` | `NOT NULL` | — | `FK -> users(id)` | من أنشأ المسودة (أستاذ أو مساعد) |
| `approved_by` | `UUID` | `NULL` | — | `FK -> users(id)` | الأستاذ الذي اعتمد النشر (`BR-02`) |
| `review_note` | `TEXT` | `NULL` | — | — | ملاحظة الموافقة أو سبب الرفض |
| `published_at` | `TIMESTAMPTZ` | `NULL` | — | — | تاريخ النشر |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` | `now()` | — | وقت الإنشاء |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL` | `now()` | — | وقت آخر تعديل |
| `version` | `BIGINT` | `NOT NULL` | `0` | Optimistic Lock | رقم الإصدار |

- **قيد جدول (`CHECK`):** `ck_course_published`: `CHECK (status <> 'PUBLISHED' OR (approved_by IS NOT NULL AND published_at IS NOT NULL))` — يمنع النشر بدون اعتماد الأستاذ وتاريخ نشر (`BR-02`).
- **الفهارس:** `ux_course_slug (teacher_id, slug)`، `ix_courses_listing (grade_level, published_at DESC) WHERE status = 'PUBLISHED'`، `ix_courses_teacher_status (teacher_id, status)`.

---

#### 3.10 جدول `course_sections`
- **الموديول المالك:** `catalog`
- **الغرض:** تقسيم الكورس إلى وحدات/فصول مرتبة.
- **سياسة الحذف:** يُحذف فعلياً فقط إذا خلا من الدروس؛ وإلا يُحفظ ضمن أرشفة الكورس.

| العمود | النوع | Nullable | Default | القيود (PK/FK/Unique/Check) | المعنى والوصف |
|---|---|---|---|---|---|
| `id` | `UUID` | `NOT NULL` | `uuidv7()` / `gen_random_uuid()` | `PRIMARY KEY` | معرّف القسم |
| `course_id` | `UUID` | `NOT NULL` | — | `FK -> courses(id)` | الكورس التابع له |
| `title` | `VARCHAR(200)` | `NOT NULL` | — | — | اسم القسم/الوحدة |
| `sort_order` | `INT` | `NOT NULL` | `0` | — | ترتيب الظهور داخل الكورس |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` | `now()` | — | وقت الإنشاء |

- **الفهارس:** `ix_sections_course (course_id, sort_order)`.

---

#### 3.11 جدول `video_assets`
- **الموديول المالك:** `media`
- **الغرض:** سجل أصول الفيديو المرفوعة لمزود البث الخارجي (أو المحاكي المحلي — `D-005`) بشكل منفصل عن الدروس لدعم إعادة الاستخدام وتبديل المزود.
- **سياسة الحذف:** يُحتفظ به ما دام مرتبطاً بدرس؛ تُنظّف الأصول الفاشلة أو غير المرتبطة بمهمة صيانة.

| العمود | النوع | Nullable | Default | القيود (PK/FK/Unique/Check) | المعنى والوصف |
|---|---|---|---|---|---|
| `id` | `UUID` | `NOT NULL` | `uuidv7()` / `gen_random_uuid()` | `PRIMARY KEY` | المعرّف الداخلي لأصل الفيديو |
| `teacher_id` | `UUID` | `NOT NULL` | — | `FK -> teacher_profiles(user_id)` | الأستاذ المالك (عزل الوسائط بين الأساتذة) |
| `provider` | `VARCHAR(30)` | `NOT NULL` | — | `UNIQUE(provider, provider_video_id)` | اسم مزود البث (مثل `LOCAL_MOCK`, `BUNNY`, `CLOUDFLARE_STREAM`) |
| `provider_video_id` | `VARCHAR(100)` | `NOT NULL` | — | `UNIQUE(provider, provider_video_id)` | معرّف الفيديو عند المزود (لا يُكشف للطالب مطلقاً) |
| `title` | `VARCHAR(200)` | `NULL` | — | — | عنوان داخلي للفيديو |
| `duration_sec` | `INT` | `NULL` | — | `CHECK (duration_sec IS NULL OR duration_sec >= 0)` | مدة الفيديو بالثواني (تُملأ بعد المعالجة؛ أساسية لحساب نسبة الـ 60% في `D-009` و`BR-15`) |
| `status` | `VARCHAR(20)` | `NOT NULL` | `'UPLOADING'` | `CHECK (status IN ('UPLOADING','PROCESSING','READY','FAILED'))` | حالة معالجة الفيديو |
| `uploaded_by` | `UUID` | `NOT NULL` | — | `FK -> users(id)` | من قام بالرفع (أستاذ أو مساعد) |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` | `now()` | — | وقت بدء الرفع |

- **الفهارس:** `ix_video_teacher (teacher_id, created_at DESC)` + قيد فريد `(provider, provider_video_id)`.

---

#### 3.12 جدول `lessons`
- **الموديول المالك:** `catalog`
- **الغرض:** الدروس التعليمية داخل الأقسام والكورسات مع دورة مراجعة وموافقة مستقلة (`BR-01`, `BR-02`, `BR-15`).
- **سياسة الحذف:** منطقي (`status = 'ARCHIVED'`) — `BR-13`.

| العمود | النوع | Nullable | Default | القيود (PK/FK/Unique/Check) | المعنى والوصف |
|---|---|---|---|---|---|
| `id` | `UUID` | `NOT NULL` | `uuidv7()` / `gen_random_uuid()` | `PRIMARY KEY` | معرّف الدرس |
| `course_id` | `UUID` | `NOT NULL` | — | `FK -> courses(id)` | الكورس التابع له (للسرعة والتحقق المباشر من النطاق) |
| `section_id` | `UUID` | `NOT NULL` | — | `FK -> course_sections(id)` | القسم/الوحدة التابع لها |
| `title` | `VARCHAR(200)` | `NOT NULL` | — | — | عنوان الدرس |
| `description` | `TEXT` | `NULL` | — | — | ملخص/وصف الدرس |
| `sort_order` | `INT` | `NOT NULL` | `0` | — | ترتيب الدرس داخل القسم |
| `is_free_preview` | `BOOLEAN` | `NOT NULL` | `FALSE` | — | هل الدرس متاح للمعاينة المجانية بدون اشتراك (`BR-01`) |
| `max_views` | `INT` | `NULL` | — | `CHECK (max_views IS NULL OR max_views > 0)` | سقف المشاهدات لكل طالب (`NULL` = بلا سقف — `BR-15`) |
| `video_asset_id` | `UUID` | `NULL` | — | `FK -> video_assets(id)` | الفيديو المرتبط بالدرس (اختياري لدروس ملفات/واجبات فقط) |
| `status` | `VARCHAR(20)` | `NOT NULL` | `'DRAFT'` | `CHECK (status IN ('DRAFT','PENDING_REVIEW','REJECTED','PUBLISHED','ARCHIVED'))` | حالة دورة النشر |
| `created_by` | `UUID` | `NOT NULL` | — | `FK -> users(id)` | منشئ المسودة |
| `reviewed_by` | `UUID` | `NULL` | — | `FK -> users(id)` | الأستاذ المراجع/المعتمد (`BR-02`) |
| `reviewed_at` | `TIMESTAMPTZ` | `NULL` | — | — | وقت المراجعة |
| `review_note` | `TEXT` | `NULL` | — | — | ملاحظة المراجعة أو سبب الرفض |
| `published_at` | `TIMESTAMPTZ` | `NULL` | — | — | وقت النشر |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` | `now()` | — | وقت الإنشاء |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL` | `now()` | — | وقت التحديث |
| `version` | `BIGINT` | `NOT NULL` | `0` | Optimistic Lock | رقم الإصدار |

- **قيد جدول (`CHECK`):** `ck_lesson_published`: `CHECK (status <> 'PUBLISHED' OR (reviewed_by IS NOT NULL AND published_at IS NOT NULL))`.
- **الفهارس:** `ix_lessons_course (course_id, section_id, sort_order)`، `ix_lessons_review (course_id) WHERE status = 'PENDING_REVIEW'`.

---

#### 3.13 جدول `lesson_attachments`
- **الموديول المالك:** `media`
- **الغرض:** الملفات المرفقة بالدرس (مذكرات PDF، شيتات) والتي تُسلّم للطلاب بروابط مؤقتة موقعة (`S-06`).
- **سياسة الحذف:** حذف فعلي للربط مع حذف مؤجل من Object Storage.

| العمود | النوع | Nullable | Default | القيود (PK/FK/Unique/Check) | المعنى والوصف |
|---|---|---|---|---|---|
| `id` | `UUID` | `NOT NULL` | `uuidv7()` / `gen_random_uuid()` | `PRIMARY KEY` | معرّف المرفق |
| `lesson_id` | `UUID` | `NOT NULL` | — | `FK -> lessons(id)` | الدرس التابع له |
| `file_key` | `VARCHAR(300)` | `NOT NULL` | — | — | مفتاح الملف في Object Storage (خاص، لا يُعرض خاماً) |
| `file_name` | `VARCHAR(200)` | `NOT NULL` | — | — | الاسم المعروض للملف عند التحميل |
| `content_type` | `VARCHAR(100)` | `NOT NULL` | — | — | نوع MIME (مثل `application/pdf`) |
| `size_bytes` | `BIGINT` | `NOT NULL` | — | `CHECK (size_bytes >= 0)` | حجم الملف بالبايت |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` | `now()` | — | وقت الإضافة |

- **الفهارس:** `ix_attach_lesson (lesson_id)`.

---

#### 3.14 جدول `learning_paths`
- **الموديول المالك:** `catalog`
- **الغرض:** تجميع منظم لعدة كورسات لنفس الأستاذ في مسار تعليمي (`PRD-005`).
- **سياسة الحذف:** منطقي (`status = 'ARCHIVED'`).

| العمود | النوع | Nullable | Default | القيود (PK/FK/Unique/Check) | المعنى والوصف |
|---|---|---|---|---|---|
| `id` | `UUID` | `NOT NULL` | `uuidv7()` / `gen_random_uuid()` | `PRIMARY KEY` | معرّف المسار |
| `teacher_id` | `UUID` | `NOT NULL` | — | `FK -> teacher_profiles(user_id)` | الأستاذ المالك |
| `title` | `VARCHAR(200)` | `NOT NULL` | — | — | عنوان المسار |
| `description` | `TEXT` | `NULL` | — | — | وصف المسار |
| `status` | `VARCHAR(20)` | `NOT NULL` | `'DRAFT'` | `CHECK (status IN ('DRAFT','PENDING_REVIEW','REJECTED','PUBLISHED','ARCHIVED'))` | حالة النشر |
| `created_by` | `UUID` | `NOT NULL` | — | `FK -> users(id)` | منشئ المسار |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` | `now()` | — | وقت الإنشاء |
| `version` | `BIGINT` | `NOT NULL` | `0` | Optimistic Lock | رقم الإصدار |

- **الفهارس:** `ix_paths_teacher (teacher_id, status)`.

---

#### 3.15 جدول `learning_path_courses`
- **الموديول المالك:** `catalog`
- **الغرض:** ربط الكورسات داخل المسار التعليمي مع ترتيبها.
- **سياسة الحذف:** حذف فعلي (`ON DELETE CASCADE` من `learning_paths`).

| العمود | النوع | Nullable | Default | القيود (PK/FK/Unique/Check) | المعنى والوصف |
|---|---|---|---|---|---|
| `path_id` | `UUID` | `NOT NULL` | — | `PK (1)`, `FK -> learning_paths(id) ON DELETE CASCADE` | معرّف المسار |
| `course_id` | `UUID` | `NOT NULL` | — | `PK (2)`, `FK -> courses(id)` | معرّف الكورس |
| `sort_order` | `INT` | `NOT NULL` | `0` | — | ترتيب الكورس داخل المسار |

---

### الحزمة الثالثة: `V003__enrollment_learning.sql` — الاشتراكات والأكواد والتقدم (`enrollment` + `learning`)

#### 3.16 جدول `enrollments`
- **الموديول المالك:** `enrollment`
- **الغرض:** سجل اشتراك الطالب في كورس محدد (الطالب يمكنه الاشتراك في كورسات عدة أساتذة بحسابه الموحد — `PRD-002`).
- **سياسة الحذف:** إيقاف أو انتهاء منطقي (`status IN ('SUSPENDED', 'EXPIRED')`).

| العمود | النوع | Nullable | Default | القيود (PK/FK/Unique/Check) | المعنى والوصف |
|---|---|---|---|---|---|
| `id` | `UUID` | `NOT NULL` | `uuidv7()` / `gen_random_uuid()` | `PRIMARY KEY` | معرّف الاشتراك |
| `student_id` | `UUID` | `NOT NULL` | — | `FK -> users(id)`, `UNIQUE(student_id, course_id)` | معرّف الطالب |
| `course_id` | `UUID` | `NOT NULL` | — | `FK -> courses(id)`, `UNIQUE(student_id, course_id)` | معرّف الكورس |
| `source` | `VARCHAR(20)` | `NOT NULL` | — | `CHECK (source IN ('CODE','MANUAL','PAYMENT'))` | مصدر الاشتراك (`CODE`/`MANUAL` في MVP، `PAYMENT` في M2) |
| `status` | `VARCHAR(20)` | `NOT NULL` | `'ACTIVE'` | `CHECK (status IN ('ACTIVE','SUSPENDED','EXPIRED'))` | حالة الاشتراك |
| `starts_at` | `TIMESTAMPTZ` | `NOT NULL` | `now()` | — | بداية تفعيل الاشتراك |
| `expires_at` | `TIMESTAMPTZ` | `NULL` | — | — | انتهاء الاشتراك (`NULL` = مفتوح) |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` | `now()` | — | وقت الإنشاء |

- **القيود والفهارس:** `ux_enrollment UNIQUE (student_id, course_id)` (يمنع الاشتراك المكرر حتى تحت التزامن)، `ix_enroll_course (course_id, status)`.

---

#### 3.17 جدول `activation_code_batches`
- **الموديول المالك:** `enrollment`
- **الغرض:** دفعة توليد أكواد التفعيل التي يصدرها الأستاذ لكورس محدد (`T-06`, `BR-05`).
- **سياسة الحذف:** لا يُحذف (مرجع تدقيقي ومحاسبي).

| العمود | النوع | Nullable | Default | القيود (PK/FK/Unique/Check) | المعنى والوصف |
|---|---|---|---|---|---|
| `id` | `UUID` | `NOT NULL` | `uuidv7()` / `gen_random_uuid()` | `PRIMARY KEY` | معرّف الدفعة |
| `teacher_id` | `UUID` | `NOT NULL` | — | `FK -> teacher_profiles(user_id)` | الأستاذ المصدّر للدفعة |
| `course_id` | `UUID` | `NOT NULL` | — | `FK -> courses(id)` | الكورس المربوط بالدفعة |
| `quantity` | `INT` | `NOT NULL` | — | `CHECK (quantity BETWEEN 1 AND 10000)` | عدد الأكواد في الدفعة |
| `expires_at` | `TIMESTAMPTZ` | `NULL` | — | — | تاريخ انتهاء صلاحية أكواد الدفعة |
| `note` | `VARCHAR(200)` | `NULL` | — | — | ملاحظة للأستاذ (مثلاً: سنتر أسيوط — شهر أكتوبر) |
| `created_by` | `UUID` | `NOT NULL` | — | `FK -> users(id)` | من أصدر الدفعة (الأستاذ فقط — `M-07`) |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` | `now()` | — | وقت التوليد |

- **الفهارس:** `ix_batches_teacher (teacher_id, created_at DESC)`.

---

#### 3.18 جدول `activation_codes`
- **الموديول المالك:** `enrollment`
- **الغرض:** الأكواد الفردية مخزنة كبصمة HMAC-SHA256 فقط، وتُستهلك بتحديث شرطي ذرّي واحد لمنع الـ Race Conditions (`BR-05`).
- **سياسة الحذف:** إبطال منطقي (`status = 'REVOKED'`)؛ لا تُحذف الأكواد المستخدمة أبداً.

| العمود | النوع | Nullable | Default | القيود (PK/FK/Unique/Check) | المعنى والوصف |
|---|---|---|---|---|---|
| `id` | `BIGINT` | `NOT NULL` | `GENERATED ALWAYS AS IDENTITY` | `PRIMARY KEY` | معرّف داخلي متسلسل عالي الكفاءة |
| `batch_id` | `UUID` | `NOT NULL` | — | `FK -> activation_code_batches(id)` | الدفعة التابع لها الكود |
| `code_hash` | `CHAR(64)` | `NOT NULL` | — | `UNIQUE` | بصمة `HMAC-SHA256` للكود (الكود الخام يُصدَّر مرة واحدة للطباعة ولا يُخزن) |
| `status` | `VARCHAR(10)` | `NOT NULL` | `'NEW'` | `CHECK (status IN ('NEW','USED','REVOKED'))` | حالة الكود |
| `used_by` | `UUID` | `NULL` | — | `FK -> users(id)` | الطالب الذي استهلك الكود |
| `used_at` | `TIMESTAMPTZ` | `NULL` | — | — | وقت الاستهلاك |

- **قيد جدول (`CHECK`):** `ck_code_used`: `CHECK ((status = 'USED') = (used_by IS NOT NULL))` — يمنع وجود كود مستخدم بلا طالب أو العكس.
- **الفهارس:** فهرس فريد على `code_hash` + `ix_codes_batch (batch_id, status)`.

---

#### 3.19 جدول `lesson_progress`
- **الموديول المالك:** `learning`
- **الغرض:** تتبع موضع الاستئناف، زمن المشاهدة الفعلي، عدد المشاهدات المستهلكة، وإتمام الدرس (`S-05`, `S-10`, `BR-15`, `D-009`).
- **سياسة الحذف:** يُؤرشف لـ 6 أشهر بعد العام الدراسي، ويُمسح عند طلب الطالب حذف الحساب (`D-012`).

| العمود | النوع | Nullable | Default | القيود (PK/FK/Unique/Check) | المعنى والوصف |
|---|---|---|---|---|---|
| `student_id` | `UUID` | `NOT NULL` | — | `PK (1)`, `FK -> users(id)` | معرّف الطالب |
| `lesson_id` | `UUID` | `NOT NULL` | — | `PK (2)`, `FK -> lessons(id)` | معرّف الدرس |
| `last_position_sec` | `INT` | `NOT NULL` | `0` | `CHECK (last_position_sec >= 0)` | آخر ثانية وصل إليها الطالب للاستئناف |
| `watched_sec` | `INT` | `NOT NULL` | `0` | `CHECK (watched_sec >= 0)` | إجمالي الثواني المشاهدة فعلياً لحساب شرط `>= 60%` (`D-009`, `BR-15`) |
| `views_used` | `INT` | `NOT NULL` | `0` | `CHECK (views_used >= 0)` | عدد المشاهدات المحسوبة مقارنة بـ `lessons.max_views` |
| `completed_at` | `TIMESTAMPTZ` | `NULL` | — | — | لحظة إتمام شرط الدرس (`>= 60%` أو تسليم الواجب — `D-009`) |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL` | `now()` | — | آخر نبضة (`heartbeat`) |

- **الفهارس:** Composite PK `(student_id, lesson_id)` + `ix_progress_lesson (lesson_id)` لتقارير الأستاذ.

---

### الحزمة الرابعة: `V004__assessment.sql` — الأسئلة والامتحانات والمحاولات والتصحيح (`assessment` + `grading`)

#### 3.20 جدول `questions`
- **الموديول المالك:** `assessment`
- **الغرض:** بنك الأسئلة القابل للتعديل وإعادة الاستخدام داخل مساحة الأستاذ (مصدر النسخ للامتحانات).
- **سياسة الحذف:** منطقي (`status = 'ARCHIVED'`).

| العمود | النوع | Nullable | Default | القيود (PK/FK/Unique/Check) | المعنى والوصف |
|---|---|---|---|---|---|
| `id` | `UUID` | `NOT NULL` | `uuidv7()` / `gen_random_uuid()` | `PRIMARY KEY` | معرّف السؤال في البنك |
| `teacher_id` | `UUID` | `NOT NULL` | — | `FK -> teacher_profiles(user_id)` | الأستاذ المالك لبنك الأسئلة |
| `type` | `VARCHAR(20)` | `NOT NULL` | — | `CHECK (type IN ('MCQ_SINGLE','MCQ_MULTI','TRUE_FALSE','ESSAY'))` | نوع السؤال |
| `text` | `TEXT` | `NOT NULL` | — | — | نص السؤال |
| `image_key` | `VARCHAR(300)` | `NULL` | — | — | مفتاح صورة السؤال (اختياري) |
| `marks` | `NUMERIC(6,2)` | `NOT NULL` | — | `CHECK (marks > 0)` | الدرجة الافتراضية للسؤال |
| `explanation` | `TEXT` | `NULL` | — | — | شرح الإجابة النموذجية (يظهر حسب سياسة العرض — `D-008`) |
| `topic` | `VARCHAR(100)` | `NULL` | — | — | تصنيف الباب/الدرس لسهولة الفلترة |
| `status` | `VARCHAR(10)` | `NOT NULL` | `'ACTIVE'` | `CHECK (status IN ('ACTIVE','ARCHIVED'))` | حالة السؤال في البنك |
| `created_by` | `UUID` | `NOT NULL` | — | `FK -> users(id)` | المنشئ (أستاذ أو مساعد) |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` | `now()` | — | وقت الإنشاء |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL` | `now()` | — | وقت آخر تعديل |

- **الفهارس:** `ix_questions_teacher (teacher_id, topic) WHERE status = 'ACTIVE'`.

---

#### 3.21 جدول `question_options`
- **الموديول المالك:** `assessment`
- **الغرض:** اختيارات الأسئلة الموضوعية داخل بنك الأسئلة (`MCQ_SINGLE`, `MCQ_MULTI`, `TRUE_FALSE`).
- **سياسة الحذف:** `ON DELETE CASCADE` عند حذف سؤال مسودة غير مرتبط، وإلا يُحتفظ به تحت أرشفة السؤال.

| العمود | النوع | Nullable | Default | القيود (PK/FK/Unique/Check) | المعنى والوصف |
|---|---|---|---|---|---|
| `id` | `BIGINT` | `NOT NULL` | `GENERATED ALWAYS AS IDENTITY` | `PRIMARY KEY` | معرّف الاختيار |
| `question_id` | `UUID` | `NOT NULL` | — | `FK -> questions(id) ON DELETE CASCADE` | السؤال التابع له |
| `text` | `TEXT` | `NOT NULL` | — | — | نص الاختيار |
| `is_correct` | `BOOLEAN` | `NOT NULL` | `FALSE` | — | هل هذا الاختيار صحيح (لا يُرسل للعميل أثناء الامتحان — `BR-11`) |
| `sort_order` | `INT` | `NOT NULL` | `0` | — | ترتيب الاختيار |

- **الفهارس:** `ix_qoptions_question (question_id, sort_order)`.

---

#### 3.22 جدول `exams`
- **الموديول المالك:** `assessment`
- **الغرض:** تعريف الواجبات (`HOMEWORK`) والامتحانات المجدولة (`EXAM`) وإعدادات النافذة والمحاولات والنشر (`BR-02`, `BR-06`, `BR-14`, `D-008`).
- **سياسة الحذف:** منطقي (`status = 'ARCHIVED'`) — `BR-13`.

| العمود | النوع | Nullable | Default | القيود (PK/FK/Unique/Check) | المعنى والوصف |
|---|---|---|---|---|---|
| `id` | `UUID` | `NOT NULL` | `uuidv7()` / `gen_random_uuid()` | `PRIMARY KEY` | معرّف الامتحان/الواجب |
| `teacher_id` | `UUID` | `NOT NULL` | — | `FK -> teacher_profiles(user_id)` | الأستاذ المالك (Tenant ID) |
| `course_id` | `UUID` | `NOT NULL` | — | `FK -> courses(id)` | الكورس المرتبط به |
| `lesson_id` | `UUID` | `NULL` | — | `FK -> lessons(id)` | الدرس المرتبط (اختياري للامتحانات الشاملة على الكورس) |
| `kind` | `VARCHAR(10)` | `NOT NULL` | — | `CHECK (kind IN ('HOMEWORK','EXAM'))` | النوع: واجب أم امتحان مؤقت |
| `title` | `VARCHAR(200)` | `NOT NULL` | — | — | عنوان الامتحان/الواجب |
| `instructions` | `TEXT` | `NULL` | — | — | تعليمات قبل البدء |
| `starts_at` | `TIMESTAMPTZ` | `NULL` | — | إلزامي إذا `kind='EXAM'` | بداية نافذة فتح الامتحان (`BR-06`) |
| `ends_at` | `TIMESTAMPTZ` | `NULL` | — | `ends_at > starts_at`؛ إلزامي لـ `EXAM` | نهاية نافذة الامتحان (`BR-06`) |
| `duration_min` | `INT` | `NULL` | — | `CHECK (duration_min IS NULL OR duration_min > 0)`؛ إلزامي لـ `EXAM` | مدة المحاولة بالدقائق |
| `max_attempts` | `INT` | `NOT NULL` | `1` | `CHECK (max_attempts BETWEEN 1 AND 20)` | الحد الأقصى لعدد المحاولات (`BR-08`) |
| `result_policy` | `VARCHAR(15)` | `NOT NULL` | `'IMMEDIATE'` *(تعديل مواءمة `D-008`؛ في المرجع `'AFTER_CLOSE'`)* | `CHECK (result_policy IN ('IMMEDIATE','AFTER_CLOSE','MANUAL'))` | سياسة عرض النتيجة والإجابات (`BR-14`, `D-008`) |
| `shuffle_questions` | `BOOLEAN` | `NOT NULL` | `FALSE` | — | خلط ترتيب الأسئلة لكل طالب |
| `total_marks` | `NUMERIC(7,2)` | `NOT NULL` | `0` | — | مجموع درجات الامتحان (تُحسب من `exam_questions`) |
| `status` | `VARCHAR(20)` | `NOT NULL` | `'DRAFT'` | `CHECK (status IN ('DRAFT','PENDING_REVIEW','REJECTED','PUBLISHED','ARCHIVED'))` | حالة النشر (تُجمّد الأسئلة عند `PUBLISHED`/`ARCHIVED`) |
| `results_released_at` | `TIMESTAMPTZ` | `NULL` | — | — | وقت إعلان النتائج لسياسة `MANUAL` |
| `created_by` | `UUID` | `NOT NULL` | — | `FK -> users(id)` | منشئ المسودة |
| `approved_by` | `UUID` | `NULL` | — | `FK -> users(id)` | الأستاذ المعتمد (`BR-02`) |
| `review_note` | `TEXT` | `NULL` | — | — | ملاحظة المراجعة |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` | `now()` | — | وقت الإنشاء |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL` | `now()` | — | وقت آخر تعديل |
| `version` | `BIGINT` | `NOT NULL` | `0` | Optimistic Lock | رقم الإصدار |

- **قيود الجدول (`CHECK`):**
  - `ck_exam_window`: `CHECK (starts_at IS NULL OR ends_at IS NULL OR ends_at > starts_at)`
  - `ck_exam_needs_window`: `CHECK (kind <> 'EXAM' OR (starts_at IS NOT NULL AND ends_at IS NOT NULL AND duration_min IS NOT NULL))`
  - `ck_exam_published`: `CHECK (status <> 'PUBLISHED' OR approved_by IS NOT NULL)`
- **الفهارس:** `ix_exams_course (course_id, status)`، `ix_exams_lesson (lesson_id) WHERE lesson_id IS NOT NULL`، `ix_exams_window (starts_at, ends_at) WHERE status = 'PUBLISHED'`.

---

#### 3.23 جدول `exam_questions`
- **الموديول المالك:** `assessment`
- **الغرض:** النسخة المجمّدة (`Copy-on-Add Snapshot`) للأسئلة داخل الامتحان حتى لا يتأثر امتحان قائم بتعديل بنك الأسئلة (**`BR-07`**).
- **سياسة التجميد والحذف:** بعد وصول `exams.status` إلى `'PUBLISHED'` أو `'ARCHIVED'`، يمنع الـ Trigger في `V006` (`trg_exam_questions_frozen`) أي `INSERT/UPDATE/DELETE` برمز خطأ `23514`.

| العمود | النوع | Nullable | Default | القيود (PK/FK/Unique/Check) | المعنى والوصف |
|---|---|---|---|---|---|
| `id` | `BIGINT` | `NOT NULL` | `GENERATED ALWAYS AS IDENTITY` | `PRIMARY KEY` | معرّف السؤال داخل النسخة المثبتة |
| `exam_id` | `UUID` | `NOT NULL` | — | `FK -> exams(id) ON DELETE CASCADE` | الامتحان التابع له |
| `source_question_id` | `UUID` | `NULL` | — | **بدون FK عمداً** | مرجع استرشادي لسؤال البنك لا يمنع تعديله أو أرشفته |
| `type` | `VARCHAR(20)` | `NOT NULL` | — | `CHECK (type IN ('MCQ_SINGLE','MCQ_MULTI','TRUE_FALSE','ESSAY'))` | نوع السؤال وقت الإضافة |
| `text` | `TEXT` | `NOT NULL` | — | — | نص السؤال المنسوخ |
| `image_key` | `VARCHAR(300)` | `NULL` | — | — | صورة السؤال المنسوخة |
| `marks` | `NUMERIC(6,2)` | `NOT NULL` | — | `CHECK (marks > 0)` | درجة السؤال داخل هذا الامتحان |
| `explanation` | `TEXT` | `NULL` | — | — | شرح الإجابة النموذجية |
| `sort_order` | `INT` | `NOT NULL` | `0` | — | الترتيب الأساسي للسؤال |

- **الفهارس:** `ix_examq_exam (exam_id, sort_order)`.

---

#### 3.24 جدول `exam_question_options`
- **الموديول المالك:** `assessment`
- **الغرض:** النسخة المجمّدة لاختيارات أسئلة الامتحان (`BR-07`).
- **سياسة التجميد والحذف:** محمي بـ Trigger `trg_exam_options_frozen` في `V006`؛ `ON DELETE CASCADE` للمسودات فقط.

| العمود | النوع | Nullable | Default | القيود (PK/FK/Unique/Check) | المعنى والوصف |
|---|---|---|---|---|---|
| `id` | `BIGINT` | `NOT NULL` | `GENERATED ALWAYS AS IDENTITY` | `PRIMARY KEY` | معرّف الاختيار المجمّد |
| `exam_question_id` | `BIGINT` | `NOT NULL` | — | `FK -> exam_questions(id) ON DELETE CASCADE` | سؤال الامتحان التابع له |
| `text` | `TEXT` | `NOT NULL` | — | — | نص الاختيار |
| `is_correct` | `BOOLEAN` | `NOT NULL` | `FALSE` | — | علامة الإجابة الصحيحة (سرية أثناء الامتحان — `BR-11`) |
| `sort_order` | `INT` | `NOT NULL` | `0` | — | ترتيب الاختيار |

- **الفهارس:** `ix_examopt_question (exam_question_id, sort_order)`.

---

#### 3.25 جدول `exam_attempts`
- **الموديول المالك:** `assessment` (ويُقرأ/يُحدّث درجاته عبر واجهة `grading`)
- **الغرض:** قلب محرك الامتحانات — يضبط الوقت المرجعي من السيرفر، يمنع تعدد المحاولات الجارية، ويحفظ مسودة الإجابات بسرعة عالية (`BR-06`, `BR-08`, `BR-09`, `BR-10`, `D-014`).
- **سياسة الحذف والنمو:** لا يُحذف أثناء العام الدراسي؛ أرشفة بعد 6 أشهر (`D-012`)؛ مضبوط في `V006` بـ `fillfactor = 80` و`autovacuum_vacuum_scale_factor = 0.02` لامتصاص كثافة الـ Auto-save (HOT Updates).

| العمود | النوع | Nullable | Default | القيود (PK/FK/Unique/Check) | المعنى والوصف |
|---|---|---|---|---|---|
| `id` | `UUID` | `NOT NULL` | `uuidv7()` / `gen_random_uuid()` | `PRIMARY KEY` | معرّف المحاولة |
| `exam_id` | `UUID` | `NOT NULL` | — | `FK -> exams(id)`, `UNIQUE(exam_id, student_id, attempt_no)` | الامتحان |
| `student_id` | `UUID` | `NOT NULL` | — | `FK -> users(id)`, `UNIQUE(exam_id, student_id, attempt_no)` | الطالب |
| `attempt_no` | `INT` | `NOT NULL` | — | `CHECK (attempt_no >= 1)` | رقم المحاولة (1..`max_attempts`) |
| `status` | `VARCHAR(20)` | `NOT NULL` | `'IN_PROGRESS'` | `CHECK (status IN ('IN_PROGRESS','PENDING_MANUAL','GRADED'))` | حالة المحاولة (`BR-10`) |
| `submit_reason` | `VARCHAR(20)` *(موسّع من 10 لاستيعاب `D-014`)* | `NULL` | — | `CHECK (submit_reason IN ('STUDENT','TIMEOUT','DISCONNECT_TIMEOUT'))` *(راجع القسم 5)* | سبب الإغلاق: تسليم طالب، انتهاء الوقت، أو تجاوز مهلة الانقطاع 60 ثانية (`D-014`) |
| `started_at` | `TIMESTAMPTZ` | `NOT NULL` | `now()` | — | وقت البدء المرجعي من السيرفر |
| `deadline_at` | `TIMESTAMPTZ` | `NOT NULL` | — | — | الموعد النهائي المرجعي: `min(started_at + duration, ends_at)` (`BR-06`) |
| `last_seen_at` *(مقترح مواءمة `D-014`)* | `TIMESTAMPTZ` | `NOT NULL` | `now()` | — | آخر نبضة اتصال من الطالب أثناء المحاولة لحساب مهلة الـ 60 ثانية للانقطاع (`D-014`) |
| `submitted_at` | `TIMESTAMPTZ` | `NULL` | — | إلزامي إذا `status <> 'IN_PROGRESS'` | وقت التسليم الفعلي |
| `answers_draft` | `JSONB` | `NOT NULL` | `'{}'::jsonb` | — | مسودة الإجابات أثناء الحل `{"<examQuestionId>": {"o":[..],"t":"..."}}` لسرعة الحفظ التلقائي |
| `auto_score` | `NUMERIC(7,2)` | `NULL` | — | — | مجموع درجات التصحيح الآلي (MCQ / صح-خطأ) |
| `manual_score` | `NUMERIC(7,2)` | `NULL` | — | — | مجموع درجات التصحيح اليدوي (المقالي) |
| `final_score` | `NUMERIC(7,2)` | `NULL` | — | — | الدرجة النهائية (= `auto_score + manual_score` — `BR-10`) |
| `version` | `BIGINT` | `NOT NULL` | `0` | Optimistic Lock | رقم الإصدار لمنع تعارض التسليم والحفظ |

- **قيود الجدول:**
  - `ux_attempt_no`: `UNIQUE (exam_id, student_id, attempt_no)`
  - `ck_attempt_submitted`: `CHECK (status = 'IN_PROGRESS' OR (submitted_at IS NOT NULL AND submit_reason IS NOT NULL))`
- **الفهارس:**
  - `ux_attempt_one_active` (`UNIQUE` جزئي على `(exam_id, student_id) WHERE status = 'IN_PROGRESS'` — يفرض `BR-08` في القاعدة)
  - `ix_attempt_deadline` (جزئي على `(deadline_at) WHERE status = 'IN_PROGRESS'`)
  - `ix_attempt_grading` (جزئي على `(exam_id, submitted_at) WHERE status = 'PENDING_MANUAL'`)
  - `ix_attempt_student` (مركب على `(student_id, started_at DESC)`)

---

#### 3.26 جدول `attempt_answers`
- **الموديول المالك:** `grading` / `assessment`
- **الغرض:** تفكيك إجابات المحاولة (صف لكل سؤال) **عند التسليم فقط** لتخفيف الكتابة أثناء الامتحان وتسهيل التصحيح اليدوي والتقارير (`BR-10`, `T-08`).
- **سياسة الحذف:** لا يُحذف أثناء العام؛ مرتبط بـ `exam_attempts` (`ON DELETE CASCADE`).

| العمود | النوع | Nullable | Default | القيود (PK/FK/Unique/Check) | المعنى والوصف |
|---|---|---|---|---|---|
| `id` | `BIGINT` | `NOT NULL` | `GENERATED ALWAYS AS IDENTITY` | `PRIMARY KEY` | معرّف الإجابة (أكبر جدول حجماً في المنصة) |
| `attempt_id` | `UUID` | `NOT NULL` | — | `FK -> exam_attempts(id) ON DELETE CASCADE`, `UNIQUE(attempt_id, exam_question_id)` | المحاولة التابعة لها |
| `exam_question_id` | `BIGINT` | `NOT NULL` | — | `FK -> exam_questions(id)`, `UNIQUE(attempt_id, exam_question_id)` | سؤال الامتحان المجمّد |
| `selected_option_ids` | `BIGINT[]` | `NOT NULL` | `'{}'` | — | مصفوفة معرّفات الاختيارات التي حددها الطالب |
| `answer_text` | `TEXT` | `NULL` | — | — | نص الإجابة المقالية |
| `answer_image_key` | `VARCHAR(300)` | `NULL` | — | — | مفتاح صورة ورقة الإجابة المقالية (اختياري) |
| `is_correct` | `BOOLEAN` | `NULL` | — | — | صحة الإجابة (`NULL` للمقالي حتى يُصحح) |
| `score` | `NUMERIC(6,2)` | `NULL` | — | — | الدرجة المستحقة (`NULL` للمقالي حتى يُصحح) |
| `graded_by` | `UUID` | `NULL` | — | `FK -> users(id)` | من قام بالتصحيح اليدوي (أستاذ أو مساعد مخول — `M-05`, `T-05`) |
| `graded_at` | `TIMESTAMPTZ` | `NULL` | — | — | وقت التصحيح |
| `feedback` | `TEXT` | `NULL` | — | — | ملاحظات المصحح للطالب (`S-09`) |

- **القيود والفهارس:** `ux_answer UNIQUE (attempt_id, exam_question_id)`، `ix_answers_ungraded (attempt_id) WHERE score IS NULL`.

---

### الحزمة الخامسة: `V005__platform.sql` — المراجعات والإشعارات والتدقيق وقفل المهام (`review`, `notification`, `audit`, `common`)

#### 3.27 جدول `content_reviews`
- **الموديول المالك:** `review`
- **الغرض:** سجل تاريخي غير قابل للتعديل لكل خطوات سير الموافقة والرفض والنشر (نمط Pull Request Review — `BR-02`, `M-04`, `T-02`).
- **سياسة الحذف:** Append-only (لا يُحذف).

| العمود | النوع | Nullable | Default | القيود (PK/FK/Unique/Check) | المعنى والوصف |
|---|---|---|---|---|---|
| `id` | `BIGINT` | `NOT NULL` | `GENERATED ALWAYS AS IDENTITY` | `PRIMARY KEY` | معرّف حركة المراجعة |
| `entity_type` | `VARCHAR(10)` | `NOT NULL` | — | `CHECK (entity_type IN ('COURSE','LESSON','EXAM','PATH'))` | نوع الكيان الخاضع للمراجعة |
| `entity_id` | `UUID` | `NOT NULL` | — | — | معرّف الكيان (مرجع متعدد الأشكال بدون FK مباشر) |
| `action` | `VARCHAR(10)` | `NOT NULL` | — | `CHECK (action IN ('SUBMIT','APPROVE','REJECT','PUBLISH','ARCHIVE','RESTORE'))` | الإجراء المنفذ |
| `actor_id` | `UUID` | `NOT NULL` | — | `FK -> users(id)` | منفذ الإجراء (مساعد للإرسال، أستاذ للموافقة/الرفض/النشر) |
| `note` | `TEXT` | `NULL` | — | — | سبب الرفض أو ملاحظات المراجعة |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` | `now()` | — | توقيت الحركة |

- **الفهارس:** `ix_reviews_entity (entity_type, entity_id, created_at DESC)`.

---

#### 3.28 جدول `notifications`
- **الموديول المالك:** `notification`
- **الغرض:** الإشعارات الداخلية للمستخدمين داخل المنصة (`S-11`, `BR-12`).
- **سياسة الحذف:** حذف فعلي دوري للإشعارات المقروءة الأقدم من 90 يوماً (ص 47 من المرجع).

| العمود | النوع | Nullable | Default | القيود (PK/FK/Unique/Check) | المعنى والوصف |
|---|---|---|---|---|---|
| `id` | `BIGINT` | `NOT NULL` | `GENERATED ALWAYS AS IDENTITY` | `PRIMARY KEY` | معرّف الإشعار |
| `user_id` | `UUID` | `NOT NULL` | — | `FK -> users(id)` | المستخدم المستلم |
| `type` | `VARCHAR(40)` | `NOT NULL` | — | — | تصنيف الإشعار (مثل `EXAM_PUBLISHED`, `GRADE_UPDATED`, `REVIEW_REJECTED`) |
| `title` | `VARCHAR(200)` | `NOT NULL` | — | — | عنوان الإشعار |
| `body` | `TEXT` | `NULL` | — | — | نص الإشعار |
| `payload` | `JSONB` | `NOT NULL` | `'{}'::jsonb` | — | بيانات إضافية للتوجيه داخل الواجهة (`courseId`, `attemptId`, ...) |
| `read_at` | `TIMESTAMPTZ` | `NULL` | — | — | وقت القراءة (`NULL` = غير مقروء) |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` | `now()` | — | وقت الإرسال |

- **الفهارس:** `ix_notif_user (user_id, created_at DESC)`، `ix_notif_unread (user_id) WHERE read_at IS NULL`.

---

#### 3.29 جدول `audit_log`
- **الموديول المالك:** `audit`
- **الغرض:** سجل التدقيق الأمني والإداري للأحداث الحساسة (تعديل درجة بعد النشر `BR-12`، إعادة تعيين جهاز، إيقاف حساب، توليد أكواد، قرارات الأدمن والدعم — `A-03`).
- **سياسة الحذف والأمان:** **Append-only صارم**؛ يُمنع حساب التطبيق على مستوى صلاحيات PostgreSQL من `UPDATE` و`DELETE` (`GRANT SELECT, INSERT ON audit_log TO app_user`). عند نمو البيانات يُقسّم شهرياً (`Partition by RANGE`) ويُؤرشف لتخزين بارد.

| العمود | النوع | Nullable | Default | القيود (PK/FK/Unique/Check) | المعنى والوصف |
|---|---|---|---|---|---|
| `id` | `BIGINT` | `NOT NULL` | `GENERATED ALWAYS AS IDENTITY` | `PRIMARY KEY` | معرّف سجل التدقيق |
| `actor_id` | `UUID` | `NULL` | — | — | معرّف المنفذ (`NULL` لمهام النظام التلقائية) |
| `actor_role` | `VARCHAR(20)` | `NULL` | — | — | دور المنفذ لحظة الحدث |
| `action` | `VARCHAR(60)` | `NOT NULL` | — | — | اسم الحدث القياسي (مثل `GRADE_OVERRIDDEN`, `DEVICE_RESET`, `USER_SUSPENDED`) |
| `entity_type` | `VARCHAR(40)` | `NULL` | — | — | نوع الكيان المتأثر |
| `entity_id` | `VARCHAR(64)` | `NULL` | — | — | معرّف الكيان المتأثر (نصي ليقبل UUID وBIGINT) |
| `ip` | `INET` | `NULL` | — | — | عنوان IP للطلب |
| `meta` | `JSONB` | `NOT NULL` | `'{}'::jsonb` | — | تفاصيل الحدث (مثل `before`, `after`, `reason`, `correlationId`) بدون أسرار |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL` | `now()` | — | توقيت تسجيل الحدث |

- **الفهارس:** `ix_audit_actor (actor_id, created_at DESC)`، `ix_audit_entity (entity_type, entity_id, created_at DESC)`.

---

#### 3.30 جدول `shedlock`
- **الموديول المالك:** `common` (البنية التحتية للجدولة)
- **الغرض:** قفل موزع للمهام المجدولة (التسليم الآلي للامتحانات، تنظيف التوكنات والإشعارات) لضمان عدم تكرار التنفيذ عند تشغيل أكثر من نسخة تطبيق.
- **سياسة الحذف:** تُدار تلقائياً بواسطة ShedLock.

| العمود | النوع | Nullable | Default | القيود (PK/FK/Unique/Check) | المعنى والوصف |
|---|---|---|---|---|---|
| `name` | `VARCHAR(64)` | `NOT NULL` | — | `PRIMARY KEY` | اسم المهمة المجدولة الفريد |
| `lock_until` | `TIMESTAMP(3)` | `NOT NULL` | — | — | وقت انتهاء صلاحية القفل |
| `locked_at` | `TIMESTAMP(3)` | `NOT NULL` | — | — | وقت استحواذ النسخة على القفل |
| `locked_by` | `VARCHAR(255)` | `NOT NULL` | — | — | معرّف الـ Host/Instance الحائز للقفل |

---

### الحزمة السادسة: `V006__exam_freeze_and_tuning.sql` — تجميد الامتحانات وضبط التخزين

1. **الدالة والـ Triggers لحماية `BR-07`:**
   - `forbid_frozen_exam_change() RETURNS trigger`: تتحقق من `exams.status`؛ إذا كانت `'PUBLISHED'` أو `'ARCHIVED'` ترفض أي `INSERT`/`UPDATE`/`DELETE` بخطأ PostgreSQL `ERRCODE = '23514'` (`check_violation`).
   - `trg_exam_questions_frozen` (`BEFORE INSERT OR UPDATE OR DELETE ON exam_questions`).
   - `trg_exam_options_frozen` (`BEFORE INSERT OR UPDATE OR DELETE ON exam_question_options`).
2. **ضبط تخزين جدول المحاولات عالي التحديث (`exam_attempts`):**
   - `ALTER TABLE exam_attempts SET (fillfactor = 80);` — يترك 20% مساحة في كل صفحة بيانات لتنفيذ **HOT Updates** عند تحديث `answers_draft` بدون لمس الفهارس وتقليل الـ Bloat.
   - `ALTER TABLE exam_attempts SET (autovacuum_vacuum_scale_factor = 0.02);` — تشغيل `autovacuum` مبكراً (عند 2% صفوف ميتة بدلاً من 20%) لمواكبة ذروة حفظ الإجابات.

---

## 4. مصفوفة التحقق مع قواعد العمل وتدفقات الاستخدام (BR Traceability Matrix)

| القاعدة | الوصف المختصر | الجداول والقيود الحامية في الـ Schema | إثبات التطبيق |
|---|---|---|---|
| `BR-01` | الطالب لا يرى غير `PUBLISHED` ولا غير المشترك فيه (عدا المعاينة المجانية) | `courses.status`, `lessons.status`, `lessons.is_free_preview`, `enrollments(student_id, course_id, status)`, `ix_courses_listing` | فهرس جزئي للمنشور + فحص `enrollments` و`is_free_preview` على الخادم |
| `BR-02` | المساعد لا ينشر أبداً؛ النشر بموافقة الأستاذ فقط | `ck_course_published`, `ck_lesson_published`, `ck_exam_published`, `content_reviews`, `staff_permissions` | قيد `CHECK` في DB يرفض `PUBLISHED` بدون `approved_by`/`reviewed_by` + فصل الصلاحيات |
| `BR-03` | المساعد مرتبط بأستاذ واحد فقط | `teacher_staff.staff_user_id UNIQUE` | قيد `UNIQUE` في DB يمنع الربط بأستاذ ثانٍ نهائياً |
| `BR-04` + `D-013` | جلسة نشطة واحدة مرنة (الدخول الجديد يبطل السابق) | `users.active_session_id`, `devices(user_id, fingerprint_hash)`, `refresh_tokens(family_id, revoked_at)` | استبدال `active_session_id` + إبطال `refresh_tokens` القديمة + مرآة Redis `taleb:session:` |
| `BR-05` | كود التفعيل يُستخدم مرة واحدة فقط حتى تحت التزامن | `activation_codes.code_hash UNIQUE`, `ck_code_used`, `activation_code_batches(course_id, expires_at)`, `ux_enrollment` | تحديث شرطي ذري واحد `WHERE status='NEW'` + قيد `ux_enrollment` |
| `BR-06` | نافذة الامتحان ومؤقت السيرفر المرجعي | `ck_exam_window`, `ck_exam_needs_window`, `exam_attempts(started_at, deadline_at)` | `CHECK` يمنع امتحاناً بلا نافذة ومدة + `deadline_at` يُحسب في السيرفر فقط |
| `BR-07` | أسئلة الامتحان المنشور مجمّدة (`Snapshot`) | `exam_questions`, `exam_question_options`, `source_question_id` بلا FK، Triggers `V006` | `forbid_frozen_exam_change()` يرمي `23514` عند أي تعديل بعد النشر |
| `BR-08` | محاولة جارية واحدة فقط وفرض سقف المحاولات | `ux_attempt_one_active` (`WHERE status='IN_PROGRESS'`), `ux_attempt_no(exam_id, student_id, attempt_no)`, `exams.max_attempts` | فهرس فريد جزئي في DB يرفض أي محاولة ثانية متزامنة |
| `BR-09` + `D-014` | التسليم الآلي عند انتهاء الوقت أو انقطاع 60 ثانية | `exam_attempts(deadline_at, last_seen_at, status, submit_reason, version)`, `ix_attempt_deadline`, `shedlock` | `SELECT ... FOR UPDATE SKIP LOCKED` + سماحية 5 ثوانٍ للشبكة + مهلة انقطاع 60 ثانية (`D-014`) |
| `BR-10` | تصحيح آلي للموضوعي ويدوي للمقالي | `exam_attempts(status, auto_score, manual_score, final_score)`, `attempt_answers(is_correct, score, graded_by, graded_at)`, `ix_attempt_grading`, `ix_answers_ungraded` | `score IS NULL` للمقالي + `status='PENDING_MANUAL'` حتى اكتمال التصحيح |
| `BR-11` | لا تُرسل الإجابات الصحيحة للمتصفح أثناء الامتحان | `exam_question_options.is_correct` + عزل DTOs في طبقة API | فصل جدول الاختيارات عن DTO استرجاع الأسئلة أثناء `IN_PROGRESS` |
| `BR-12` | تعديل الدرجة بعد النشر يُسجل في التدقيق ويُشعِر الطالب | `audit_log` (Append-only مع `meta: {before, after, reason}`), `notifications`, `attempt_answers(graded_by, graded_at)` | إدراج إلزامي في `audit_log` + `notifications` ضمن نفس المعاملة |
| `BR-13` + `D-012` | حذف منطقي للمحتوى المرتبط + حذف فوري لبيانات الطالب عند طلبه | `status='ARCHIVED'/'DELETED'` في `courses`, `lessons`, `learning_paths`, `questions`, `exams`, `users` | حماية التكامل المرجعي عبر FKs + مسار إخفاء/حذف PII لقانون 151/2020 |
| `BR-14` + `D-008` | سياسة عرض النتائج والإجابات النموذجية | `exams.result_policy` (`IMMEDIATE`/`AFTER_CLOSE`/`MANUAL`), `exams.results_released_at` | الافتراضي المعتمد في MVP هو `'IMMEDIATE'` مع إبقاء الخيارين الآخرين جاهزين |
| `BR-15` + `D-009` | سقف المشاهدات وشرط إتمام 60% من الدرس | `lessons.max_views`, `video_assets.duration_sec`, `lesson_progress(watched_sec, views_used, completed_at)` | حساب النسبة من `watched_sec / duration_sec >= 0.60` على الخادم |

---

## 5. فروق المواءمة الموثّقة بين المرجع `final.pdf` وقرارات `DECISION_LOG.md`

وفق قاعدة التنفيذ (*"لو اختلف التنفيذ مع المواصفة، سجّل القرار بدل تغيير القاعدة بصمت"*):

1. **مواءمة `D-008` (`exams.result_policy`):**
   - في `final.pdf` ص 139: القيمة الافتراضية `DEFAULT 'AFTER_CLOSE'`.
   - وفق القرار المعتمد `D-008`: في الـ MVP تظهر النتيجة والإجابات النموذجية فور التسليم؛ لذا نعتمد `DEFAULT 'IMMEDIATE'` مع الإبقاء على `CHECK (result_policy IN ('IMMEDIATE','AFTER_CLOSE','MANUAL'))` دون حذف أي خيار.
2. **مواءمة `D-014` (مهلة انقطاع 60 ثانية أثناء الامتحان):**
   - في `final.pdf` ص 140: `exam_attempts.submit_reason` يدعم `'STUDENT'` و`'TIMEOUT'` فقط بطول `VARCHAR(10)`، ولا يوجد عمود `last_seen_at`.
   - لتطبيق قرار `D-014` بدقة وموثوقية على مستوى القاعدة: يُقترح في `V004` (`DB-007`) توسيع `submit_reason` إلى `VARCHAR(20)` مع `CHECK (submit_reason IN ('STUDENT','TIMEOUT','DISCONNECT_TIMEOUT'))` وإضافة `last_seen_at TIMESTAMPTZ NOT NULL DEFAULT now()` مع فهرس جزئي أو متابعة عبر Redis Heartbeat. *(مؤشَّر للموافقة قبل تنفيذ `DB-007`).*
3. **مواءمة `D-003` (نسخة PostgreSQL و`uuidv7()`):**
   - `docker-compose.yml` الحالي مضبوط على `postgres:17-alpine` بينما `final.pdf` و`D-003` يستهدفان PostgreSQL 18 لدعم `uuidv7()` الأصيل.
   - تمت معالجة استراتيجية المعرّفات بالكامل في وثيقة `DB-002` (`docs/UUID_AND_INDEX_STRATEGY.md`) مع ترقية `BaseEntity.java` لاستخدام `UUIDv7` من طبقة التطبيق (Hibernate 7) ليعمل على PG17 وPG18 بسلاسة، ويُوصى بترقية صورة Docker إلى `postgres:18-alpine` في `DB-003`/`DB-011`.
