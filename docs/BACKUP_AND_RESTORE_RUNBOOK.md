# دليل النسخ الاحتياطي والاستعادة من الكوارث (Backup & Disaster Recovery Runbook)
## منصة طالب صعيدي (Taleb Saidi LMS)

---

### 1. الأهداف ومستويات الخدمة (SLA & Recovery Objectives)
تلتزم منصة "طالب صعيدي" بمعايير حماية البيانات واستمرارية الخدمة المحددة في الوثيقة المعمارية (`final.pdf` ص 40، 48):
- **الهدف الزمني لاستعادة البيانات (RTO - Recovery Time Objective):** `<= 60 دقيقة` للعودة بالخدمة كاملة في حال الانهيار الشامل.
- **الهدف لنقطة استعادة البيانات (RPO - Recovery Point Objective):** `<= 15 دقيقة` كأقصى فقد محتمل للبيانات عبر تسجيل سجلات المعاملات المستمر (WAL Archiving).

---

### 2. البنية متعددة المستويات للنسخ الاحتياطي (Multi-Tier Backup Architecture)

```
       [ PostgreSQL 18 Database Engine ]
         |                         |
         | (Daily @ 03:00 AM)      | (Continuous Archiving)
         v                         v
 [ Tier 1: Logical Dump ]   [ Tier 2: WAL Archive (PITR) ]
   (pg_dump -Fc + SHA256)      (16MB WAL Segments)
         |                         |
         +------------+------------+
                      |
                      v
       [ Encrypted Object Storage (S3) ]
         - AES-256 Server-Side Encryption
         - 30-Day Retention Lifecycle
         - Geo-Redundant Replication
```

#### المستوى الأول: النسخ المنطقي اليومي الشامل (Tier 1: Daily Full Logical Backups)
- **الأداة:** `pg_dump` بصيغة الأرشيف المخصصة المدمجة (`-Fc` Custom Format).
- **الميزات:**
  - ضغط داخلي عالي (Zlib Compression) يوفر أكثر من 75% من المساحة.
  - يتضمن جدول المحتويات (Table of Contents - TOC) مما يتيح الاستعادة الانتقائية والتوازي (`-j` parallel jobs).
  - آمن ومتوافق تماماً مع إصدارات PostgreSQL المستقبلية.
- **التوقيت:** يومياً في تمام الساعة 03:00 فجراً (بتوقيت القاهرة) خلال أقل ساعات النشاط.
- **التحقق:** توليد بصمة تجزئة `SHA-256` وتخزينها إلى جانب ملف النسخة الاحتياطية.

#### المستوى الثاني: أرشفة سجلات المعاملات المستمرة (Tier 2: Continuous WAL Archiving / PITR)
- **المبدأ:** تسجيل كل تعديل وتدفق صفحات WAL فور حدوثها إلى التخزين السحابي.
- **الفائدة:** يتيح الاستعادة إلى أي ثانية محددة (Point-in-Time Recovery) خلال آخر 14 يوماً، مما يفي بمتطلب `RPO <= 15 min`.

#### المستوى الثالث: لقطات ما قبل التحديث (Tier 3: Pre-Deployment Snapshots)
- قبل تطبيق أي ترقية أو ملف ترحيل جديد لـ Flyway (`V00x`) في بيئة الإنتاج، يتم أخذ لقطة فورية لقاعدة البيانات لضمان التراجع السريع عند اللزوم.

---

### 3. دليل أوامر العمليات (Operations CLI Reference)

#### 3.1 تنفيذ النسخ الاحتياطي الكامل (Create Full Backup)
```bash
# إنشاء نسخة احتياطية مضغوطة مع حساب بصمة التجزئة
PGPASSWORD="${DB_PASSWORD}" pg_dump \
  -h "${DB_HOST:-localhost}" \
  -p "${DB_PORT:-5432}" \
  -U "${DB_USER:-postgres}" \
  -d "${DB_NAME:-taleb_saidi}" \
  -Fc \
  -Z 6 \
  -v \
  -f "/backups/taleb_saidi_$(date +%Y%m%d_%H%M%S).dump"

# حساب بصمة SHA256 للتأكد من سلامة الملف
sha256sum "/backups/taleb_saidi_$(date +%Y%m%d_%H%M%S).dump" > "/backups/taleb_saidi_$(date +%Y%m%d_%H%M%S).dump.sha256"
```

#### 3.2 فحص محتويات ملف النسخة الاحتياطية (Inspect Dump TOC)
```bash
pg_restore -l "/backups/taleb_saidi_backup.dump" | head -n 30
```

#### 3.3 استعادة قاعدة البيانات بالكامل إلى بيئة نظيفة (Full Restore to Clean Database)
```bash
# 1. إنشاء قاعدة بيانات فارغة للاستعادة
PGPASSWORD="${DB_PASSWORD}" psql -h "${DB_HOST}" -p "${DB_PORT}" -U "${DB_USER}" -d postgres \
  -c "CREATE DATABASE taleb_saidi_restored WITH ENCODING 'UTF8' LC_COLLATE 'C' LC_CTYPE 'C';"

# 2. الاستعادة الكاملة مع تجاهل المالك الأصلي والصلاحيات للسلامة
PGPASSWORD="${DB_PASSWORD}" pg_restore \
  -h "${DB_HOST}" \
  -p "${DB_PORT}" \
  -U "${DB_USER}" \
  -d "taleb_saidi_restored" \
  --clean \
  --if-exists \
  --no-owner \
  --no-privileges \
  -v \
  "/backups/taleb_saidi_backup.dump"
```

#### 3.4 الاستعادة المتوازية لتسريع زمن الإنجاز (Fast Parallel Restore)
لقواعد البيانات الضخمة في الإنتاج، يتم تشغيل الاستعادة بـ 4 خيوط متزامنة:
```bash
PGPASSWORD="${DB_PASSWORD}" pg_restore \
  -h "${DB_HOST}" \
  -p "${DB_PORT}" \
  -U "${DB_USER}" \
  -d "taleb_saidi_restored" \
  -j 4 \
  --no-owner \
  --no-privileges \
  "/backups/taleb_saidi_backup.dump"
```

---

### 4. خطط التعامل مع سيناريوهات الكوارث (Disaster Recovery Procedures)

#### السيناريو الأول: تلف بيانات عرضي أو حذف خطأ (Human Error / Accidental Deletion)
1. تحديد اللحظة الزمنية الدقيقة التي سبقت وقوع الخطأ (مثلاً: `2026-11-19 14:30:00+02`).
2. إيقاف خوادم التطبيق لمنع كتابة بيانات جديدة متضاربة.
3. استعادة أحدث نسخة احتياطية سابقة على خادم بديل (Staging/Drill Database).
4. تفعيل وضع الاستعادة الزمني في ملف إعدادات PostgreSQL:
   ```ini
   restore_command = 'cp /wal_archive/%f %p'
   recovery_target_time = '2026-11-19 14:29:55+02'
   recovery_target_action = 'promote'
   ```
5. تشغيل المحرك حتى يصل إلى النقطة المحددة، ثم التأكد من سلامة الجداول واسترجاع البيانات المتأثرة.

#### السيناريو الثاني: انهيار الخادم أو مركز البيانات بالكامل (Total Datacenter Outage)
1. بناء بنية تحتية جديدة لقاعدة البيانات عبر Terraform أو Docker Compose (PostgreSQL 18.6).
2. استرجاع آخر نسخة احتياطية يومية من التخزين السحابي البعيد (S3).
3. تنفيذ `pg_restore` إلى قاعدة البيانات الجديدة.
4. إعادة توجيه اتصالات المنصة (Spring Boot `SPRING_DATASOURCE_URL`) إلى الخادم الجديد.
5. التحقق من سلامة فهارس Flyway وتشغيل اختبارات الصحة (`/actuator/health`).

---

### 5. بروتوكول التدريب الدوري المؤتمت للاستعادة (Automated Recovery Drill)
لضمان عدم تحول خطة الطوارئ إلى حبر على ورق، يتم إجراء تدريب استعادة مؤتمت (Automated Restore Verification) دورياً:
1. تصدير لقطة تجريبية باستخدام `pg_dump -Fc`.
2. استيرادها بالكامل في قاعدة بيانات معزولة نظيفة باستخدام `pg_restore`.
3. التحقق البرمجي من:
   - وجود كافة الجداول الثلاثين بالكامل.
   - سلامة سجلات الترحيل في `flyway_schema_history` واحتوائها على كافة الترحيلات المطبقة.
   - تطابق عدد الصفوف والقيم في الجداول المحمية.
   - عمل التريجرات والقيود الفرعية بعد الاستعادة (مثل منع تعديل الامتحانات المجمدة BR-07 وحصرية المحاولة النشطة BR-08).
