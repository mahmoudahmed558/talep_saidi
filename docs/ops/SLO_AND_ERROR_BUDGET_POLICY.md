# سياسة أهداف مستوى الخدمة وميزانية الخطأ (SLO & Error Budget Policy — `OPS-013`)
**منصة طالب صعيدي — مرجع المواصفة: `final.pdf` ص 21–22، 116–117**

---

## 1. جدول المؤشرات والأهداف الرسمية ومصادر قياسها (SLIs & SLOs)

| المؤشر الخدمي (SLI) | الهدف المعتمد (SLO) | مصدر القياس الفعلي (Data Source / PromQL) | عتبة التنبيه الفوري |
|---|---|---|---|
| **توافر الـ API الشهري العام** | **`>= 99.9%`** شهرياً (حد التوقف المسموح: **`43.2 دقيقة/شهر`**) | فحص Uptime الخارجي على `/healthz` + `1 - (sum(rate(http_server_requests_seconds_count{status=~"5.."}[30d])) / sum(rate(http_server_requests_seconds_count[30d])))` | `ApiInstanceDown` (`>2m`) و`High5xxErrorRate` (`>2%` لـ 5 دقائق) |
| **توافر الخدمة وقت الامتحانات الرسمية** | **`>= 99.95%`** (لا توقف أثناء نافذة اللجنة الرسمية) | نفس معادلة التوافر مقيدة بنافذة اللجنة الرسمية + `taleb_exam_autosubmit_overdue == 0` | تنبيه هاتفي `P1` فوري عند أي `5xx > 0.5%` |
| **نسبة نجاح الحفظ التلقائي والتسليم** | **`>= 99.9%`** من الطلبات الصحيحة | `sum(rate(http_server_requests_seconds_count{uri=~".*/attempts/.*",status!~"5.."}[5m])) / sum(rate(http_server_requests_seconds_count{uri=~".*/attempts/.*"}[5m]))` | `High5xxErrorRate` |
| **زمن استجابة القراءة العادية (الكتالوج والصفحات العامة)** | **`p95 < 300 ms`** و**`p99 < 800 ms`** | `histogram_quantile(0.95, sum(rate(http_server_requests_seconds_bucket{method="GET",uri=~"/api/v1/(courses|learning-paths|public/.*)"}[5m])) by (le))` | `HighApiLatencyP95` + اختبار `loadtest-catalog.mjs` |
| **زمن طلب الحفظ التلقائي لإجابة الامتحان (`Autosave`)** | **`p95 < 150 ms`** | `histogram_quantile(0.95, sum(rate(http_server_requests_seconds_bucket{uri=~".*/attempts/.*/answers"}[5m])) by (le))` | `ExamAutosaveSloBreach` (`> 150ms` لـ 5 دقائق) |
| **زمن بدء محاولة الامتحان (`Start Attempt`)** | **`p95 < 500 ms`** | `histogram_quantile(0.95, sum(rate(http_server_requests_seconds_bucket{uri=~".*/attempts/start"}[5m])) by (le))` | اختبار `loadtest-exam.mjs` ولوحة Grafana |
| **زمن تفويض بدء الفيديو + CDN** | تفويض API **`p95 < 300 ms`**؛ بدء التشغيل على 4G **`< 3 ثوانٍ`** | `histogram_quantile(0.95, sum(rate(http_server_requests_seconds_bucket{uri=~".*/playback"}[5m])) by (le))` + تحليلات Bunny CDN | اختبار `loadtest-video.mjs` |
| **التعافي من الكوارث (`RPO / RTO`)** | **`RPO <= 15 دقيقة`** و**`RTO <= 60 دقيقة`** | سجل تمرين الاسترجاع الشهري `restore-test.sh` + أرشفة `WAL` (`archive_timeout = 300s`) | فشل `taleb-saidi-backup.timer` (`> 26 ساعة`) |

---

## 2. حساب وحوكمة ميزانية الخطأ (Error Budget Governance)
- **حساب الميزانية الشهرية (30 يوماً = `43,200 دقيقة`):**
  $$\text{Error Budget}_{99.9\%} = 43,200 \times (1 - 0.999) = 43.2 \text{ minutes/month}$$
  $$\text{Exam Window Budget}_{99.95\%} = 43,200 \times (1 - 0.9995) = 21.6 \text{ minutes/month}$$
- **سياسة الصرف والتجميد التلقائي:**
  1. **استهلاك `< 50%` من الميزانية:** يستمر نشر الميزات والتحسينات وفق جدول الـ Sprints المعتاد (خارج فترات تجميد الامتحانات).
  2. **استهلاك `50% – 99%` من الميزانية:** يُشترط مراجعة مضاعفة لكل نشر وتجربة كاملة على `Staging` لمدة 24 ساعة.
  3. **استهلاك `100%` من الميزانية قبل نهاية الشهر:** **تجميد فوري للميزات الجديدة** وتوجيه 100% من جهد الهندسة نحو الاستقرار، وتحسين الاستعلامات، وتغطية الاختبارات، وسد فجوات الرصد.

---

## 3. دورية المراجعة وقرارات التوسع (Monthly Review & Scaling Triggers)
تُعقد مراجعة شهرية في أول يوم سبت من كل شهر لمراجعة لوحة `Grafana` واتخاذ قرار التوسع وفق خارطة المواصفة (`final.pdf` ص 40):
1. أي استعلام يتجاوز `100 ms` -> فحص `EXPLAIN (ANALYZE, BUFFERS)` وضبط الفهارس أولاً.
2. استمرار استهلاك `CPU > 60%` على نسختي التطبيق -> إضافة نسخة ثالثة `app-3` خلف `Nginx`.
3. تجاوز اتصالات قاعدة البيانات `60%` من `max_connections` -> إدراج `PgBouncer` بتجميع `Transaction Pooling`.
4. تأثير تقارير الأساتذة على القاعدة وقت الذروة -> تفعيل `Read Replica` مخصصة للقراءة والتقارير.
