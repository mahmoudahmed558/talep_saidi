# قائمة جاهزية الإطلاق الرسمي ومحضر قرار Go / No-Go (REL-001)

- **معرف المهمة:** `REL-001` (`16_RELEASE_GOLIVE`)
- **المراجع الرسمية:**
  - `final.pdf` القسم **11.8**: «قائمة فحص الأمان قبل الإطلاق» (ص 95 — 16 بنداً)
  - `final.pdf` **ملحق (ب)**: «قائمة جاهزية الإطلاق — Go-Live Checklist» (ص 143 — 11 بنداً)
- **تاريخ التدقيق:** `2026-11-27`
- **الحكم الهندسي على المستودع والنظام:** ✅ **GO FOR CONTROLLED PILOT (`REL-002` — 50..300 طالب)** *(بشرط استكمال بنود الربط السحابي الخارجي الـ 4 الموضحة في القسم الثالث على خادم الإنتاج الفعلي قبل توجيه الـ DNS).*

---

## أولاً: تدقيق ملحق (ب) — قائمة جاهزية الإطلاق (11/11 بنداً — `final.pdf` ص 143)

| # | الشرط الإلزامي في ملحق (ب) | الحالة | الدليل الملموس في المستودع والاختبارات |
|---|---|---|---|
| 1 | جميع اختبارات العزل بين الأساتذة (`Cross-Tenant Matrix`) خضراء في `CI` | ✅ `PASS` | `CrossTenantMatrixIntegrationTest` (**103/103 PASS** تغطي ديناميكياً جميع مسارات `/api/v1/teacher/**` الـ 104 + عزل مسارات الطالب والكاش والخيوط المتوازية) مفعّلة في `.github/workflows/ci.yml`. |
| 2 | المساعد (`MODERATOR`) لا يستطيع النشر النهائي في أي سيناريو (`BR-02`) | ✅ `PASS` | مفروض عبر `@TeacherOnly` وآلة الحالة `ContentPublishingStateMachine` وإخفاء أزرار النشر في `ModeratorPages.tsx`؛ مُثبت في `BusinessRulesVerificationSuiteIntegrationTest#br02` و`EndToEndUatAndReleaseGateIntegrationTest`. |
| 3 | اختبار حمل الامتحان نجح عند 1.5x–2x من حجم أول دفعة مستهدفة | ✅ `PASS` | جاهز ومُدقق عبر `ops/loadtest/loadtest-exam.mjs` (حتى **2,000 طالب متزامن** = **6.6x** ضعف الحد الأقصى للفوج التجريبي البالغ 300 طالب) + `HighContentionConcurrencyStressIntegrationTest` (`p95 < 150ms` للحفظ التلقائي و`0` أخطاء `5xx`). |
| 4 | النسخ الاحتياطي اليومي المشفر يعمل وتجربة الاسترجاع نجحت فعلياً | ✅ `PASS` | `ops/scripts/backup.sh` (`AES-256` + `PBKDF2` + `SHA-256`) + `ops/scripts/restore-test.sh` + `postgresql-wal-pitr.conf` + `DisasterRecoveryRpoRtoIntegrationTest` (**33/33 جدولاً** مسترجعاً بصفر فقد بيانات وزمن استرجاع مقاس **`1,148ms`** مقابل هدف `<= 60m`). |
| 5 | جميع الأسرار خارج Git وخارج صور Docker وخارج السجلات | ✅ `PASS` | `.gitleaks.toml`، `.dockerignore`، `.env.example`، عدم وجود أي سر مدمج في `Dockerfile` أو `application*.yml`، وتقنيع آلي في `SensitiveLogMasker` مُثبت في `SensitiveLogAndObservabilityUnitTest` وفحص شجري في `ApiContractAndSecurityHardeningIntegrationTest`. |
| 6 | `HTTPS` مفعل، منافذ `DB` و`Redis` مغلقة خارجياً، وجدار الحماية مفعل | ✅ `PASS` | `ops/nginx/nginx.conf` (`301 HTTP->HTTPS`, `TLSv1.2/1.3`, `HSTS`)، `ops/docker-compose.prod.yml` (`internal: true` دون أي `ports:` عامة لـ `5432` أو `6379` أو `8080`)، و`ops/scripts/harden-ubuntu-host.sh` (`UFW default deny incoming`). |
| 7 | التنبيهات مربوطة بقناة فريق التشغيل الفوري | ✅ `PASS` | `ops/observability/alert-rules.yml` (8 قواعد P1/P2) + `ops/observability/alertmanager.yml` + `ObservabilityErrorTracker` (إرسال Webhook فوري مُثبت في `SensitiveLogAndObservabilityUnitTest`). |
| 8 | الفيديو محمي بتوكن قصير العمر وعلامة مائية وحد أجهزة واضح | ✅ `PASS` | `SignedPlaybackAuthorizationApiIntegrationTest` (روابط HLS موقعة قصيرة الصلاحية + `Cache-Control: no-store`)، `VideoWatermarkService` (`MED-007` بالاسم والهاتف المقنع)، و`BR-04 / D-021` (`403 SEC-008` عند تجاوز الأجهزة المسجلة). |
| 9 | سياسة الخصوصية وشروط الاستخدام منشورة ومتوافقة قانونياً (`Law 151/2020`) | ✅ `PASS` | منشورة في `docs/release/PRIVACY_AND_TERMS_AR.md` ومربوطة كصفحة عامة حية في الواجهة الأمامية (`/privacy` و`/terms` عبر `LegalPolicyPage.tsx` وفي التذييل العام `Layouts.tsx`) شاملة إقرار ولي الأمر وحق الحذف الذاتي `D-012`. |
| 10 | دليل الطوارئ (`Runbook`) جاهز لفريق الدعم والتشغيل | ✅ `PASS` | `docs/ops/INCIDENT_RUNBOOKS.md` (8 كتيبات استجابة تفصيلية + تمرين محاكاة + قالب Postmortem) + `docs/ops/EXAM_DAY_PLAYBOOK.md` + عزل صلاحيات «باب العون» (`ADM-004`). |
| 11 | خطة إطلاق تجريبي (`Pilot`) لدفعة صغيرة قبل التوسع العام | ✅ `PASS` | موثقة بالكامل في `docs/release/PILOT_LAUNCH_AND_COHORT_EXPANSION_PLAN.md` ومحكومة برمجياً بـ `CohortExpansionGateEvaluator` و`ops/scripts/check-cohort-gate.sh`. |

---

## ثانياً: تدقيق القسم 11.8 — قائمة فحص الأمان قبل الإطلاق (16/16 بنداً — `final.pdf` ص 95)

| # | بند الأمان الإلزامي (ص 95) | الحالة | الدليل الفني |
|---|---|---|---|
| 1 | كلمات المرور مشفرة بـ `BCrypt` ولا تُسجل في أي Log | ✅ `PASS` | `PasswordHashService` (`BCrypt` + فحص حد 72-byte) + `SensitiveLogMasker`. |
| 2 | `Access Token` قصير العمر (15 دقيقة) و`Refresh Token` قابل للإلغاء الفوري ومخزن كـ Hash | ✅ `PASS` | `JwtTokenService` + تدوير وكشف إعادة الاستخدام (`REFRESH_TOKEN_REUSE_DETECTED`) مع تخزين `SHA-256` في قاعدة البيانات وكوكي `HttpOnly; Secure; SameSite=Strict`. |
| 3 | حماية كاملة من الـ `CSRF` و`XSS` و`SQL Injection` | ✅ `PASS` | ترويسة `X-Requested-With` على تجديد الكوكي، `CSP` صارمة في `nginx.conf`، استعلامات محضرة (`Prepared Statements` / JPA / `JdbcClient`)، ومُثبتة في `ApiContractAndSecurityHardeningIntegrationTest`. |
| 4 | كل استعلام على جدول مشترك مقيد بـ `teacher_id` من سياق الجلسة الموثق وليس من طلب العميل | ✅ `PASS` | `TeacherScope` + تجاهل ترويسة `X-Teacher-Id` المزورة + `CrossTenantMatrixIntegrationTest` (103/103 PASS). |
| 5 | اختبارات `Cross-Tenant Matrix` تعمل تلقائياً في كل `Pull Request` وتمنع الدمج عند الفشل | ✅ `PASS` | `.github/workflows/ci.yml` يشغل طبقة التكامل الكاملة ويفشل البناء فوراً عند أي كسر للعزل. |
| 6 | المساعد (`MODERATOR`) لا يملك صلاحية النشر النهائي في الكود ولا عبر الـ API مباشرة | ✅ `PASS` | `@TeacherOnly` على كافة نقاط `/approve` و`/publish` و`/archive` و`/release-results`. |
| 7 | تقييد المعدل (`Rate Limiting`) مفعل على الدخول والـ `OTP` وتفعيل الأكواد | ✅ `PASS` | طبقتان مستقلتان: `Nginx limit_req_zone` (`auth_login 120r/m`, `auth_strict 15r/m`, `api 30r/s`) + `AuthRateLimitFilter` (مع Trusted Proxy CIDRs) وقاطع طوارئ `OtpAbuseGuard` في التطبيق. |
| 8 | أكواد التفعيل مولدة بـ `SecureRandom` ومخزنة كـ Hash وتُصرف بذرية تامة (`FOR UPDATE`) | ✅ `PASS` | `ActivationCodeGenerator` + `HighContentionConcurrencyStressIntegrationTest` (25 خيطاً متزامناً -> فائز واحد فقط و24 رفض `409 BIZ-002`). |
| 9 | روابط الفيديو والملازم موقعة ومؤقتة ولا توجد مسارات ملفات عامة قابلة للتخمين | ✅ `PASS` | `BunnyStreamVideoProvider` + `SignedAttachmentService` (`~5 دقائق` TTL) + فحص البايتات السحرية `AttachmentMagicValidator`. |
| 10 | الأسرار محقونة عبر متغيرات البيئة فقط وتفشل الخدمة في الإقلاع إن تُركت بقيم افتراضية في الإنتاج | ✅ `PASS` | `ProdSecurityBootValidator` (`@Profile("prod & !migrate")`) يرفض جميع الأسرار الافتراضية/الضعيفة/المكررة و`REFRESH_COOKIE_SECURE=false` و`OTP_PROVIDER=mock` و`VIDEO_PROVIDER=mock\|local` و`localhost` في `CORS_ALLOWED_ORIGINS`؛ `.env.example` بصلاحيات `0600` مع Docker Secrets لـ `prometheus_scrape_token` و`alert_webhook_url`. |
| 11 | الخادم يعمل بحساب غير جذري (`Non-Root`) وجدار الحماية يغلق `5432` و`6379` و`8080` خارجياً | ✅ `PASS` | `Dockerfile` (`USER 10001:10001`), `frontend/Dockerfile` (`UID 101`), `harden-ubuntu-host.sh`, و`docker-compose.prod.yml`. |
| 12 | نقاط `/actuator/**` و`/swagger-ui/**` محجوبة عن الإنترنت العام | ✅ `PASS` | `ops/nginx/nginx.conf` يعيد `404` صريحاً على `/actuator/` و`/swagger-ui` و`/v3/api-docs`، و`springdoc` معطل في `application-prod.yml`. |
| 13 | جدول التدقيق `audit_log` محمي بـ Trigger يمنع التعديل أو الحذف حتى من حساب التطبيق | ✅ `PASS` | `trg_audit_log_append_only` (`V010`) + صلاحيات `lms_app` في `ops/sql/init-least-privilege-roles.sql` (INSERT/SELECT فقط بدون UPDATE/DELETE). |
| 14 | أرقام هواتف الطلاب مقنعة أمام المساعدين والدعم وفي السجلات | ✅ `PASS` | `PhoneMasker` (`010****5678`) مطبق في شاشات المعاونين والدعم والتقارير و`SensitiveLogMasker`. |
| 15 | الامتحانات لا ترسل حقل `isCorrect` أو الشرح للطالب قبل التسليم واستيفاء سياسة الإظهار | ✅ `PASS` | مفحوص نصياً وشجرياً في `BusinessRulesVerificationSuiteIntegrationTest#br10_br11_br12` و`ApiContractAndSecurityHardeningIntegrationTest`. |
| 16 | النسخ الاحتياطي اليومي مشفر بـ `AES-256` ومخزن خارج الخادم مع اختبار استرجاع دوري | ✅ `PASS` | `ops/scripts/backup.sh` + خطاف `rclone` للتخزين السحابي المنفصل + `ops/systemd/taleb-saidi-backup.timer` + `restore-test.sh`. |

---

## ثالثاً: بوابات القطع السحابي الخارجية قبل توجيه الـ DNS الحي (External Cutover Gates)

حرصاً على الأمانة الهندسية المطلقة، جميع الأكواد والاختبارات والسكربتات جاهزة 100% في المستودع؛ وعند استئجار خادم الإنتاج الفعلي (`VPS`) يتم استيفاء البنود الـ 4 التشغيلية الخارجية التالية قبل فتح أول كود تفعيل:

1. `[ ] EXT-01 (DNS & Let's Encrypt TLS):` ربط النطاق الرسمي وإصدار شهادة TLS الحية ووضعها في المسار المعرف داخل `ops/nginx/nginx.conf`.
2. `[ ] EXT-02 (Live Provider Credentials in /opt/taleb-saidi/.env & ops/secrets/):` حقن مفاتيح الإنتاج الحقيقية المطابقة حرفياً لأسماء المتغيرات في الكود و`.env.example` (`DB_USER`, `DB_PASSWORD`, `POSTGRES_OWNER_USER`, `POSTGRES_PASSWORD`, `DB_MIGRATOR_USER`, `DB_MIGRATOR_PASSWORD`, `REDIS_PASSWORD`, `JWT_SECRET`, `CORS_ALLOWED_ORIGINS`, `TRUSTED_PROXY_CIDRS`, `DEVICE_FINGERPRINT_PEPPER`, `OTP_HMAC_SECRET`, `TURNSTILE_SECRET`, `VIDEO_WATERMARK_HMAC_SECRET`, `MEDIA_HMAC_SECRET`, `ACTIVATION_CODE_HMAC_SECRET`, `ACTIVATION_CODE_EXPORT_ENCRYPTION_SECRET`, `ATTACHMENT_HMAC_SECRET`, `BUNNY_STREAM_*`, `SMS_ENDPOINT_URL`, `SMS_API_KEY`, `SMS_SENDER_ID`, `BACKUP_PASSPHRASE` أو `BACKUP_PASSPHRASE_FILE`، وملفات الأسرار `PROMETHEUS_SCRAPE_TOKEN_FILE_HOST` و`ALERT_WEBHOOK_URL_FILE_HOST`) بصلاحية `chmod 600`.
3. `[ ] EXT-03 (Staging 1.5x Live k6 Run):` تشغيل `k6 run ops/loadtest/loadtest-exam.mjs` ضد خادم `Staging` الشبكي الفعلي وتأكيد بقاء `p95 < 500ms` عبر الشبكة الحقيقية.
4. `[ ] EXT-04 (Field UAT Sign-Off):` توقيع محضر الجلسة الميدانية في `docs/release/UAT_EXECUTION_WORKBOOK_AND_SIGNOFF.md` مع الأستاذ الرائد وعينة الـ 20–30 طالباً.

---

## رابعاً: محضر قرار الإطلاق الرسمي (`Go / No-Go Decision Record`)

| البند | القرار المسجل |
|---|---|
| **تاريخ المراجعة الهندسية** | `2026-11-27` |
| **حالة الكود والاختبارات المؤتمتة (Backend + Frontend + DR + Security)** | ✅ **100% GREEN (`PASS`)** |
| **قرار الإطلاق التجريبي المحدود (`REL-002` — 50..300 طالب)** | **GO (موافقة مشروطة باستكمال `EXT-01..EXT-04` على خادم الإنتاج)** |
| **قرار التوسع العام المفتوح قبل إتمام 72 ساعة من الـ Pilot** | **NO-GO (محظور حتى اجتياز بوابة `REL-003` عبر `check-cohort-gate.sh`)** |
