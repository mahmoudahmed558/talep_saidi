# تقرير اختبارات الحمل وخطة السعة (Load Testing & Capacity Report — `QA-010`, `QA-011`, `QA-012`)
**منصة طالب صعيدي — مرجع المواصفة: `final.pdf` ص 21، 35، 101–102**

---

## 1. حزمة اختبارات الحمل المؤتمتة (`ops/loadtest/`)
| المهمة | السكربت | السيناريو المحاكى | العتبات المبرمجة (`Thresholds`) |
|---|---|---|---|
| **`QA-010`** | [`loadtest-catalog.mjs`](../../ops/loadtest/loadtest-catalog.mjs) | تصفح الكتالوج العام، فلترة الصفوف (`SEC_1..SEC_3`)، دليل الأساتذة، المسارات، والمحافظات بتصاعد تدريجي إلى `2x` الحمل | `p95 < 300ms`, `p99 < 800ms`, `http_req_failed < 0.5%` |
| **`QA-011`** | [`loadtest-exam.mjs`](../../ops/loadtest/loadtest-exam.mjs) | دخول جماعي متزامن لـ **2,000 طالب** في دقيقة واحدة (`~33 start/s`)، حفظ تلقائي مشروط بـ `JSONB` كل `25s` (`~67-80 save/s`)، وتسليم جماعي ذري | `start p95 < 500ms`, `save p95 < 150ms`, `submit p95 < 500ms`, `http_req_failed < 0.5%` |
| **`QA-012`** | [`loadtest-video.mjs`](../../ops/loadtest/loadtest-video.mjs) | **2,000 مشاهد متزامن** يطلبون تذكرة البث الموقّعة (`playback`) والعلامة المائية ونبض المشاهدة الدوري كل `30s` على شبكة 4G | `playback_auth p95 < 300ms`, `heartbeat p95 < 250ms`, حجم رد الـ API `< 4KB` (صفر بايت فيديو عبر Spring Boot!) |

---

## 2. ضوابط الأمان الصارمة قبل تشغيل اختبارات الحمل
1. **حارس برمجي مدمج في السكربتات الثلاثة:** يرفض التشغيل فوراً (`throw new Error("SAFETY ABORT...")`) إذا أشار متغير `BASE` إلى نطاق الإنتاج الفعلي.
2. **محاكيات المزودين في `Staging`:** تُضبط بيئة `Staging` على `OTP_PROVIDER=mock` ومكتبة فيديو تجريبية معزولة لمنع أي فواتير SMS أو استهلاك باقة CDN حقيقية أثناء ضخ آلاف الطلبات.
3. **إثبات عدم مرور بايتات الفيديو عبر الخادم (`QA-012` DoD):** يتحقق `loadtest-video.mjs` برمجياً في كل استدعاء من أن `Content-Type` هو `application/json` بحجم أقل من `4 KB` وأن `playbackUrl` يشير مباشرة إلى نطاق شبكة الـ CDN الموقّع (`https://*.b-cdn.net/...`) وليس خادم التطبيق.

---

## 3. قياسات الفهارس وخط الأساس المحلي على PostgreSQL 18.6
- تم التحقق من خطط تنفيذ الاستعلامات التسعة الحرجة عبر `EXPLAIN ANALYZE` (`DB-009` — فهارس `ix_courses_listing`, `ix_attempt_one_active`, `ix_attempt_deadline`, `ix_notif_unread`) بالتوازي مع ضبط `fillfactor = 80` و`autovacuum_vacuum_scale_factor = 0.02` على جدول `exam_attempts` (`V006`) لمنع تضخم الصفحات أثناء تحديثات `JSONB` المتكررة.
- تم إثبات السلوك تحت التزاحم الفعلي على PostgreSQL 18.6 في `HighContentionConcurrencyStressIntegrationTest` (`25` خيط تفعيل كود متزامن + `30` خيط بدء محاولة متزامن بصفر أخطاء `5xx`).

---

## 4. أوامر التشغيل القياسية على `Staging`
```bash
# 1) فحص خط أساس القراءة (QA-010)
k6 run -e BASE=https://staging.talebsaidi.example.com ops/loadtest/loadtest-catalog.mjs

# 2) فحص ذروة لجنة امتحان 2,000 طالب (QA-011)
k6 run -e BASE=https://staging.talebsaidi.example.com \
       -e COURSE_ID=<STAGING_COURSE_UUID> \
       -e EXAM_ID=<STAGING_EXAM_UUID> \
       -e USERS_FILE=./users.staging.json \
       ops/loadtest/loadtest-exam.mjs

# 3) فحص ذروة 2,000 مشاهد فيديو ونبضات التقدم (QA-012)
k6 run -e BASE=https://staging.talebsaidi.example.com \
       -e COURSE_ID=<STAGING_COURSE_UUID> \
       -e LESSON_ID=<STAGING_LESSON_UUID> \
       -e USERS_FILE=./users.staging.json \
       ops/loadtest/loadtest-video.mjs
```
