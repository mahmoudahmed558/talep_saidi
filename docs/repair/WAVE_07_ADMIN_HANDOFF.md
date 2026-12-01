# WAVE 07 ADMIN HANDOFF — تقرير تسليم مركز قيادة السوبر أدمن (`ISS-01`)

- **الموجة:** `Wave 07` — `Super Admin Command Center` (`ديوان الإدارة ومراقبة المنصة مركزيًا`)
- **البنود المغلقة:** **`ISS-01`** (`#1` + `#11.4`) — الحالة النهائية: **`VERIFIED`**
- **تقدم خطة الإصلاح الشاملة:** **`17 / 18 VERIFIED`** (تتبقى بوابة الإصدار النهائية `Wave 08 — ISS-REL` فقط)
- **التاريخ:** `2026-12-02`
- **Code Commit:** `6d1d04d` (`feat(wave-07): complete 9-module Super Admin Command Center, broadcasts, emergency course oversight & masked audit CSV (ISS-01)`) — 53 ملفًا (+7,520 / -71)

---

## 1. ملخص الوحدات التسع المنجزة (9-Module Super Admin Command Center)

| # | الوحدة | الواجهة الخلفية (Spring Boot / PostgreSQL 18.6) | الواجهة الأمامية (React / TypeScript) | الضمانات الأمنية والمعمارية |
| :---: | :--- | :--- | :--- | :--- |
| **1** | **Executive + Ops Dashboard** | `AdminOverviewController`, `AdminExecutiveOverviewService`, `JdbcAdminOverviewRepository` (`GET /api/v1/admin/overview?periodDays=&refresh=`) | ترقية `AdminHealthPage` (`/admin/dashboard`) بمؤشرات الأعمال والتعليم الحية، شريط خط معالجة الفيديو، اختيار الفترة (`7/30/90` يومًا)، ودرج تعريفات المؤشرات بجانب صحة البنية التحتية و`ShedLock` | كاش قصير الأمد (`15s` TTL) مع تحديث فوري (`refresh=true`)، قراءات SQL مباشرة خالية من تسريب كيانات JPA عبر الوحدات |
| **2** | **User Governance** | `AdminUserGovernanceController`, `AdminUserGovernanceService`, `UserRepository` (`GET /api/v1/admin/users`, `POST /privileged`, `PATCH /{id}/suspend`, `PATCH /{id}/activate`, `POST /{id}/unlock`) | `AdminUsersPage` (`/admin/users`) بتصفية الأدوار الخمسة والحالات، إنشاء حسابات `SUPPORT`/`SUPER_ADMIN` بإقرار صريح + سبب، ونوافذ الإيقاف/التفعيل/فك القفل | تقنيع كامل لـ PII (`+20****001` و`a***@domain`)، **حماية آخر `SUPER_ADMIN` نشط بـ `409 ADM-005`**، وإنهاء فوري للجلسات مع تدقيق `before/after/actor/reason/correlationId` |
| **3** | **Teacher Oversight** | ترقية `TeacherAdminView`, `TeacherSpaceService`, `TeacherQuotaService` (`GET /api/v1/admin/teachers`) | ترقية `AdminTeachersPage` (`/admin/teachers`) لعرض الاستهلاك الفعلي مقابل الحدود (`usedStudents/maxStudents`, `usedStaff/maxStaff`, `usedVideoAssets/maxVideoAssets`, `usedVideoMinutes/maxVideoMinutes`) | إعادة استخدام آمنة لمسار الإدارة القائم دون كسر `BR-13` (لا يوجد حذف نهائي لمساحات الأساتذة) |
| **4** | **Global Course Oversight** | `V021` (`courses.admin_suspended_at/by/reason`), `Course.emergencySuspend/liftEmergencySuspension`, `AdminCourseOversightController/Service`, `AdminGovernanceNotificationListener`, حجب فوري في `CatalogPublicService`, `CourseCatalogGateway`, `StudentCourseCatalogService`, `CatalogCourseService.directPublishCourse` | `AdminCoursesPage` (`/admin/courses`) مع تمييز واضح بين `إيقاف طوارئ إداري` والأرشفة، ونوافذ الإيقاف والرفع بسبب إلزامي | **إيقاف الطوارئ ≠ الأرشفة/الحذف**: يحتفظ بـ `status` والدروس والاشتراكات، يُخفي المقرر فورًا (`404` للعامة)، يمنع إعادة نشره من الأستاذ بـ **`403 ADM-007`**، ويُخطر الأستاذ المالك عبر حدث منفصل |
| **5** | **Enrollments & Activation Codes** | `AdminEnrollmentAndCodesController`, `AdminEnrollmentOversightService` (`GET /activation-codes/batches`, `POST /activation-codes/inspect`, `GET /enrollments`, `POST /enrollments/exceptional-grant`, `POST /enrollments/{id}/exceptional-revoke`) | `AdminEnrollmentsAndCodesPage` (`/admin/enrollments`) بتبويبي الدفعات والفحص الآمن بالبصمة + الاشتراكات العالمية والمنح/السحب الاستثنائي | صفر أكواد خام في إحصاءات الدفعات؛ الفحص يحسب `HMAC` خادميًا ولا يُعيد الكود الخام ولا البصمة الكاملة ولا الأكواد المجاورة؛ المنح الاستثنائي يحفظ `teacherId` المالك للمقرر؛ والسحب يُطلق `EnrollmentStatusChangedEvent` |
| **6** | **Broadcast & System Banner** | `V021` (`admin_broadcasts`, `admin_broadcast_deliveries`), `AdminBroadcast`, `AdminBroadcastRepository`, `AdminBroadcastService`, `AdminBroadcastController`, `GET /api/v1/public/banners` | `AdminBroadcastsPage` (`/admin/broadcasts`) + شريط `PublicSystemBannersStrip` في `PublicLayout` و`WorkspaceShell` | معاينة عدد المستلمين قبل الإرسال، توصيل غير حاجز على `Java 21 Virtual Threads` بعد التزام قاعدة البيانات (`afterCommit`)، تكرار آمن عبر `Idempotency-Key` وسجل `admin_broadcast_deliveries` (Exact-Once)، جدولة وانتهاء وإلغاء فوري للافتات |
| **7** | **Media Monitor** | `AdminMediaMonitorController`, `AdminMediaMonitorService` (`GET /media/summary`, `GET /media/videos?staleOnly=`, `POST /media/videos/{id}/reconcile`) | `AdminMediaMonitorPage` (`/admin/media`) ببطاقات الحالات والعالقة (`> 30 دقيقة`) ونافذة مزامنة المزوّد بسبب إلزامي | يستعلم `VideoProvider` الفعلي عبر `StaleVideoProcessingSafetyNet` **ولا يزوّر حالة `READY` أبدًا** |
| **8** | **Audit Center + Masked CSV** | ترقية `AuditLogQueryService.exportAuditLogsCsv` و`AdminAuditLogController` (`GET /api/v1/admin/audit-logs/export`) | ترقية `AdminAuditLogPage` (`/admin/audit-log`) بفلاتر `actorId`/`from`/`to` وزر «تصدير CSV مقنّع للخصوصية» | حفظ سجل `audit_log` كـ Append-Only بـ Trigger قاعدة بيانات `trg_audit_log_append_only` (`SQLSTATE 42501`)؛ تقنيع الهواتف والإيميلات وIP (`127.0.0.***`) وحقول التوكنات، تحييد حقن صيغ CSV، وتدقيق عملية التصدير نفسها بحدث `AUDIT_LOG_EXPORTED` |
| **9** | **Lookup Management Guard** | ترقية `PlatformSettingsService.deleteLookup` بفحص مراجع الجداول (`courses`, `student_profiles`, `teacher_profiles`, `questions`) | ترقية `AdminSettingsPage` (`/admin/settings`) بنافذة «تعديل العنصر المرجعي» (`PUT /api/v1/admin/lookups/{id}`) وتبديل التفعيل بدل الحذف | حماية المراجع المستخدمة بـ **`409 ADM-006 LOOKUP_IN_USE`** لمنع كسر البيانات التاريخية |

---

## 2. مصفوفة الصلاحيات وعقود الـ API (RBAC & API Matrix)

- **القاعدة الحاكمة:** كافة مسارات `/api/v1/admin/**` محمية بـ `@SuperAdminOnly` / `@PreAuthorize("hasRole('SUPER_ADMIN')")` وتعيد `403 Forbidden` لكل من `STUDENT`, `TEACHER`, `MODERATOR`, `SUPPORT`.
- **المسار العام الوحيد المضاف:** `GET /api/v1/public/banners` (قراءة فقط للافتات النشطة غير المنتهية دون كشف أي بيانات حساسة).
- **أكواد الأخطاء المضافة (`ErrorCode.java` + `error-messages.ts`):**
  - `ADM-005` (`409 Conflict`): `LAST_SUPER_ADMIN_PROTECTED` — حماية آخر مدير أعلى نشط.
  - `ADM-006` (`409 Conflict`): `LOOKUP_IN_USE` — منع حذف عنصر مرجعي مستخدم.
  - `ADM-007` (`403 Forbidden`): `COURSE_ADMIN_SUSPENDED` — منع الأستاذ من تجاوز إيقاف الطوارئ الإداري.
  - `ADM-008` (`404 Not Found`): `BROADCAST_NOT_FOUND`.
  - `ADM-009` (`409 Conflict`): `BROADCAST_STATE_INVALID`.
  - `ADM-010` (`400 Bad Request`): `ADMIN_REASON_REQUIRED`.

---

## 3. نتائج بوابات التحقق والاختبار الفعلية (PostgreSQL 18.6 + Vitest + Vite)

### أ. اختبارات الخلفية (Maven / Spring Boot 4.1.2 / PostgreSQL 18.6)
الأمر المنفَّذ:
```powershell
.\mvnw.cmd test "-Dtest=Wave07SuperAdminCommandCenterIntegrationTest,ArchitectureRulesTest,DatabaseDesignSpecTest,Postgres18CompatibilityTest,AdminHealthDashboardIntegrationTest,AdminAndSupportIntegrationTest,PlatformSettingsAndLookupsIntegrationTest,AuditAndNotificationIntegrationTest,CrossTenantMatrixIntegrationTest"
```
- **النتيجة الإجمالية:** **`186 / 186 PASS`** (`Failures: 0, Errors: 0, Skipped: 0`)
  - `Wave07SuperAdminCommandCenterIntegrationTest`: **`9 / 9 PASS`** (مصفوفة 403 لغير السوبر أدمن، مطابقة مؤشرات Executive مع SQL الفعلي، حماية آخر `SUPER_ADMIN` بـ `409 ADM-005`، استهلاك الأساتذة الحي، إيقاف الطوارئ للمقرر ومنع إعادة النشر `403 ADM-007` واستعادته، فحص الكود بالـ HMAC دون تسريب + المنح/السحب الاستثنائي، البث غير الحاجز + `Idempotency-Key` + `public/banners` + الإلغاء، مرصد الوسائط والمزامنة الصادقة، Trigger منع تعديل/حذف `audit_log` + تصدير CSV المقنّع + حماية حذف `Lookups` المستخدمة بـ `409 ADM-006`).
  - `ArchitectureRulesTest`: **`9 / 9 PASS`** (احترام كامل لحدود Modular Monolith).
  - `Postgres18CompatibilityTest` (`V001..V021`) + `DatabaseDesignSpecTest` (`3 / 3`) + `CrossTenantMatrixIntegrationTest` + بقية مجموعات الإدارة والتدقيق: **`100% PASS`**.

### ب. اختبارات وبناء الواجهة الأمامية (TypeScript + Vitest + Vite)
- `npm run typecheck` (`tsc --noEmit`): **EXIT 0**
- `npm test` (`vitest run`): **`15 / 15` ملف اختبار، `80 / 80` اختبار PASS** (بما فيها `wave7-super-admin-command-center.test.tsx` بـ `6 / 6` اختبارات).
- `npm run build` (`vite build`): **EXIT 0** (`AdminCommandCenterPages` مقسَّم بكفاءة `10.26 kB gzip` دون تضخيم حزمة الطالب).

---

## 4. ملاحظات ترحيل لـ Wave 08 (Final Regression & Release Gate)
- تم إصلاح خطأين حقيقيين كشفتهما اختبارات PostgreSQL 18.6 قبل الإغلاق (`enrollments.created_at` في `JdbcAdminOverviewRepository` ومخطط جدول `admin_broadcast_deliveries` في `AdminBroadcastService`) وتوحيد معاملات الاستعلام (`q`, `staleOnly`) ومسارات `/exceptional-grant` و`/exceptional-revoke` بين الباك والفرونت.
- بقيت الملفات المحلية المحمية (`run-local.ps1` و`src/main/resources/application-local.yml`) غير ملموسة وغير مضافة في Git.
- الجاهزية للانتقال إلى **`Wave 08`** (`PROMPT_08_FINAL_REGRESSION_AND_RELEASE_GATE.md`): **100% جاهز**.
