# دليل تجهيز بيئة Staging وبوابات القطع الخارجي (`EXT-01..EXT-04`)
## Taleb Saidi LMS — Staging Bring-Up, External Provider Cutover, `k6` & PITR SLA Confirmation

- **الغرض:** دليل تشغيلي تنفيذي جاهز للاستخدام فور استئجار خادم Staging (Ubuntu 22.04/24.04 VPS) واستلام مفاتيح المزودات الخارجية (Bunny Stream، SMS/OTP، Cloudflare Turnstile، والنطاق/شهادة TLS).
- **الفرع المعتمد:** `release/rc-2026-12` (بعد نجاح GitHub CI بالكامل على `91433acc2efba72be00282c5f56eeeac05a1d37c` وإغلاق `13/13 PROD-CFG-01..13 = FIXED_VERIFIED`).
- **قاعدة أمان صارمة:** جميع أسرار Staging مستقلة 100% عن Production، ولا تُحفظ أبداً داخل Git أو في السجلات أو صور Docker.

---

## المرحلة 1: تهيئة خادم Staging وـ TLS (`EXT-01`)

1. **تحصين الخادم الأساسي (مرة واحدة):**
   ```bash
   sudo ./ops/scripts/harden-ubuntu-host.sh
   ```
   تأكد من فتح المنافذ `22` (SSH مفتاحي فقط)، `80`، `443` فقط وإغلاق `5432`, `6379`, `8080`, `9090`, `9093`, `3001` خارجياً.
2. **إعداد DNS وشهادة Let's Encrypt TLS لنطاق `staging.<YOUR_DOMAIN>`:**
   ```bash
   sudo certbot certonly --standalone -d staging.<YOUR_DOMAIN>
   sudo mkdir -p /etc/ssl/taleb-saidi-staging
   sudo cp /etc/letsencrypt/live/staging.<YOUR_DOMAIN>/fullchain.pem /etc/ssl/taleb-saidi-staging/
   sudo cp /etc/letsencrypt/live/staging.<YOUR_DOMAIN>/privkey.pem /etc/ssl/taleb-saidi-staging/
   sudo chmod 600 /etc/ssl/taleb-saidi-staging/privkey.pem
   ```
3. **إنشاء `.env.staging` وملف Docker Secret للـ Prometheus:**
   ```bash
   cp .env.staging.example .env.staging
   chmod 600 .env.staging
   # ولّد 8 أسرار مستقلة >= 32 بايت باستخدام: openssl rand -base64 48
   mkdir -p ops/secrets
   openssl rand -hex 32 > ops/secrets/prometheus_scrape_token
   chmod 600 ops/secrets/prometheus_scrape_token
   ```
4. **بناء حزمة الواجهة الأمامية المطابقة لنفس `Git SHA`:**
   ```bash
   (cd frontend && npm ci && npm run build)
   ```
5. **تشغيل بوابة الفحص المسبق قبل الإقلاع (إلزامي):**
   ```bash
   ./ops/scripts/staging-preflight.sh .env.staging
   ```
   يجب أن ينتهي بـ **`STAGING PRE-FLIGHT RESULT: PASS (0 blocking issues)`** قبل الانتقال للمرحلة 2.

---

## المرحلة 2: تهيئة قاعدة البيانات بأدنى صلاحيات + `db-migrate` + الإقلاع (`PROD-CFG-05`)

1. **تشغيل PostgreSQL 18 وRedis 7 أولاً على `internal_net` فقط:**
   ```bash
   docker compose -f ops/docker-compose.staging.yml --env-file .env.staging up -d postgres redis
   ```
2. **إنشاء دور التطبيق الأقل صلاحية `lms_app` (مرة واحدة):**
   نفّذ `ops/sql/init-least-privilege-roles.sql` داخل `taleb_staging_postgres` مع ضبط كلمة مرور `DB_PASSWORD` المستقلة تماماً عن `POSTGRES_PASSWORD`.
3. **تشغيل هجرات Flyway المعزولة (`lms_owner`) ثم نشر الحاويتين (`app-1` و`app-2` كـ `lms_app` في وضع `validate-only`):**
   ```bash
   COMPOSE_FILE=ops/docker-compose.staging.yml \
   APP_VERSION=<RELEASE_SHA_12> \
   SKIP_PRE_DEPLOY_BACKUP=true \
   ./ops/scripts/deploy.sh
   docker compose -f ops/docker-compose.staging.yml --env-file .env.staging up -d nginx prometheus grafana
   ```
4. **التحقق من صحة Nginx والواجهة وترويسات الأمان:**
   ```bash
   STAGING_BASE_URL=https://staging.<YOUR_DOMAIN> ./ops/scripts/staging-provider-smoke.sh .env.staging
   ```

---

## المرحلة 3: ربط واختبار المزودات الخارجية الحية على Staging (`EXT-02`)

> ابدأ المرحلة 2 بـ `VIDEO_PROVIDER=mock`, `OTP_PROVIDER=mock`, `CAPTCHA_ENABLED=false`، ثم فعّل كل مزود على حدة وتأكد منه قبل الانتقال للتالي:

1. **Bunny Stream (مكتبة Staging مستقلة عن Production):**
   - اضبط `VIDEO_PROVIDER=bunny` و`BUNNY_STREAM_{CDN_HOST,LIBRARY_ID,API_KEY,READ_ONLY_KEY,TOKEN_KEY}` في `.env.staging`.
   - شغّل `staging-preflight.sh` ثم أعد نشر `app-1`/`app-2` ثم شغّل `staging-provider-smoke.sh`.
   - جرّب رفع فيديو تجريبي من لوحة الأستاذ -> التحقق من Webhook -> تشغيل HLS الموقع + العلامة المائية + فحص انتهاء صلاحية الرابط.
2. **Cloudflare Turnstile (مفاتيح Staging):**
   - اضبط `CAPTCHA_ENABLED=true` و`TURNSTILE_SECRET` (ومفتاح الموقع العام في `VITE_TURNSTILE_SITE_KEY` عند بناء `frontend/dist`).
   - تحقق عبر `staging-provider-smoke.sh` (رفض التوكن الوهمي + قبول ترويسة `CSP` لـ `https://challenges.cloudflare.com`) ثم تجربة تسجيل/دخول حقيقية من المتصفح.
3. **بوابة SMS/OTP المصرية (رصيد اختباري محدود):**
   - اضبط `OTP_PROVIDER=http` و`SMS_ENDPOINT_URL`, `SMS_API_KEY`, `SMS_SENDER_ID`.
   - تحقق من TLS عبر `staging-provider-smoke.sh`، ثم أرسل OTP واحداً فقط لرقم مالك النظام للتحقق من الاستلام، مع التأكد من عدم ظهور رقم الهاتف أو الـ OTP في سجلات Docker NDJSON (`docker logs`).

---

## المرحلة 4: اختبار الحمل الفعلي عبر الشبكة الحية `k6` (`EXT-03`)

> ⚠️ **تنبيه إلزامي:** قبل تشغيل `k6`، أعد `OTP_PROVIDER=mock` و`VIDEO_PROVIDER=mock` و`CAPTCHA_ENABLED=false` في Staging حتى لا تُستنزف حصة SMS أو Bunny!

1. **اختبار الدفعة الأولى (1.5x–2x من الفوج التجريبي = `450` إلى `600` طالب متزامن):**
   ```bash
   k6 run \
     -e BASE=https://staging.<YOUR_DOMAIN> \
     -e COURSE_ID=<STAGING_COURSE_UUID> \
     -e EXAM_ID=<STAGING_EXAM_UUID> \
     -e TARGET_VUS=600 \
     -e USERS_FILE=./ops/loadtest/users.staging.json \
     ops/loadtest/loadtest-exam.mjs
   ```
2. **اختبار الذروة الكاملة (`2,000` طالب متزامن):**
   أعد الأمر نفسه مع `-e TARGET_VUS=2000`.
3. **بوابات القبول الصارمة (`final.pdf` ص 101–102):**
   - نسبة الأخطاء `http_req_failed < 0.5%` وصفر `5xx`.
   - `start` p95 `< 500ms`، `autosave` p95 `< 150ms`، `submit` p95 `< 500ms`.
   - مراقبة Grafana/Prometheus عبر نفق SSH (`ssh -L 3001:127.0.0.1:3001 -L 9090:127.0.0.1:9090 <staging-host>`).

---

## المرحلة 5: تأكيد قياسات Backup وWAL/PITR وRPO/RTO الفعلية على Staging (`PROD-CFG-10`)

> قياسات Wave C2 (`RTO=9.11s`, `RPO<=5m`, `1.78s` للاسترجاع المنطقي) كانت **مخبرية محلية على حاويات Docker**. قبل Go-Live يتم تنفيذ التمرين التالي على خادم Staging الفعلي لتوثيق أرقام SLA حقيقية:

1. **اختبار النسخ الاحتياطي المشفر والاسترجاع المنطقي + الوسائط:**
   ```bash
   PG_CONTAINER=taleb_staging_postgres ./ops/scripts/backup.sh
   PG_CONTAINER=taleb_staging_postgres ./ops/scripts/restore-test.sh
   MEDIA_DOCKER_VOLUME=ops_staging_media ./ops/scripts/backup-media.sh
   ```
2. **اختبار PITR الفعلي ببيانات Staging:**
   - سجل علامة `T1` (صف اختباري قبل الكارثة) -> نفّذ `pg_basebackup` + `pg_switch_wal()` -> أضف حدث كارثة محاكاة `T2` -> استعد عبر `ops/scripts/pitr-restore.sh` إلى التوقيت بين `T1` و`T2`.
   - دوّن أرقام **RTO الفعلية** و**RPO الفعلية** وتطابق `SHA-256` للوسائط في تقرير Staging النهائي.

---

## المرحلة 6: التوقيع الميداني وبوابة Go-Live (`EXT-04`)

1. إتمام جلسة القبول الميداني (UAT) مع الأستاذ الرائد وعينة `20–30` طالباً وفق [UAT_EXECUTION_WORKBOOK_AND_SIGNOFF.md](../release/UAT_EXECUTION_WORKBOOK_AND_SIGNOFF.md).
2. تحديث حالة `EXT-01..EXT-04` في [GO_LIVE_READINESS_CHECKLIST_AND_GONOGO.md](../release/GO_LIVE_READINESS_CHECKLIST_AND_GONOGO.md).
3. لا يتم الانتقال إلى الإنتاج أو تشغيل `cd.yml` لـ `production` إلا بعد اعتماد المالك الصريح لنتائج المراحل 1–6 أعلاه.
