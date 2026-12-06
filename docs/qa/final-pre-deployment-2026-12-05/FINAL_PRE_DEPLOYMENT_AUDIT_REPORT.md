# التقرير النهائي لتدقيق القبول الشامل ما قبل النشر — منصة طالب صعيدي (`TalebSaidi LMS`)

---

## الصفحة الأولى — الملخص المباشر للمالك (Owner Executive Sheet)

1. **هل تم اختبار النسخة الحية فعليًا أم مجرد قراءة ملفات وتقارير؟**
   - **تم التنفيذ الحي الفعلي الكامل** على الكود الحقيقي وقاعدة بيانات معزولة (`PostgreSQL 18.6` على المنفذ `5544` ببيانات `QA_ONLY` صناعية) وخادم `Spring Boot 4.1.2` حي (`:8080`) وواجهة `Vite/React 19` حية (`:5173`) ومتصفح **Chromium حقيقي (`159.0.8154.6`) عبر Playwright** وحاوية `Redis 7` حية (`:6379`). لم يُعتبَر أي تقرير سابق دليلًا دون إعادة تشغيله والتحقق منه ببصمات `SHA-256`.
2. **النسخة والفرع محل التدقيق (`Commit SHA / Branch`):**
   - الفرع `main` عند `075c6306b49beafaaf06180e2453633a80ea3962` + الإصلاحات الجراحية المحدودة للمرحلة 7 في شجرة العمل (مع بقاء ملفي المالك المحليين `run-local.ps1` و`src/main/resources/application-local.yml` محميين دون أي لمس).
3. **إجمالي نتائج الاختبارات عبر كل الطبقات (بعد إصلاحات المرحلة 7):**
   - **`PASS`:** **`1,326`** عنصر فحص منفذ ومثبت بدليل (`868` اختبار Backend + `86` اختبار Vitest + `2` بوابات بناء وفحص أنواع + `12` رحلة متصفح E2E + `83` فحص صلاحيات وأمان حي + `265` مسار في مصفوفة RBAC + `4` سباقات تزامن حية + `5` مقاييس SLO محلية + `1` مناورة نسخ واستعادة DR).
   - **`FAIL`:** **`0`** (بعد معالجة العيوب التأسيسية الـ 6 والتحقق منها آليًا وحيًا).
   - **`BLOCKED`:** **`2`** (مفصولان بصراحة وشفافية: `RJ-06-CDN` للبث الحي عبر Bunny Stream لانتهاء الفترة التجريبية 14 يومًا وفق قرار المالك `Option C`، واختبار الحمل الضخم `2,000–3,000 VU` بأداة `k6` المخصص لبيئة Staging).
   - **`NOT_RUN`:** **`1`** (متصفح Safari / iOS WebKit الأصلي لعدم توفره على نظام Windows 11).
4. **الرحلات التي اجتازت من إجمالي الرحلات (`Role Journeys`):**
   - **`12 / 12` رحلة تطبيقية أساسية (`RJ-01` إلى `RJ-12`) اجتازت بالكامل (`PASS`)** في متصفح Chromium الحقيقي + **`1` رحلة خارجية (`RJ-06-CDN`) موسومة بصراحة `BLOCKED - EXTERNAL PROVIDER SANDBOX REQUIRED`**.
5. **الأدوار والصلاحيات التي اجتازت:**
   - **`5 / 5` أدوار** (`SUPER_ADMIN`, `TEACHER`, `MODERATOR`, `SUPPORT`, `STUDENT` + الزائر غير المسجل).
   - **`7 / 7` صلاحيات للمعاون (`StaffPermission`)** اختُبرت منفردة (`Single-Permission Moderators`) ومجتمعة (`FULL-7`) ومع سحب الصلاحية الفوري أثناء الجلسة ومع منع إجراءات المالك الحصرية (`BR-02`, `BR-12`).
6. **تغطية المسارات البرمجية وواجهات المستخدم (`Endpoints / Routes`):**
   - **Backend REST Endpoints:** **`265 / 265` مسارًا** عبر `50` Controller مفحوصة في `ENDPOINT_RBAC_MATRIX.csv` (بما فيها الـ `11` مسارًا التي لم يكن لها استدعاء نصي مباشر سابقًا).
   - **Frontend Routes:** **`71` مسارًا** مجرودة بالكامل في `ROUTE_INVENTORY.csv`، منها **`50 / 71` مسارًا** تمت زيارتها فعليًا داخل متصفح Chromium الحقيقي بصفر أخطاء Console وصفر أخطاء `5xx` والبقية مغطاة باختبارات التوجيه ومكوناته.
7. **حالة العيوب المكتشفة (`S0 / S1 / S2 / S3`):**
   - **المكتشف في خط الأساس (Read-Only Baseline المراحل 1–6):** `0` عيوب `S0`، `2` عيبان `S1` (`DEF-003`, `DEF-004`)، `4` عيوب `S2` (`DEF-001`, `DEF-002`, `DEF-005`, `DEF-006`)، `0` عيوب `S3`.
   - **المفتوح بعد المرحلة 7:** **`0` عيوب `S0`، `0` عيوب `S1`، `0` عيوب وظيفية مفتوحة** (`5` عيوب أُغلقت نهائيًا بـ `RESOLVED_VERIFIED` مع اختبارات انحدار، و`1` ملاحظة بنية اختبار `DEF-001` تم تحييدها والتحقق منها بـ `MITIGATED_AND_VERIFIED` دون المساس بـ `pom.xml`).
8. **هل يوجد تسريب بيانات أو كسر لعزل المستأجرين (`Tenant Isolation`)؟**
   - **لا (`ZERO LEAKS`).** اجتاز `CrossTenantMatrixIntegrationTest` (`119 / 119`) والفحص الحي لـ `IDOR` بين الأستاذ A والأستاذ B والطالب A والطالب B وبيانات الدعم المقنّعة (`Masked PII`) دون أي تسريب، وكذلك فاحص JSON العودي لعدم تسريب أي Hash أو سر أو إجابات صحيحة قبل أوانها (`BR-11`).
9. **هل توجد مشاكل في الامتحانات أو الدرجات أو التقارير؟**
   - **لا.** تم التحقق حيًا وآليًا من تجميد لقطة الامتحان عند النشر (`BR-07`)، ومنع تعدد المحاولات المتزامنة (`409 ASM-008`)، وترتيب `clientSeq` العكسي في الحفظ التلقائي، والتصحيح المقالي مع قفل التزامن، وحصر تعديل الدرجة النهائية بالمالك (`BR-12`)، وعدم احتساب الطالب متعدد المحاولات مرتين في التقارير الرسمية (`BR-14`).
10. **هل نجحت اختبارات المتصفح الحقيقي (`Browser E2E`)؟**
    - **نعم** — `6 / 6` حزم Playwright في Chromium (`1.9` دقيقة)، `12 / 12` رحلة تطبيقية، فحص `RTL` والاستجابة على `5` مقاسات (`1440, 1280, 768, 390, 360px`) بصفر فيض أفقي، وثبات تركيز الحقول داخل الـ `Modal`، ولافتة انقطاع الإنترنت.
11. **هل نجح البناء والانحدار الشامل (`Full Build & Regression`)؟**
    - **نعم** — Backend `.\mvnw.cmd test`: **`868` اختبارًا، `0` فشل، `0` أخطاء** (`Exit Code 0`)؛ Frontend: `tsc --noEmit` (`Exit 0`) + Vitest `86 / 86 PASS` (`Exit 0`) + `vite build` (`Exit 0`, `PLAYWRIGHT_IN_DIST=0`).
12. **هل أداء QA حقق أهداف `SLO` الموثقة؟**
    - **نعم محليًا (`5 / 5 SLOs PASS`)**: قراءات الكتالوج `p95 = 151.3ms` (`< 300ms`)، الحفظ التلقائي للامتحان `p95 = 52.85ms` (`< 150ms`)، بدء الامتحان `p95 = 208.85ms` (`< 500ms`)، التسليم `p95 = 169.91ms` (`< 500ms`)، وتذاكر التحميل الموقعة `p95 = 202.82ms` (`< 300ms`)، ومناورة `DR` حققت **`RTO = 1.64s`** و**`RPO = 0`**.
13. **القرار النهائي:**
    - **`CONDITIONAL GO`** — **التطبيق نفسه جاهز تمامًا للانتقال إلى تجهيز بيئة الإنتاج (`Application Release Candidate READY`)**، ومشروط قبل فتح الترافيك الفعلي للطلاب بإتمام البوابتين الخارجيتين غير المتاحتين محليًا: **(أ)** ربط حساب `Bunny Stream` فعال وتنفيذ فحص البث الحي `RJ-06-CDN`، و**(ب)** تنفيذ فحص الحمل الكامل `k6` (`2,000–3,000 VU`) ومفاتيح الإنتاج (`SMS/TLS/Secrets`) على بيئة Staging/Production.

---

## 1. الملخص التنفيذي (`Executive Summary`)

- **Commit:** `075c6306b49beafaaf06180e2453633a80ea3962` (+ إصلاحات المرحلة 7 الجراحية الموثقة في `GIT_DIFF_SUMMARY.md`)
- **Branch:** `main`
- **Environment:** بيئة QA محلية معزولة بالكامل على Windows 11 (`127.0.0.1:5544/taleb_qa_20261205` على PostgreSQL `18.6`، `taleb-qa-redis` على `127.0.0.1:6379` مع عزل اختبارات التكامل على قاعدة Redis رقم `15`، Spring Boot `4.1.2` بملف `integration` ومزودات `local`/`mock`). لم تُمس قواعد `localhost:5432` أو `127.0.0.1:5433`.
- **Overall verdict:** **`CONDITIONAL GO`** (جاهزية كاملة لكود التطبيق بجميع مساراته الخمسة وصفر عيوب `S0/S1` مفتوحة؛ مع فصل صريح لاعتمادية حساب `Bunny Stream` الخارجي واختبار سعة Staging `k6`).
- **MVP scope:** كامل نطاق `MVP` المعتمد (الموجات `Wave 01..Wave 09` + إصلاحات `Repair Waves 01..08`، `21` ترحيل Flyway `V001..V021`، `50` Controller، `265` Endpoint، `71` Route).
- **Roles tested:** `5` أدوار (`SUPER_ADMIN`, `TEACHER`, `MODERATOR`, `SUPPORT`, `STUDENT`) + الزائر العام (`ANONYMOUS`) عبر `48` حسابًا صناعيًا موسومًا بـ `QA_ONLY`.
- **Journeys tested:** `12 / 12` رحلة تطبيقية (`RJ-01..RJ-12`) نجحت بالكامل في المتصفح الحقيقي؛ `1` رحلة بث خارجي حي (`RJ-06-CDN`) موسومة `BLOCKED`.
- **Backend tests:** `126` كلاس اختبار، **`868` اختبارًا** (`868 / 868 PASS` شاملة جولة Testcontainers، `0` فشل، `0` أخطاء).
- **Frontend tests:** `tsc --noEmit` (`0` أخطاء) + `16` ملف Vitest (**`86 / 86 PASS`**) + `vite build` (`Exit 0`، حزمة الإنتاج خالية تمامًا من Playwright).
- **Browser E2E:** Playwright `1.65.2` على Chromium `159.0.8154.6` (`6 / 6` حزم ناجحة، `20` لقطة شاشة موثقة، `50` مسارًا حيًا، فحص `RTL` عبر `5` أحجام شاشات).
- **Cross-Tenant:** `119 / 119` في `CrossTenantMatrixIntegrationTest` + فحص `IDOR` حي عبر حسابات المستأجر A والمستأجر B بصفر اختراقات.
- **Permission matrix:** `83 / 83 PASS` في مصفوفة الأدوار والصلاحيات السبعة المنفردة والمجتمعة وسحب الصلاحية الفوري، و`265 / 265 PASS` في `ENDPOINT_RBAC_MATRIX.csv`.
- **Security:** صفر `S0/S1` مفتوح؛ التحقق من ترويسات الأمان، تعطيل Swagger في `application-prod.yml`، رفض الحقن `SQLi/XSS` وتزييف `MIME` بالأرقام السحرية، تقنيع بيانات الطلاب للدعم، حماية آخر `SUPER_ADMIN`، وسجل تدقيق غير قابل للتعديل أو الحذف (`Append-Only Trigger`).
- **Concurrency:** `28 / 28 PASS` في حزم التزامن والفوضى + `4 / 4 PASS` في السباقات المتوازية الحية (كود التفعيل `1×200 + 14×409`، بدء الامتحان `1×201 + 9×409`، تسليم الامتحان المتوازي `8×200`، وسباق البث الإداري بنفس `Idempotency-Key` بعد إصلاح `DEF-006`: `1×202 + 9×200` بصفر `5xx`).
- **Performance:** `5 / 5` أهداف `SLO` محققة محليًا بصفر أخطاء `5xx` + إثبات نجاح دخول `34` طالبًا فعليًا من عنوان `CGNAT IP` واحد مشترك بصفر أخطاء `429` بعد إصلاح `DEF-003`.
- **Backup/Restore:** نجاح كامل لمناورة `pg_dump` / `pg_restore` على قاعدة QA (`RTO = 1.64s` مقابل هدف `<= 60m`، `RPO = 0`، وتطابق تام `37|21|48|17|7|501`).

---

## 2. النتيجة حسب الطبقة (`Results by Layer`)

| Layer | Total | PASS | FAIL | BLOCKED | NOT_RUN | Verdict |
|---|---:|---:|---:|---:|---:|---|
| Environment & Git Safety (`Phase 1`) | 6 gates | 6 | 0 | 0 | 0 | **PASS** |
| Flyway Schema & PG 18.6 Compatibility (`V001..V021`) | 6 | 6 | 0 | 0 | 0 | **PASS** |
| ArchUnit Modular Architecture Rules | 9 | 9 | 0 | 0 | 0 | **PASS** |
| Backend Full Suite (`126` classes, PG18 + Redis 7) | 868 | 868 | 0 | 0 | 0 | **PASS** |
| Frontend Typecheck (`tsc --noEmit`) & Prod Build (`vite build`) | 2 gates | 2 | 0 | 0 | 0 | **PASS** |
| Frontend Unit & Component Suite (`Vitest`) | 86 | 86 | 0 | 0 | 0 | **PASS** |
| Real Browser E2E Journeys (`RJ-01..RJ-12`, Chromium) | 12 | 12 | 0 | 0 | 0 | **PASS** |
| Live Bunny Stream CDN E2E (`RJ-06-CDN`) | 1 | 0 | 0 | 1 | 0 | **BLOCKED (External Sandbox)** |
| Real Safari / iOS WebKit Cross-Browser | 1 | 0 | 0 | 0 | 1 | **NOT_RUN (Windows Host)** |
| Live RBAC, 7-Permissions, IDOR & Security Probe | 83 | 83 | 0 | 0 | 0 | **PASS** |
| Full Endpoint RBAC Matrix (`50` controllers) | 265 | 265 | 0 | 0 | 0 | **PASS** |
| Live Parallel Concurrency Races (`:8080`) | 4 | 4 | 0 | 0 | 0 | **PASS** |
| Local QA Latency & SLO Benchmark (`Node.js`) | 5 | 5 | 0 | 0 | 0 | **PASS** |
| Full Staging Scale Load (`2,000–3,000 VU k6`) | 1 | 0 | 0 | 1 | 0 | **BLOCKED (Staging Infra + `k6` CLI)** |
| Live QA Backup & Restore DR Drill (`pg_dump`/`pg_restore`) | 1 | 1 | 0 | 0 | 0 | **PASS** |

---

## 3. النتيجة حسب الدور (`Results by Role`)

| Role | Journeys | PASS | FAIL | BLOCKED | Notes |
|---|---:|---:|---:|---:|---|
| `SUPER_ADMIN` | `RJ-01`, `RJ-12` (2) | 2 | 0 | 0 | إعداد مساحات الأساتذة، مراقبة الحصص والوسائط، التعليق الطارئ للمقرر، البث المتزامن غير المكرر، سجل التدقيق المقنّع، وحماية آخر مدير أعلى (`409 ADM-005`). |
| `TEACHER` (Owner) | `RJ-02`, `RJ-04`, `RJ-05`, `RJ-07`, `RJ-09`, `RJ-10` (6) | 6 | 0 | 1 *(`RJ-06-CDN`)* | إنشاء المقرر العربي بتوليد `slug` تلقائي، النشر المباشر للمالك، دفعات الأكواد وحرق التصدير الثاني (`410`)، تجميد لقطة الامتحان، تعديل الدرجة مع السبب، والتقارير الموحدة؛ البث الحي عبر Bunny الخارجي `BLOCKED`. |
| `MODERATOR` (`7` Perms) | `RJ-03`, `RJ-09`, `RJ-10` + مصفوفة الـ 7 صلاحيات (3+) | 3 | 0 | 0 | فُحصت الصلاحيات السبعة منفردة ومجتمعة في سياقات متصفح مستقلة، مع منع الاعتماد/النشر (`BR-02`) ومنع تعديل الدرجة النهائية (`BR-12`) ومنع الوصول لمساحة أستاذ آخر (`404/403`). |
| `SUPPORT` | `RJ-11` (1) | 1 | 0 | 0 | بحث الطلاب ببيانات مقنّعة (`Masked PII`)، إلزامية سبب التدقيق لفك القفل (`400` بدون سبب، `200` مع سبب)، ومنع الوصول لحسابات الأساتذة أو مسارات الإدارة (`403`). |
| `STUDENT` | `RJ-05`, `RJ-06`, `RJ-08`, `RJ-09`, `RJ-10`, `RJ-12` (6) | 6 | 0 | 1 *(`RJ-06-CDN`)* | استرداد الكود لمرة واحدة، تصفح المتجر والمقرر والدروس القرائية، تنزيل `PDF` الموقّع بأرقام ASCII، لافتة عدم الاتصال، سحب الاشتراك الفوري (`403`)، الامتحان الهجين مع إعادة التحميل وترتيب `clientSeq`، الحذف الذاتي `D-012`، وتبديل الجلسات دون بقايا بيانات. |

---

## 4. العيوب المكتشفة وحالتها النهائية (`Defects Summary`)

### 4.1 العيوب الوظيفية والأمنية المفتوحة بعد المرحلة 7
| ID | Severity | Impact | Reproduction | Blocker? | Owner |
|---|---|---|---|---|---|
| *لا يوجد (`0` عيوب وظيفية أو أمنية مفتوحة)* | — | تم إصلاح جميع عيوب التطبيق الخمسة (`DEF-002..DEF-006`) وتحييد ملاحظة أداة الاختبار (`DEF-001`) والتحقق منها جميعًا باختبارات انحدار آلية وفحص حي. | راجع `REPRODUCTION_STEPS.md` | **No** | — |

### 4.2 سجل العيوب التي اُكتشفت في خط الأساس (المراحل 1–6) وأُصلحت في المرحلة 7
| ID | Severity | العنوان المختصر | الإصلاح الجراحي المنفذ | الحالة النهائية |
|---|---|---|---|---|
| `DEF-003` | `S1` | حد `30/دقيقة` لكل IP على `/auth/login` كان يحظر الطالب رقم 31 خلف نفس `CGNAT IP` في مصر | تحرير خانة مكافحة التخمين عند نجاح الدخول (`200 OK`) مع سقف كلي مستقل وبقاء حظر التخمين الفاشل وقفل الحساب عند 5 محاولات | **RESOLVED_VERIFIED** (`34/34` طالبًا من نفس IP بنجاح + اختبار انحدار آلي) |
| `DEF-004` | `S1` | `SignedAttachmentService` يُخرج أرقامًا عربية هندية (`expires=١٧٩...`) تحت لغة JVM العربية | تمرير `Locale.ROOT` في `SignedAttachmentService` و`MaskedJsonLogLayout` و`HttpSmsProvider` | **RESOLVED_VERIFIED** (اختبار وحدة تحت `ar-SA` + فحص متصفح `RJ-06`) |
| `DEF-002` | `S2` | تسرب مفاتيح `taleb:rate:*` بين كلاسات التكامل في Redis وعدم مسحها في `resetLocalCounters()` | عزل اختبارات التكامل على قاعدة Redis `15` وتحديث `resetLocalCounters()` وتصفير العدادات في `@BeforeEach` | **RESOLVED_VERIFIED** (`868` اختبارًا بصفر فشل `429`) |
| `DEF-005` | `S2` | غياب معالج `MissingServletRequestParameterException` يرجع `500 GEN-001` على `EP-194` | إضافة معالجات `400 GEN-002` للمعاملات والترويسات المفقودة في `GlobalExceptionHandler` | **RESOLVED_VERIFIED** (`83/83` في الفحص الأمني الحي) |
| `DEF-006` | `S2` | سباق التزامن المتوازي بنفس `Idempotency-Key` في البث الإداري يرجع `500` للخيوط المتزامنة | فصل معاملة الكتابة عبر `TransactionTemplate` لاسترجاع البث الفائز بـ `200 Replay` بعد التراجع النظيف | **RESOLVED_VERIFIED** (`1×202 + 9×200` بصفر `5xx`) |
| `DEF-001` | `S2` | توافق Testcontainers `1.20.4` مع Docker `29.8.2` وفحص `localhost` IPv6 قبل `127.0.0.1` في `RedisTestServer` | تحديث `RedisTestServer.java` لفحص `127.0.0.1` أولًا وتوثيق ترقية `testcontainers` المستقبلية دون لمس `pom.xml` | **MITIGATED_AND_VERIFIED** (`3/3 PASS` في `QA-002`) |

---

## 5. المخاطر والاعتماديات ما قبل الإطلاق الفعلي (`Risks & Cutover Dependencies`)

- **External provider sandbox (`Bunny Stream`):** انتهت الفترة التجريبية المجانية (14 يومًا). محول Bunny مختبر برمجيًا عبر `BunnyStreamVideoProviderHttpMockTest` (`10/10 PASS`)، والرفع والتشغيل المحليان مختبران بالكامل، لكن **يجب ربط حساب Bunny Stream فعال (تجريبي جديد أو مدفوع) وتنفيذ رحلة `RJ-06-CDN` الحية (رفع TUS + توقيع HLS + Webhook حقيقي + تشغيل على شبكة موبايل مصرية) قبل فتح الدروس المرئية للطلاب**.
- **Production secrets:** يلزم توليد أسرار عشوائية عالية الإنتروبيا خاصة بالإنتاج فقط (`JWT_SECRET`, `OTP_HMAC_SECRET`, `ACTIVATION_CODE_HMAC_SECRET`, `ACTIVATION_CODE_EXPORT_ENCRYPTION_SECRET`, `ATTACHMENT_HMAC_SECRET`, `MEDIA_HMAC_SECRET`, `VIDEO_WATERMARK_HMAC_SECRET`, `DEVICE_FINGERPRINT_PEPPER`, `BUNNY_STREAM_*`, `SMS_API_KEY`) وعدم استخدام أي قيمة افتراضية من `application.yml`.
- **Real staging & `k6` scale test:** يلزم تثبيت ثنائي `k6` وتشغيل سكريبتات `ops/loadtest/loadtest-catalog.mjs` و`loadtest-exam.mjs` و`loadtest-video.mjs` بحمل `2,000–3,000 VU` من جهاز منفصل ضد بيئة Staging تحاكي عتاد الإنتاج (`TEST_STRATEGY.md:32`).
- **DNS / TLS / Reverse Proxy:** تفعيل `HTTPS` وشهادات TLS وضبط `REFRESH_COOKIE_SECURE=true` وتمرير `X-Forwarded-For` الموثوق فقط من Nginx/Cloudflare حتى لا يتمكن عميل خارجي من تزوير عنوان `X-Forwarded-For` لتجاوز محددات المعدل.
- **Monitoring & Alerting:** ربط مقاييس `/actuator/prometheus` ولوحة `/api/v1/admin/health/dashboard` بتنبيهات فعلية لمعدل `5xx` وامتلاء القرص وحالة فشل الفيديوهات العالقة.
- **Backup policy:** تفعيل الجدولة الآلية اليومية للنسخ الاحتياطي المشفر خارج الخادم مع اختبار استعادة دوري وفق ما تم إثباته في `EV-020`.
- **Legal / operational sign-off:** مراجعة صفحات الخصوصية والشروط وبنود قانون حماية البيانات المصري `151/2020` وموافقة مالك المنصة على فوج الإطلاق التجريبي الأول (`Pilot Cohort`).

---

## 6. القرار النهائي ومبرراته بالأدلة (`Final Verdict`)

- [ ] `GO - READY FOR PRODUCTION CUTOVER PREPARATION`
- [x] **`CONDITIONAL GO`** *(جاهز بالكامل على مستوى التطبيق لتجهيز بيئة الإنتاج، ومشروط بإتمام فحص `Bunny Stream` الحي `RJ-06-CDN` واختبار سعة Staging `k6` قبل فتح الترافيك الحي)*
- [ ] `NO-GO`

**الأدلة الموثقة التي بررت القرار (راجع `EVIDENCE_INDEX.md` لبصمات `SHA-256`):**
1. الانحدار الشامل للـ Backend بعد الإصلاحات (`868` اختبارًا، `0` فشل): `evidence/phase7-retest/mvn-full-retest.log` (`EV-027`).
2. بوابات الواجهة الأمامية (`tsc=0`, `Vitest 86/86`, `vite build=0`): `evidence/phase7-retest/frontend-*.log` (`EV-024..026`).
3. رحلات المتصفح الحقيقية `12/12` في Chromium: `evidence/phase7-retest/playwright-retest.log` (`EV-022`) + `ROLE_JOURNEY_RESULTS.csv` (`EV-028`).
4. مصفوفة الصلاحيات والأدوار والـ `265` مسارًا (`0` فشل، `0` تسريب): `ROLE_PERMISSION_MATRIX.csv` (`EV-015`)، `ENDPOINT_RBAC_MATRIX.csv` (`EV-016`)، و`evidence/phase7-retest/phase7-security-probe.json` (`EV-023`).
5. سباقات التزامن وشبكات `CGNAT` والأداء والنسخ الاحتياطي: `evidence/phase7-retest/phase7-live-defect-retest.json` (`EV-021`)، `evidence/performance/phase6-slo-benchmark.json` (`EV-019`)، و`evidence/backup-restore/phase6-dr-drill.json` (`EV-020`).
