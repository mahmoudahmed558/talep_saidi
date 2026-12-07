# تقرير التحقق والإغلاق — Wave C3 (Logging, Staging Egress, CD Pipeline & Env Naming)
## Taleb Saidi LMS — `PROD-CFG-12` & `PROD-CFG-13`

- **التاريخ:** `2026-12-07`
- **الفرع:** `release/rc-2026-12`
- **Wave C2 Documentation Base HEAD:** `b19bebc0eb2660401021b4acdd61d3f64c2d6f60`
- **Wave C3 Code Commit SHA:** `a77e0d8cd51fb955386b10f6e0b3472b9c8be8e3`
- **النطاق المعتمد:** `PROD-CFG-12` (P1) و`PROD-CFG-13` (P2) فقط
- **الحالة النهائية:** ✅ **`FIXED_VERIFIED` (`2/2` بنود مُغلقة بأدلة تشغيلية وحاويات حية)**

---

## 1. ملخص تنفيذي للتغييرات المنفذة

| البند | الخطورة | المشكلة الأصلية | الإصلاح المعتمد | الملفات المعدلة |
|---|---|---|---|---|
| **`PROD-CFG-12`** | `P1` | 1) اشتراك `app-1` و`app-2` في ملف Log واحد (`prod_applogs:/app/logs`) يسبب تضارب RollingFileAppender، 2) افتقار `Staging` إلى `egress_net` لاختبار Bunny/SMS مع بقاء DB/Redis معزولين، 3) خط `CD` لا يبني `frontend/dist` أو صورة Frontend من نفس `Git SHA` ولم يحتوي `frontend/Dockerfile` على إعداد SPA `try_files`. | 1) توحيد السجلات في `staging,prod,migrate` على `stdout` فقط بصيغة **Structured NDJSON** (`MaskedJsonLogLayout`) وتفعيل تدوير Docker `json-file` (`max-size`, `max-file`, `compress: true`) على كافة الحاويات وإلغاء `prod_applogs`، مع توسيع `SensitiveLogMasker` لتقنيع Raw 3-segment JWT وNumeric JSON OTP؛ 2) إضافة `egress_net` إلى `ops/docker-compose.staging.yml` لـ `app-1`/`app-2` فقط مع إبقاء `postgres`/`redis`/`prometheus`/`grafana` على `internal_net` (`internal: true`) فقط؛ 3) إضافة `frontend/nginx-spa.conf` و`frontend/.dockerignore` وتحديث `frontend/Dockerfile` و`.github/workflows/cd.yml` لبناء `frontend/dist` وصورتي Backend + Frontend بنفس `org.opencontainers.image.revision=${GITHUB_SHA}` مع فحص تطابق SHA والمستخدمين غير الجذريين (`10001:10001` و`101`) وحصر `workflow_run` على `main` فقط مع بوابة اعتماد يدوي لـ `production`. | `src/main/resources/logback-spring.xml`, `SensitiveLogMasker.java`, `SensitiveLogAndObservabilityUnitTest.java`, `ops/docker-compose.prod.yml`, `ops/docker-compose.staging.yml`, `frontend/nginx-spa.conf`, `frontend/.dockerignore`, `frontend/Dockerfile`, `.github/workflows/cd.yml` |
| **`PROD-CFG-13`** | `P2` | تضارب أسماء متغيرات البيئة في `GO_LIVE_READINESS_CHECKLIST_AND_GONOGO.md` (`JWT_SECRET_BASE64`, `SMS_PROVIDER_API_KEY`, `BACKUP_ENCRYPTION_PASSPHRASE`) مقارنةً بكود Java وCompose و`.env.example`. | توحيد أسماء المتغيرات دون تغييرات عشوائية: مطابقة `GO_LIVE_READINESS_CHECKLIST_AND_GONOGO.md` و`.env.example` مع أسماء Java/Compose المعتمدة (`JWT_SECRET`, `SMS_API_KEY`, `BACKUP_PASSPHRASE` / `BACKUP_PASSPHRASE_FILE`, `DB_USER`, `DB_PASSWORD`, `DB_MIGRATOR_USER`, `DB_MIGRATOR_PASSWORD`, `REDIS_PASSWORD`, `CORS_ALLOWED_ORIGINS`, `TRUSTED_PROXY_CIDRS`, `TURNSTILE_SECRET`, `PROMETHEUS_SCRAPE_TOKEN_FILE_HOST`, `ALERT_WEBHOOK_URL_FILE_HOST`). | `docs/release/GO_LIVE_READINESS_CHECKLIST_AND_GONOGO.md`, `.env.example` |

---

## 2. نتائج التحقق على المجموعات الثلاث (`PROD-CFG-12`) + توحيد الأسماء (`PROD-CFG-13`)

### المجموعة 1: Structured NDJSON Logging + Docker Rotation + عدم تسريب الأسرار
1. **`logback-spring.xml`:**
   - الملف التعريفي `staging,prod,migrate` يخرج على `CONSOLE_JSON` (`ConsoleAppender` + `MaskedJsonLogLayout`) فقط، دون أي `RollingFileAppender` أو `ROLLING_JSON_FILE` أو `converterClass` المهملة.
2. **تدوير Docker `json-file` (`docker compose --profile migrate config`):**
   - `ops/docker-compose.prod.yml`: **PASS** (`PROD_COMPOSE_RC=0`) — تفعيل `driver: json-file` (`max-size: 50m`, `max-file: 10`, `compress: true`) على جميع الخدمات الـ 10 (بما فيها `db-migrate`, `app-1`, `app-2`, `nginx`, `postgres`, `redis`, `prometheus`, `alertmanager`, `grafana`) مع إزالة `prod_applogs` و`/app/logs` بالكامل (`PROD_HAS_APPLOGS_VOLUME: False`).
   - `ops/docker-compose.staging.yml`: **PASS** (`STAGING_COMPOSE_RC=0`) — تفعيل `driver: json-file` (`max-size: 25m`, `max-file: 5`, `compress: true`) على جميع الخدمات الـ 9.
3. **اختبار تقنيع الأسرار وبيانات PII في مخرجات NDJSON (`SensitiveLogAndObservabilityUnitTest`):**
   - **`5/5 PASS (0 Failures, 0 Errors, 0 Skipped)`**
   - تم التحقق عملياً من أن `MaskedJsonLogLayout` ينتج سطراً واحداً صالحاً كـ JSON (`NDJSON`) ويخفي بالكامل:
     - `Bearer <token>` -> `Bearer [REDACTED]`
     - Raw 3-segment JWT (`eyJ...` بما فيها التوقيعات المنتهية بـ `-` أو `_`) -> `[JWT_REDACTED]`
     - `otp=918273`, `"otp":"849201"`, `"otp":445566` -> `[REDACTED]`
     - `password`, `refreshToken`, `apiKey`, `secret` -> `[REDACTED]`
     - أكواد التفعيل (`XXXX-XXXX-XXXX-XXXX`) -> `****-****-****-****`
     - أرقام الهواتف المصرية بجميع صيغها (`010/011/012/015`, `+20`, `0020`) -> `01X****XXXX`

### المجموعة 2: Staging Egress وعزل PostgreSQL وRedis (اختبار شبكات Docker حي)
تم تشغيل اختبار شبكي فعلي على Docker Engine (`29.8.2`) يحاكي طوبولوجيا `ops/docker-compose.staging.yml` بشبكتين: `internal_net` (`--internal`) و`egress_net` (`bridge`):

| الحاوية / الطبقة | الشبكات المتصلة | الاتصال الداخلي بـ Redis (`6379`) | DNS خارجي (`video.bunnycdn.com` & `challenges.cloudflare.com`) | HTTPS خارجي (TLS Handshake) | النتيجة |
|---|---|---|---|---|---|
| **`app` (Staging App Tier)** | `internal_net` + `egress_net` | `INTERNAL_REDIS_OK` | `video.bunnycdn.com -> 203.23.179.87`<br>`challenges.cloudflare.com -> 104.18.94.41` | `https://video.bunnycdn.com/library -> HTTP_404` (TLS نجح)<br>`https://challenges.cloudflare.com/turnstile/v0/api.js -> HTTP_302` (`wget` -> `HTTPS_TURNSTILE_OK`) | ✅ `PASS` |
| **`postgres` / `redis` (Isolated Data Tier)** | `internal_net` فقط (`internal: true`) | `INTERNAL_REDIS_OK` | `DNS_BLOCKED_AS_EXPECTED` | `EGRESS_BLOCKED_AS_EXPECTED` | ✅ `PASS` |

### المجموعة 3: CI/CD، تضمين `frontend/dist`، توجيه SPA، وتطابق `Git SHA`
1. **بناء وتشغيل حاوية `frontend/Dockerfile` فعلياً على Docker:**
   - سياق البناء تقلص من `244.72MB` (`144s`) إلى **`7.77kB` (`0.5s`)** بعد إضافة `frontend/.dockerignore`.
   - التحقق من هوية الصورة وعلامة الـ SHA:
     - `FRONTEND_IMAGE_USER=101` (غير جذري — `nginxinc/nginx-unprivileged:1.27.3-alpine`)
     - `FRONTEND_IMAGE_REV=b19bebc0eb2660401021b4acdd61d3f64c2d6f60` (`FRONTEND_SHA_MATCH=True`)
   - اختبارات HTTP الحية ضد الحاوية (`127.0.0.1:18088 -> 8080`):
     - `GET /` -> `200 OK`, `<div id="root">`, `Cache-Control: no-cache`, `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY` ✅
     - `GET /courses/physics-3rd-sec/lesson-42` (مسار SPA عميق) -> `200 OK`, `<div id="root">` (`try_files $uri $uri/ /index.html`) ✅
     - `GET /assets/index-Tvp_nukd.js` -> `200 OK`, `Cache-Control: public, max-age=31536000, immutable` ✅
     - `GET /assets/does-not-exist-404.js` -> `404 Not Found` (لا يُرجع `index.html` لملفات assets المفقودة) ✅
2. **تدقيق `.github/workflows/cd.yml`:**
   - يبني `frontend/dist` (`npm ci`, `typecheck`, `test`, `build`) ويرفعه كـ Artifact مرتبط بالوسم `frontend-dist-${sha_tag}`.
   - يبني صورتي `backend:${sha_tag}` و`frontend:${sha_tag}` من **نفس `${GITHUB_SHA}`** (`org.opencontainers.image.revision=${GITHUB_SHA}`) ويتحقق برمجياً من `BE_USER=10001:10001` و`FE_USER=101` و`BE_REV == FE_REV == GITHUB_SHA` قبل `Trivy` و`SBOM` و`docker push`.
   - `workflow_run` مقيد بـ `branches: [main]` فقط -> **لا يوجد أي Deployment تلقائي من `release/**` إلى Staging أو Production**.
   - `deploy-production` مشروط بـ `github.event_name == 'workflow_dispatch' && inputs.environment == 'production'` + GitHub `environment: production` (بوابة موافقة بشرية مستقلة).

### التحقق من `PROD-CFG-13` (توحيد أسماء متغيرات البيئة)
- فحص شامل عبر كامل المستودع (`src/`, `ops/`, `docs/`, `.github/`, `.env.example`): **`ZERO_LEGACY_NAMES_ACROSS_REPO: PASS`** (صفر بقايا لـ `JWT_SECRET_BASE64` أو `SMS_PROVIDER_API_KEY` أو `BACKUP_ENCRYPTION_PASSPHRASE`).
- تطابق تام لأسماء المتغيرات الإنتاجية الحرجة بين `application*.yml` و`ops/docker-compose.*.yml` و`.env.example` و`docs/release/GO_LIVE_READINESS_CHECKLIST_AND_GONOGO.md` (بما فيها `TRUSTED_PROXY_CIDRS` و`CORS_ALLOWED_ORIGINS` وملفات Docker Secrets).

---

## 3. سلامة Git والملفات المحمية

- **Wave C3 Code Commit:** `a77e0d8cd51fb955386b10f6e0b3472b9c8be8e3` على `release/rc-2026-12`.
- **الملفات المحلية المحمية:** `run-local.ps1` و`src/main/resources/application-local.yml` لم تُعدل ولم تُضف إلى Git.
- **قاعدة بيانات المالك المحلية (`localhost:5432`):** لم تُمس نهائياً.
- **Gitleaks Full History Scan:** `96 commits scanned` -> **`0 leaks found`**.
- **النسخ الاحتياطية قبل التعديل:** محفوظة في مجلد `scratch/backups/wave-c3/` خارج المستودع.
