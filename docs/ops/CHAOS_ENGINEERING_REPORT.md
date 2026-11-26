# تقرير اختبارات المرونة وهندسة الفوضى (Chaos & Resilience Engineering Report — `QA-013`)
**منصة طالب صعيدي — مرجع المواصفة: `final.pdf` ص 22–23، 102–103**

---

## 1. مصفوفة الأعطال المحاكاة والسلوك الفعلي المُثبت

| # | تجربة العطل المحاكى | الآلية المنفذة في الاختبار | السلوك المطلوب بالمواصفة | الإثبات البرمجي الفعلي |
|---|---|---|---|---|
| **1** | **سقوط كامل لخادم `Redis` أثناء لجنة امتحان ودخول طلاب** | توجيه عميل Redis إلى منفذ مغلق `127.0.0.1:1` مع مهلة `200ms` أثناء تنفيذ `login` و`startAttempt` و`autosave` و`submit` | استمرار الخدمة عبر PostgreSQL (`users.active_session_id` + DB fallback)، صفر أخطاء `5xx`، وبقاء `/actuator/health/readiness` في حالة `200 UP` مع ظهور `REDIS_CACHE=DEGRADED` في لوحة الإدارة | `ChaosAndResilienceIntegrationTest#chaos1_redisTotalOutageDuringExam_degradesGracefullyWithZero5xxAndReadinessUp` |
| **2** | **بطء شديد في استعلام قاعدة البيانات (`Slow Query / Lock`)** | حقن استعلام بطيء متعمد (`pg_sleep(2)`) تحت سقف `SET LOCAL statement_timeout = '250ms'` | قطع الاستعلام الشارد فوراً (`SQLState 57014`) دون تجميد خيوط `HikariCP` أو إسقاط الطلبات اللاحقة | `ChaosAndResilienceIntegrationTest#chaos2_slowDatabaseQuery_abortedByStatementTimeoutWithoutPoolExhaustion` |
| **3** | **موت/إعادة تشغيل نسخة تطبيق أثناء محاولة امتحان جارية** | بدء محاولة وحفظ إجابات `JSONB`، مسح كافة الكاشات المحلية بالذاكرة لمحاكاة التحول لـ `app-2`، ثم استئناف الطالب بنفس الـ JWT | استعادة نفس المحاولة `IN_PROGRESS` وكامل مسودة الإجابات المحفوظة والوقت المتبقي من PostgreSQL دون أي ضياع بيانات | `ChaosAndResilienceIntegrationTest#chaos3_statelessInstanceFailoverMidExam_preservesDraftAndResumesSeamlessly` |
| **4** | **تعطل أو مهلة مزود الفيديو الخارجي (`VideoProvider`)** | محاكاة فشل/استثناء من مزود البث مع التحقق المتزامن من مسارات الكتالوج والامتحانات | فشل معزول ومفهوم لمسار البث فقط، مع استمرار 100% من مسارات الكتالوج والواجبات والامتحانات والتسليم بصورة طبيعية | `ChaosAndResilienceIntegrationTest#chaos4_videoProviderFailure_isolatedWithoutImpactingCatalogOrExams` |
| **5** | **تحول حالة الجاهزية (`Readiness`) عند تعطل اعتماد حرج مقابل `Liveness`** | نشر حدث `AvailabilityChangeEvent(REFUSING_TRAFFIC)` ثم استعادته إلى `ACCEPTING_TRAFFIC` | تحول `/actuator/health/readiness` فوراً إلى `503 DOWN` لإخراج النسخة من `Nginx`، مع بقاء `/actuator/health/liveness` في حالة `200 UP` لمنع قتل الحاوية عشوائياً | `ChaosAndResilienceIntegrationTest#chaos5_readinessVsLivenessIsolationAndPrometheusSecurity_enforced` |
