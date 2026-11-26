# دليل التشغيل والاستجابة للأعطال الشائعة (Incident Runbooks — `OPS-010`)
**منصة طالب صعيدي — مرجع المواصفة: `final.pdf` ص 94، 115–120**

---

## 1. تصنيف الحوادث وأدوار الاستجابة (Severity & Ownership)
| التصنيف | التعريف | زمن الاستجابة المستهدف | قائد الحادث (Incident Commander) |
|---|---|---|---|
| **Sev-1 (حرج)** | توقف كامل للمنصة، أو فشل بدء/تسليم امتحان جماعي جارٍ، أو اشتباه اختراق أمني/تسرب بيانات | فوري (`<= 5 دقائق` — اتصال هاتفي آلي) | مهندس المناوبة الأول (Primary On-Call) + مدير المنصة |
| **Sev-2 (مرتفع)** | سقوط Redis، تعطل مزود الفيديو أو SMS، امتلاء القرص `>80%`، أو تأخر التسليم الآلي | `<= 15 دقيقة` | مهندس المناوبة الأول |
| **Sev-3 (متوسط)** | بطء في تقارير الأستاذ أو فشل مهمة فرعية غير حرجة | خلال ساعات العمل (`<= 4 ساعات`) | مهندس الباك إند |

---

## 2. كتيبات الاستجابة التفصيلية (Step-by-Step Sev-1 / Sev-2 Runbooks)

### Runbook #1: بطء شامل في الطلبات أو استنزاف مجمع اتصالات `HikariCP` (`HikariPoolExhaustion`)
- **الاكتشاف:** تنبيه `HikariPoolExhaustion` (`hikaricp_connections_pending > 0`) أو ارتفاع `p95 > 1s`.
- **الاحتواء والتشخيص الفوري:**
  1. افتح لوحة `Grafana` أو `/api/v1/admin/health/dashboard` للتحقق من `threadsAwaitingConnection`.
  2. افحص الاستعلامات العالقة في PostgreSQL:
     ```sql
     SELECT pid, state, wait_event_type, wait_event, now() - query_start AS duration, left(query, 100)
     FROM pg_stat_activity
     WHERE state <> 'idle'
     ORDER BY duration DESC;
     ```
  3. ألغِ أي استعلام عالق يتجاوز 15 ثانية دون قتل العملية:
     ```sql
     SELECT pg_cancel_backend(<pid>);
     ```
  4. إن كان السبب ضغط تقارير ثقيلة أثناء لجنة امتحان: أوقف استخراج التقارير مؤقتاً واترك الأولوية لمسارات الامتحان.

### Runbook #2: ارتفاع أخطاء `5xx` بعد نشر جديد (`High5xxErrorRate`)
- **الاكتشاف:** تنبيه `High5xxErrorRate` (`5xx > 2%` لمدة 5 دقائق) عقب تشغيل `deploy.sh`.
- **الاحتواء الفوري (التراجع أولاً ثم التحقيق):**
  1. نفّذ التراجع الفوري للنسخة المستقرة السابقة المحفوظة في `.last_good_version`:
     ```bash
     APP_VERSION="$(cat .last_good_version)" SKIP_PRE_DEPLOY_BACKUP=true ./ops/scripts/deploy.sh
     ```
  2. تحقق من عودة `/healthz` لـ `200 OK` وانخفاض `5xx` إلى `0%` في لوحة Grafana.
  3. ابحث في سجلات JSON عن بصمة الخطأ (`fingerprint`) ورقم التتبع (`correlationId`):
     ```bash
     grep '"level":"ERROR"' /var/lib/docker/volumes/prod_applogs/_data/taleb-saidi.json.log | tail -n 20
     ```

### Runbook #3: سقوط أو عدم استجابة `Redis`
- **السلوك المصمم (`Fail-Open` — `D-009`):** التطبيق يستمر تلقائياً بالاعتماد على PostgreSQL (`users.active_session_id` للجلسات، وقاعدة البيانات للإعدادات، وذاكرة التطبيق المؤقتة لـ Rate Limit)، وتظل نقطة `/actuator/health/readiness` في حالة `UP` لعدم إسقاط الخدمة.
- **العلاج والاستعادة:**
  1. افحص حاوية Redis والذاكرة: `docker compose -f ops/docker-compose.prod.yml logs --tail=50 redis`.
  2. أعد تشغيل الحاوية إن توقفت: `docker compose -f ops/docker-compose.prod.yml restart redis`.
  3. راقب انخفاض الحمل الإضافي على PostgreSQL وعودة حالة `REDIS_CACHE` في ديوان الإدارة من `DEGRADED` إلى `UP`.

### Runbook #4: تعطل مزود الفيديو الخارجي (`Bunny Stream CDN`)
- **الاكتشاف:** شكاوى تعذر تشغيل الفيديو مع عمل باقي المنصة (الكتالوج، الواجبات، الامتحانات) بشكل طبيعي.
- **الاحتواء والتواصل:**
  1. تحقق من صفحة حالة BunnyCDN وصلاحية مفاتيح `BUNNY_STREAM_*`.
  2. انشر تنبيهاً في صفحة الحالة (`ops/status-page/index.html`) ومركز التنبيهات للطلاب بأن الواجبات والامتحانات متاحة وجارٍ متابعة شبكة البث.
  3. لا تقم بأي نشر عشوائي للكود؛ إن طال العطل عن 4 ساعات في خطة التعافي الكارثي، يمكن تبديل `VIDEO_PROVIDER` عبر الواجهة المعزولة `VideoProvider`.

### Runbook #5: تعطل مزود رسائل `SMS / OTP` أو هجوم `SMS Pumping`
- **الاكتشاف:** تنبيه `OtpCircuitBreakerOpen` أو ارتفاع طلبات OTP دون تفعيل.
- **الاحتواء:**
  1. في حالة الهجوم الاقتصادي (`SMS Pumping`): افتح «ديوان الإدارة -> مفاتيح الحماية والطوارئ» وفعّل **قاطع طوارئ الـ OTP** فوراً بسبب موثق في `audit_log`.
  2. الطلاب المسجلون مسبقاً يستمرون في تسجيل الدخول بكلمة المرور بشكل طبيعي دون تأثر.
  3. للحالات العاجلة لطلاب جدد أثناء تعطل المزود: يمكن لفريق `SUPPORT` مساعدتهم بعد التحقق الهاتفي، أو تحويل `SMS_ENDPOINT_URL` لمزود الرسائل البديل.

### Runbook #6: امتلاء القرص أو ضغط الذاكرة (`>80%`)
1. افحص استهلاك القرص: `df -h` و`du -sh /var/lib/docker/* /var/backups/lms/*`.
2. نظّف صور Docker غير المستخدمة بحذر (دون مسح الـ Volumes!): `docker image prune -af`.
3. تأكد من عمل أرشفة `WAL` وحذف النسخ المحلية الأقدم من `KEEP_DAYS` بعد التأكد من وجودها في التخزين الخارجي.

### Runbook #7: اشتباه اختراق أمني أو تسرب مفاتيح (`Security Breach`)
1. **الاحتواء الفوري:** دوّر `JWT_SECRET` و`POSTGRES_PASSWORD` و`BUNNY_STREAM_API_KEY` في `.env` وأعد تشغيل النسختين لإبطال كافة الجلسات النشطة فوراً.
2. **حفظ الأدلة:** خذ نسخة فورية من سجلات `audit_log` وسجلات JSON وNginx قبل أي تنظيف.
3. **التتبع:** استعلم في `audit_log` عبر `correlationId` وعناوين IP المشتبهة وحدد النطاق المتأثر.

### Runbook #8: تعطل الخادم بالكامل واستعادة الخدمة (`Total Host Loss — RTO <= 60m`)
1. أنشئ خادم Ubuntu 24.04 جديداً وشغّل `harden-ubuntu-host.sh` (10 دقائق).
2. اسحب ملفات `ops/` من Git وأنشئ `.env` من خزنة الأسرار (5 دقائق).
3. شغّل حاوية `postgres`، واسحب آخر نسخة مشفرة `lms-*.dump.enc` عبر `rclone`، واستعدها بأمر فك التشفير + `pg_restore -j 4` (20 دقيقة).
4. شغّل باقي خدمات `docker-compose.prod.yml`، نفّذ `healthz`، وحوّل سجل `Cloudflare DNS` للخادم الجديد (10 دقائق — الإجمالي `~45 دقيقة <= 60m RTO`).

---

## 3. سجل تمرين المحاكاة المكتبي (Tabletop Incident Exercise — `OPS-010` Evidence)
- **التاريخ:** 2026-11-26 | **السيناريو المحاكى:** تعطل مفاجئ لـ Redis متزامن مع بطء استعلام أثناء لجنة امتحان لـ 1,500 طالب.
- **مسار التحقق:** تم التحقق برمجياً في `ChaosAndResilienceIntegrationTest` من استمرار `readiness=200 UP` وعمل الحفظ التلقائي والتسليم عبر PostgreSQL دون أي خطأ `5xx`، وإلغاء الاستعلام المتجاوز لمهلة `statement_timeout` دون تجميد خيوط `HikariCP`.

---

## 4. قالب مراجعة ما بعد الحادث بلا لوم (Blameless Postmortem Template)
```markdown
# تقرير ما بعد الحادث (Postmortem): [عنوان مختصر]
- **التاريخ والمدة:** من [HH:MM UTC] إلى [HH:MM UTC] (إجمالي الدقائق المستهلكة من Error Budget)
- **التصنيف:** Sev-1 / Sev-2 | **قائد الحادث:** [الاسم]
- **الأثر على الطلاب والأساتذة:** [عدد المحاولات أو الطلبات المتأثرة]
- **الخط الزمني (Timeline):** اكتشاف التنبيه -> الاحتواء -> الاستعادة
- **السبب الجذري التقني (Root Cause):** [بدون لوم أشخاص]
- **الإجراءات الوقائية (Action Items):** [اختبار آلي جديد / قاعدة تنبيه / تحسين Runbook]
```
