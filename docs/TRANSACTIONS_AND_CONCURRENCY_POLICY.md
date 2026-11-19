# سياسة المعاملات وإدارة التزامن (Transactions & Concurrency Policy)
## منصة طالب صعيدي (Taleb Saidi LMS)

---

### 1. نظرة عامة والهدف المعماري (Overview & Architecture Goals)
تخدم منصة "طالب صعيدي" نموذج تعليمي متعدد المعلمين والطلاب في صعيد مصر، وتتميز بأنماط وصول ذات كثافة تزامن فائقة (High Concurrency Spikes) خلال:
1. **مواسم استرداد أكواد التفعيل (Flash Code Redemptions):** آلاف الطلاب يقومون بإدخال كروت الشحن والأكواد في نفس اللحظة فور نزول المذكرات والكورسات.
2. **نوافذ الامتحانات المجدولة (High-Volume Exam Windows):** آلاف الطلاب يبدأون الامتحان في نفس الدقيقة، وتتدفق عمليات الحفظ التلقائي للإجابات (Draft Autosaves) كل بضع ثوانٍ عبر اتصالات إنترنت غير مستقرة (2G/3G/4G).
3. **المعالجات الخلفية المجدولة (Clustered Background Cron Jobs):** إغلاق وتصحيح الامتحانات المنتهية صلاحيتها تلقائياً ومزامنة تشفير الفيديو عبر عدة عقد خوادم (Clustered Nodes).

لضمان سلامة البيانات المطلقة (ACID) ومنع السباقات (Race Conditions) وتجنب الاختناقات (Deadlocks)، تتبع المنصة سياسة تزامن ومعاملات دقيقة تجمع بين الأنماط الذرية على مستوى محرك قاعدة البيانات PostgreSQL 18، وضمانات Spring `@Transactional`، والأقفال الموزعة عبر `ShedLock`.

---

### 2. أنماط التزامن الأساسية (Core Concurrency Patterns)

#### النمط الأول: استرداد الأكواد الذري (Atomic Code Redemption)
- **المشكلة:** قد يحاول الطالب (أو روبوتات هجومية / نقرات مزدوجة) استخدام كود التفعيل في عدة طلبات متزامنة في نفس الميلي ثانية.
- **الحل المعماري:** استبعاد فحص `SELECT` المتبوع بـ `UPDATE`، واستبداله بجملة SQL ذرية مشروطة واحدة مع قفل الصف (Row-level Lock):
  ```sql
  UPDATE activation_codes
  SET status = 'USED',
      used_by = :studentId,
      used_at = CURRENT_TIMESTAMP
  WHERE code_hash = :codeHash
    AND status = 'NEW'
  RETURNING id, batch_id;
  ```
- **الضمانات:**
  - ينفذ محرك PostgreSQL جملة `UPDATE` بشكل ذري تماماً. أول معاملة تصل إلى الصف تحصل على القفل الحصري وتغير الحالة من `NEW` إلى `USED`.
  - كافة المعاملات المتزامنة الأخرى التي تقرأ الصف تنتظر حتى تنتهي الأولى، وعندما تتحقق من الشرط `status = 'NEW'` تجده غير محقق، فتعود بعدد أسطر محدثة `0` (Zero rows affected).
  - عند نجاح التحديث، يتم تسجيل الاشتراك في جدول `enrollments` في نفس المعاملة (مع مراعاة القيد الفريد `ux_enrollment_student_course`).

---

#### النمط الثاني: الحفظ التلقائي لمسودات الإجابات المشروط (Conditional Exam Autosave)
- **المشكلة:** يرسل تطبيق الطالب تحديثات دورية (Autosave Pings) كل 15-30 ثانية لتحديث مسودة الإجابات `answers_draft` (JSONB). في حال انقطاع الشبكة أو التلاعب بساعة العميل، قد تصل إجابات متأخرة بعد انتهاء وقت الامتحان القانوني.
- **الحل المعماري (وفق القرار D-014):**
  - تحديث مشروط يدمج رقعة الـ JSONB ويفحص الموعد النهائي مع فترة سماح لشبكات الاتصالات قدرها 5 ثوانٍ (`INTERVAL '5 seconds'`):
  ```sql
  UPDATE exam_attempts
  SET answers_draft = answers_draft || :jsonPatch::jsonb,
      last_seen_at = CURRENT_TIMESTAMP
  WHERE id = :attemptId
    AND status = 'IN_PROGRESS'
    AND CURRENT_TIMESTAMP <= deadline_at + INTERVAL '5 seconds'
  RETURNING id;
  ```
- **الضمانات:**
  - إذا انتهت فترة الامتحان (`CURRENT_TIMESTAMP > deadline_at + 5s`) أو كانت المحاولة قد سُلِّمت مسبقاً (`status != 'IN_PROGRESS'`)، يعود التحديث بـ `0` أسطر متأثرة.
  - يرفض السيرفر فوراً حفظ أي تعديلات بعد انتهاء الوقت دون الحاجة إلى أقفال متشائمة مطولة.
  - بفضل ضبط التخزين `fillfactor=80` على جدول `exam_attempts` (المقرر في `V006`), تتم هذه التحديثات كـ Heap-Only Tuples (HOT) دون إجهاد فهارس الجدول أو تضخم ملفات التخزين.

---

#### النمط الثالث: مجدول التسليم التلقائي الموزع (Auto-Submit Scheduler with SKIP LOCKED)
- **المشكلة:** عندما تنتهي مهلة الامتحان لطالب انقطع اتصاله بالإنترنت، يجب على النظام تسليم محاولته تلقائياً وتصحيحها. عند تشغيل المنصة في بيئة موزعة تضم عدة خوادم (Nodes)، يجب منع الخوادم من سحب نفس المحاولة المنتهية في نفس الوقت لتجنب تكرار التصحيح أو حدوث Lock Contention.
- **الحل المعماري:**
  - استعلام سحب دفعات (Batching) يعتمد على `FOR UPDATE SKIP LOCKED`:
  ```sql
  SELECT id
  FROM exam_attempts
  WHERE status = 'IN_PROGRESS'
    AND deadline_at + INTERVAL '5 seconds' < CURRENT_TIMESTAMP
  ORDER BY deadline_at ASC
  LIMIT :batchSize
  FOR UPDATE SKIP LOCKED;
  ```
- **الضمانات:**
  - كل خادم يقفل دفعة المحاولات الخاصة به حصرياً.
  - إذا صادف خادم آخر محاولات مقفولة من خادم زميل، يتجاوزها فوراً دون انتظار (`SKIP LOCKED`) وينتقل للمحاولات التالية.
  - إنتاجية متدرجة خطياً (Zero-Lock Contention Scalability).

---

#### النمط الرابع: حصرية المحاولة النشطة للطالب (BR-08 Enforcement)
- **المشكلة:** منع الطالب من فتح أكثر من محاولة جارية في نفس الوقت للامتحان نفسه عبر التلاعب بالمتصفحات أو الأجهزة.
- **الحل المعماري:**
  - فهرس فريد جزئي تم تأسيسه في `V004__assessment.sql`:
  ```sql
  CREATE UNIQUE INDEX ux_attempt_one_active
  ON exam_attempts (exam_id, student_id)
  WHERE status = 'IN_PROGRESS';
  ```
- **الضمانات:** محرك PostgreSQL يرفض بشكل قاطع على مستوى البنية أي محاولة إدخال لمحاولة ثانية بالحالة `IN_PROGRESS`، مما يحسم التزامن على مستوى قاعدة البيانات مباشرة.

---

#### النمط الخامس: القفل الموزع للوظائف المجدولة (Distributed ShedLock)
- **المشكلة:** بعض المهام الدورية للمنصة (مثل تقارير الإحصائيات الليلية، ومزامنة روابط الفيديوهات، وتنظيف الجلسات المنتهية) يجب ألا تنفذ إلا على خادم واحد فقط في اللحظة الواحدة عبر العنقود (Cluster).
- **الحل المعماري:**
  - تم إنشاء جدول `shedlock` في `V005__platform.sql` متوافق مع مكتبة `ShedLock`:
  ```sql
  CREATE TABLE shedlock (
      name VARCHAR(64) PRIMARY KEY,
      lock_until TIMESTAMP WITH TIME ZONE NOT NULL,
      locked_at TIMESTAMP WITH TIME ZONE NOT NULL,
      locked_by VARCHAR(255) NOT NULL
  );
  ```
- **الضمانات:** يضمن عدم تداخل المهام المجدولة الفردية، مع تحرير تلقائي في حال سقوط الخادم عبر شرط انتهاء صلاحية القفل `lock_until`.

---

### 3. إعدادات ومستويات عزل المعاملات (Transaction Boundaries & Isolation)

| البعد | السياسة المعتمدة | التبرير |
| :--- | :--- | :--- |
| **مستوى العزل الافتراضي** | `READ COMMITTED` | التوازن المثالي بين الأداء ومنع القراءات الوسخة (Dirty Reads)، وهو المستوى الافتراضي لمحرك PostgreSQL 18. |
| **القفل المتشائم (Pessimistic Locking)** | `LockModeType.PESSIMISTIC_WRITE` / `FOR UPDATE` | يُستخدم حصرياً في المعاملات التي تحتاج قراءة بيانات مشتركة وتعديلها في خطوة لاحقة تعتمد على القيمة السابقة. |
| **القفل المتفائل (Optimistic Locking)** | `@Version` على الكيانات المشتقة من `BaseEntity` | حماية الكيانات من التعديلات المتزامنة غير المتوقعة (Lost Updates) مع رفض الطلب المتأخر برمي `OptimisticLockException`. |
| **مهلة المعاملة (Timeout)** | `@Transactional(timeout = 10)` | منع أي معاملة بطيئة من حجز خيوط الاتصال (Connections) في تجمع HikariCP، مع ضبط `statement_timeout = 30s` على مستوى قاعدة البيانات. |
| **سياسة التراجع (Rollback Policy)** | `rollbackFor = Exception.class` | التراجع الحتمي عن كافة عمليات DML في حال حدوث أي خطأ غير معالج أو مخالفة للقيود التجارية والبرمجية. |

---

### 4. إرشادات تجنب الاختناق المتبادل (Deadlock Prevention Rules)
1. **الترتيب الموحد للموارد (Consistent Resource Ordering):**
   - عند الحاجة لقفل أكثر من كيان في نفس المعاملة (مثلاً قفل حساب الطالب وحساب المعلم)، يتم الترتيب دائماً حسب المعرف الأساسي تصاعدياً (`ORDER BY id ASC`).
2. **قصر المعاملات (Short-Lived Transactions):**
   - لا يجوز إطلاقاً استدعاء خدمات خارجية (مثل إرسال رسائل SMS، رفع ملفات إلى S3/Bunny.net، أو التواصل مع بوابات الدفع) داخل نطاق `@Transactional`.
   - يتم تنفيذ التكامل الخارجي قبل فتح المعاملة أو بعد إنهائها بنجاح عبر أحداث النطاق (Domain Events / `@TransactionalEventListener(phase = AFTER_COMMIT)`).
3. **التراجع التلقائي عند كسر القيود (Constraint-driven Rollback):**
   - كافة القيود المرجعية (`FOREIGN KEY`) وقيود الفحص (`CHECK`) وقيود التفرد (`UNIQUE`) تُعامل كخط دفاع أول يفرض التراجع الكامل للمعاملة دون ترك بيانات يتيمة أو متضاربة.
