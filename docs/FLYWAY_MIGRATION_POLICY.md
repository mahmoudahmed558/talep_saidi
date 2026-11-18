# سياسة إدارة ترحيل قواعد البيانات بـ Flyway — منصة طالب صعيدي (`DB-003`)

- **المهمة:** `DB-003` — إعداد Flyway ومجلد migrations
- **الاعتماديات:** `ARC-010` (حزم Maven المعتمدة), `DB-001` (قاموس البيانات), `DB-002` (استراتيجية المعرّفات والفهارس)
- **المصدر المرجعي:** `final.pdf` (ص 47، ص 134–143) + `DECISION_LOG.md` (`D-003`)
- **المسار الأساسي لملفات الترحيل:** `src/main/resources/db/migration/`

---

## 1. الأهداف والمبادئ الحاكمة (Core Objectives)

1. **قاعدة البيانات كحقيقة وحيدة موحدة:** لا يتم الاعتماد على JPA/Hibernate لإنشاء أو تعديل الجداول (`spring.jpa.hibernate.ddl-auto: validate` دائماً في الإنتاج والتطوير المحلي).
2. **التطور التكراري الآمن (Deterministic Schema Evolution):** يتم بناء أي بيئة جديدة (تطوير، اختبار، Staging، إنتاج) من الصفر عبر تشغيل ملفات الترحيل بالتسلسل الدقيق.
3. **عدم تعديل أي ملف ترحيل طُبّق (Immutability):** ملف الـ Migration الذي نُفّذ في أي بيئة لا يُعدّل أبداً لأن Flyway يتحقق من البصمة الرقمية (`Checksum`)؛ أي تصحيح يكون بملف جديد تالٍ (`Roll-forward`).

---

## 2. قواعد تسمية ملفات الترحيل (Naming & Versioning Standards)

تلتزم جميع ملفات الترحيل بالمعيار القياسي الصارم:
$$\mathbf{V\langle Version\rangle\_\_\langle description\_in\_snake\_case\rangle.sql}$$

### الشروط الإلزامية:
1. **البادئة:** حرف `V` كبير يليه رقم تسلسلي من 3 خانات بصفر بادئ (مثال: `V001`, `V002`, ..., `V006`) لضمان الترتيب الأبجدي والرقمي المتطابق.
2. **الفاصِل:** علامتان سفليتان متتاليتان **`__`** (`Double Underscore`).
3. **الوصف:** كلمات بالإنجليزية بحروف صغيرة مفصولة بشرطة سفلية واحدة (`snake_case`) توضح محتوى الموديول (مثال: `identity`, `catalog`, `assessment`).
4. **الامتداد:** `.sql` دائماً بحروف صغيرة.

### خريطة ملفات الترحيل المعتمدة للـ MVP:

| رقم الملف | اسم الملف | الموديولات المشمولة | الجداول المنشأة |
|---|---|---|---|
| `V001` | `V001__identity.sql` | `identity`, `teacherspace` | `users`, `student_profiles`, `teacher_profiles`, `teacher_staff`, `staff_permissions`, `devices`, `refresh_tokens`, `otp_challenges` |
| `V002` | `V002__catalog.sql` | `catalog`, `media` | `courses`, `course_sections`, `video_assets`, `lessons`, `lesson_attachments`, `learning_paths`, `learning_path_courses` |
| `V003` | `V003__enrollment_learning.sql` | `enrollment`, `learning` | `enrollments`, `activation_code_batches`, `activation_codes`, `lesson_progress` |
| `V004` | `V004__assessment.sql` | `assessment`, `grading` | `questions`, `question_options`, `exams`, `exam_questions`, `exam_question_options`, `exam_attempts`, `attempt_answers` |
| `V005` | `V005__platform.sql` | `review`, `notification`, `audit`, `common` | `content_reviews`, `notifications`, `audit_log`, `shedlock` |
| `V006` | `V006__exam_freeze_and_tuning.sql` | `assessment` | دوال وتريجرز التجميد `forbid_frozen_exam_change` + ضبط `fillfactor = 80` و`autovacuum` لـ `exam_attempts` |

---

## 3. إعدادات Flyway في Spring Boot (`application.yml`)

تم تثبيت الإعدادات القياسية لـ Flyway في `application.yml`:

```yaml
spring:
  flyway:
    enabled: true
    baseline-on-migrate: true
    baseline-version: 0
    locations: classpath:db/migration
    validate-on-migrate: true
    clean-disabled: true
    out-of-order: false
```

### مبررات خيارات الضبط:
- **`baseline-on-migrate: true`:** يسمح لـ Flyway ببدء إدارة قاعدة بيانات قائمة دون أخطاء عند إدراج نقطة أساس (`Baseline Version 0`).
- **`validate-on-migrate: true`:** يفحص مطابقة الـ `Checksum` والملفات مع سجل `flyway_schema_history` قبل كل تشغيل؛ إذا تم التلاعب بملف سابق يرفض التطبيق الإقلاع فوراً.
- **`clean-disabled: true`:** قفل أمان حاسم لمنع أي أمر `flyway clean` عرضي من مسح بيانات الجداول.
- **`out-of-order: false`:** يمنع تشغيل ملفات بأرقام إصدار سابقة تم إدخالها متأخرة، مما يضمن تسلسل الانتقال الزمني.

---

## 4. استراتيجية تعديل الجداول بدون توقف (Expand / Contract Pattern)

عند الحاجة لتعديل أو إعادة تسمية عمود أو جدول في مرحلة الإنتاج مستقبلاً:
1. **مرحلة التوسيع (Expand):** إضافة العمود الجديد كـ `NULLABLE` أو بقيمة افتراضية آمنة في ملف ترحيل جديد (`V007`).
2. **مرحلة التعايش (Dual-Write / Read):** نشر كود التطبيق ليكتب في العمودين القديم والجديد ويقرأ من القديم.
3. **مرحلة ترحيل البيانات القديمة (Backfill):** تشغيل سكريبت تحديث على دفعات صغيرة لتعبئة بيانات الصفوف القديمة.
4. **مرحلة التحويل (Switch):** تحديث كود التطبيق ليقرأ ويكتب من العمود الجديد فقط.
5. **مرحلة الانكماش (Contract):** حذف العمود القديم في ملف ترحيل لاحق (`V008`).

---

## 5. قواعد الأمان وصلاحيات مستخدمي قاعدة البيانات (Database Security)

في بيئة الإنتاج وStaging، يتم فصل المستخدمين:
1. **مستخدم التطبيق التشغيلي (`taleb_app`):**
   - يملك صلاحيات `SELECT`, `INSERT`, `UPDATE`, `DELETE` على جداول الأعمال.
   - يملك `SELECT`, `INSERT` فقط على جدول `audit_log` (يُحظر عليه `UPDATE` و`DELETE` نهائياً).
   - **لا يملك أي صلاحيات DDL** (`CREATE`, `ALTER`, `DROP`).
2. **مستخدم ترحيل الـ Schema (`taleb_flyway`):**
   - يملك صلاحيات `DDL` كاملة داخل `schema public`.
   - يُستخدم فقط أثناء خطوة النشر (`CI/CD Pipeline` أو حاوية تهيئة منفصلة `Init Container`) قبل إطلاق نُسخ التطبيق متعددة الحاويات.

---

## 6. مواءمة بيئة التشغيل المحلية وDocker مع PostgreSQL 18

- تم تحديث [docker-compose.yml](file:///d:/elsaidi_ya_3am/TalebSaidi/docker-compose.yml) لاعتماد صورة **`postgres:18-alpine`** الرسمية.
- تم ضبط مسار التخزين الداخلي للحاوية على **`/var/lib/postgresql`** لمراعاة التغيير الهيكلي الرسمي في PostgreSQL 18 وتجنب خطأ تعليق الحاوية.
- يتم تفعيل فحص الجاهزية التلقائي:
  ```yaml
  healthcheck:
    test: ["CMD-SHELL", "pg_isready -U postgres -d taleb_saidi"]
    interval: 10s
    timeout: 5s
    retries: 5
  ```
