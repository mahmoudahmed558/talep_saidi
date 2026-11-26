# سياسة إدارة الأسرار وتحديث الاعتماديات (Secrets & Dependency Governance — `OPS-014`)

## 1. المبادئ الحاكمة (Zero Secrets in Git / Images / Logs)
1. **منع الأسرار في Git:** كافة ملفات `.env` و`.env.*` مستثناة في `.gitignore` و`.dockerignore`، ويُفحص كل التزام برمجي (`Commit` / `PR`) آلياً عبر **Gitleaks** وفق قواعد [`.gitleaks.toml`](../../.gitleaks.toml).
2. **منع الأسرار في صور الحاويات:** ملف [`Dockerfile`](../../Dockerfile) لا يحتوي على أي `ENV` سري ولا ينسخ أي ملف بيئة؛ تُمرر جميع الأسرار وقت التشغيل حصراً من مدير أسرار السحابة أو من ملف `/opt/taleb-saidi/.env` بصلاحيات `chmod 0600` ومالك `root:root`.
3. **عزل أسرار البيئات (`Staging != Production`):** يُحظر تماماً إعادة استخدام أي مفتاح (`JWT_SECRET`, `OTP_HMAC_SECRET`, `ACTIVATION_CODE_HMAC_SECRET`, `BUNNY_STREAM_API_KEY`, `BACKUP_PASSPHRASE`, `POSTGRES_PASSWORD`) بين بيئة `staging` وبيئة `prod`.
4. **تقنية الأقل صلاحية لقاعدة البيانات (`Least Privilege`):**
   - حساب `lms_owner`: يُستخدم حصرياً لتشغيل هجرات `Flyway`.
   - حساب `lms_app`: حساب التطبيق وقت التشغيل (`DML` فقط دون `DDL`)، ويملك على جدول `audit_log` صلاحيتي `SELECT, INSERT` فقط دون `UPDATE` أو `DELETE` (بالإضافة إلى `trg_audit_log_append_only`)، وفق [`init-least-privilege-roles.sql`](../../ops/sql/init-least-privilege-roles.sql).

## 2. جدول تدوير المفاتيح الدوري وعند الاشتباه (Key Rotation Policy)
| المفتاح / السر | متغير البيئة | دورية التدوير | أثر التدوير وخطة الانتقال |
|---|---|---|---|
| مفتاح توقيع جلسات JWT | `JWT_SECRET` | كل 6 أشهر أو فوراً عند الاشتباه | تسجيل خروج فوري للجلسات الحالية (15 دقيقة عمر التوكن)؛ يتم في نافذة الصيانة الفجرية (03:00 ص). |
| مفتاح تشفير النسخ الاحتياطية | `BACKUP_PASSPHRASE` | كل 12 شهراً | يُحفظ الإصدار القديم في الخزنة لفك النسخ التاريخية ضمن نافذة الاحتفاظ. |
| مفاتيح Bunny Stream وSMS | `BUNNY_STREAM_*`, `SMS_API_KEY` | كل 6 أشهر | توليد مفتاح ثانوي من لوحة المزود -> تحديث `.env` -> نشر متدرج عبر `deploy.sh` -> إلغاء المفتاح القديم. |
| كلمات مرور PostgreSQL وRedis | `DB_PASSWORD`, `REDIS_PASSWORD` | كل 6 أشهر | تحديث كلمة مرور `lms_app` ثم تدوير الحاويات عبر `deploy.sh`. |
| مفاتيح HMAC للأكواد والـ OTP | `ACTIVATION_CODE_HMAC_SECRET` | ثابتة (تُدوّر فقط عند حادث أمني مع إعادة التجزئة) | مرتبطة بـ `activation_codes.code_hash`؛ لا تُغيّر عشوائياً. |

## 3. دورية فحص وتحديث الاعتماديات والصور (Dependency & Image Cadence)
- **كل Pull Request:** فحص أسرار `Gitleaks` + بناء واختبار كامل.
- **كل Merge إلى `main` (في `cd.yml`):**
  - فحص صورة الحاوية عبر **Trivy** (`CRITICAL,HIGH` مع `exit-code: 1`).
  - توليد قائمة مكونات البرمجيات **SBOM** بصيغة `SPDX JSON` وإرفاقها مع مخرجات الإصدار.
- **شهرياً (خارج أسبوع الامتحانات):**
  - تشغيل فحص الثغرات في مكتبات Maven وNPM (`./mvnw versions:display-dependency-updates`, `npm audit`).
  - تحديث وسوم صور الأساس المثبتة (`eclipse-temurin:21.x-jre-jammy`, `postgres:18.x`, `redis:7.4-alpine`, `nginx:1.27.x-alpine`) واختبارها على `Staging` قبل `Production`.
