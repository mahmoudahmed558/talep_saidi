# HANDOFF — Taleb Saidi (منصة طالب صعيدي)

- **Handoff timestamp:** 2026-11-25 14:54 Cairo Time
- **Workspace path:** `D:\elsaidi_ya_3am`
- **App repository path:** `D:\elsaidi_ya_3am\TalebSaidi` (Frontend at `D:\elsaidi_ya_3am\TalebSaidi\frontend`)
- **Read-only visual reference path:** `D:\elsaidi_ya_3am\Complete Taleb Saidi LMS Frontend` (DO NOT MODIFY)
- **Canonical execution kit path:** `D:\elsaidi_ya_3am\TalebSaidi_SpringBoot_Mahmoud_Kit`
- **Antigravity Prompt Kit paths:**
  - `D:\elsaidi_ya_3am\TalebSaidi_Antigravity_Prompt_v2_Kit`
  - `D:\elsaidi_ya_3am\TalebSaidi_Antigravity_Prompt_Kit`
- **Branch:** `main`
- **Git status:** Phase 13 Wave 5 (`CAT-008` + `FE-008` + `FE-009`) 100% COMPLETE (`120` canonical tasks DONE; Phase 06 `CAT-001..008` 100% COMPLETE!). Ready for Final Frontend Wave 6 (`FE-010` + `FE-012`).

## Exact Stopping Point
- **Last fully DONE Task IDs:**
  - `CAT-008` + `FE-008` + `FE-009` (**Wave 5 — Full Teacher & Moderator Workspaces + Lazy Code-Splitting**):
    1. Built `teacher-content-api.ts`, `teacher-ops-api.ts`, `http.postBlob`, `TeacherContentPages.tsx`, `TeacherReviewAndExamsPages.tsx`, `TeacherOpsPages.tsx`, and `ModeratorPages.tsx` (15 screens total) + `React.lazy` portal splitting in `App.tsx`.
    2. Verified: `tsc --noEmit` (0 errors), Vitest **31/31 PASS**, `vite build` (Exit Code 0, initial bundle `465.67 kB`).
  - `ASM-011` + `FE-006` + `FE-011` (**Wave 4 — Exam Center, Timed Exam Runner, Homework, Results & Manual Grading Workbench**):
    1. Built `student-assessments-api.ts` (including `AttemptDraftCodec` hydrator + payload builder) and `grading-api.ts`.
    2. Built `ExamRunnerPage.tsx` («ورقة الامتحان» with `Idempotency-Key`, 409 `ASM-008` resume, UTC countdown, monotonic `clientSeq` autosave + 25s heartbeat, `sessionStorage` offline queue + `D-014` grace alert, mobile Bottom-Sheet question palette, atomic submit), `StudentAssessmentsPages.tsx` («بندر الامتحانات», «دفتر التكليفات», «كشف الدرجات» enforcing `ASM-014`), and `ManualGradingPages.tsx` («الجرد والتصحيح» shared across `/teacher/grading` and `/moderator/grading` with FIFO queue, rubric, batch essay grading with `expectedVersion`, `BR-12` mandatory-reason score adjustment, and teacher `release-results`).
    3. Verified: `tsc --noEmit` (0 errors), Vitest **26/26 PASS**, `vite build` (Exit Code 0).
  - `LRN-002` + `FE-005` + `FE-007` + `REV-005` (**Wave 3 — Student Learning Portal, Protected HLS Player & Notification Center**):
    1. Live `student-learning-api.ts`, `notifications-api.ts`, `ProtectedHlsPlayer.tsx` (lazy `import('hls.js')` + native Safari HLS + moving forensic watermark + 30s heartbeat + 240p weak-net toggle + signed stream recovery), `StudentLearningPages.tsx` («ساحة الدار»، «حصصي»، «مجلس المادة»، «مجلس الشرح» مع تذاكر PDF الموقعة `MED-008` وفرض `ASM-014`), `NotificationsPage.tsx` («التنبيهات»), and live unread Bell badge in `Layouts.tsx`.
    2. Verified: `tsc --noEmit` (0 errors), Vitest **21/21 PASS**, `vite build` (Exit Code 0, main bundle `492 kB` + separate `hls.js` chunk).
  - `FE-003` + `FE-004` (**Wave 2 — Auth/OTP Portal & 1:1 Public Storefront**):
    1. Live `account-api.ts`, `public-api.ts`, `schemas.ts`, `AuthPages.tsx`, `ProfilePage.tsx`, and `PublicPages.tsx` (1:1 Figma visual art direction + Official Saidi Dictionary + Mobile-First responsiveness + real `D-012` account deletion + real `/api/v1/public/teachers` + live HLS free-preview playback).
    2. Verified: `tsc --noEmit` (0 errors), Vitest **16/16 PASS**, `vite build` (Exit Code 0).
  - `FE-001` + `FE-002` (**Wave 1 — Frontend Foundation, Mobile-First Design System, Official Saidi Identity Dictionary & Custom Saidi Error Screens**):
    1. Scaffolded `TalebSaidi/frontend` (React 19 + Vite 6 + TypeScript 5.7 + Tailwind v4 RTL + self-hosted Cairo/Changa/Ubuntu fonts + 61 Figma heritage assets + safe static-shell PWA `sw.js` + GitHub Actions CI job).
    2. Built `src/api/http.ts` & `src/api/types.ts` unwrapping `ApiResponse<T>.data`, extracting `accessToken.accessToken`, single-flight silent refresh on `401`, `X-Correlation-Id` capture, `SEC-008` device-blocked routing, and `1-based <-> 0-based` pagination normalization.
    3. Codified the official Upper Egypt Cultural Identity Dictionary in `src/constants/saidi-dictionary.ts` and built `src/components/ui/index.tsx`, `src/layouts/Layouts.tsx` (with mobile Bottom Navigation Bar + Drawer), and `src/components/feedback/SaidiErrorScreens.tsx` (`403`, `404`, `401`, `SEC-008`, `Offline`, `500`).
    4. Verified: `npm run typecheck` (0 errors), `npm test` (12/12 PASS), `npm run build` (Exit Code 0).
  - `LRN-003` + `TEN-008` + **Wave 0 Backend Gap Closure** (`D-049`):
    1. `LRN-003`: Unified Student Progress Dashboard (`GET /api/v1/student/dashboard` — «ساحة الدار») with single-source-of-truth lesson progress, resume target, active courses, available/upcoming assessments, strict `ASM-014` score disclosure guard, and notifications summary.
    2. `TEN-008`: Unified Teacher & Moderator Workspace Dashboard (`GET /api/v1/teacher/dashboard` — «ديوان الأستاذ») strictly scoped by `effectiveTeacherId`, exposing aggregated workspace counts, live `TeacherQuotaUsageView`, recent courses, and pending review queue preview.
    3. Public Teachers Directory (`GET /api/v1/public/teachers` & `GET /api/v1/public/teachers/{slug}` — «أهل العلم») returning only `ACTIVE` spaces with grouped `publishedCoursesCount` and zero PII/quota leakage.
    4. Student Self-Service Account Deletion (`D-012` — `GET/DELETE /api/v1/student/account` & `POST /api/v1/student/account/delete` — «ضبط حسابك») verifying current password, erasing devices/progress/notifications/profile, expiring active enrollments to free teacher quota seats while preserving historical FKs, anonymizing user PII, evicting active session + clearing refresh cookie, and auditing `STUDENT_SELF_DELETED_ACCOUNT`.
    5. Super Admin OTP Emergency Circuit Breaker (`AD-05` — `GET /api/v1/admin/security/otp-controls` & `PUT .../circuit-breaker` — «مفاتيح الحماية والطوارئ») toggling `OtpAbuseGuard` live with mandatory audited reason (`OTP_CIRCUIT_BREAKER_TOGGLED`).
    6. Automated Verification: `WaveZeroDashboardsAndGapsIntegrationTest` (PostgreSQL 18) + `ArchitectureRulesTest` -> **10/10 PASS (Exit Code 0)**.
  - `ADM-005` (Health Dashboard وعمليات الدعم — `D-048`، ص 20، 115-120):
    1. توفير وحدة تحكم إدارية عليا `AdminHealthDashboardController` تحت `/api/v1/admin/health` محمية حصرياً بـ `@SuperAdminOnly`.
    2. خدمة تجميع مؤشرات الصحة التشغيلية `SystemHealthDashboardService` تراقب اتصال PostgreSQL ومجمع اتصالات HikariCP النشطة والخاملة، واتصال Redis في وضعية Fail-Open المرنة، ومساحة التخزين، واستهلاك ذاكرة JVM والخيوط، ومقاييس المعالج عبر Micrometer.
    3. مراقبة تأخر المهام المجدولة الموزعة عبر استعلام جدول `shedlock` لحساب زمن التأخير وحالة المهام.
    4. الامتثال التام لمعيار القبول (Zero Infrastructure Secrets Leakage) مع توفير نقاط فحص سريع للحيوية والجاهزية (`/live`, `/ready`).
    5. تأمين نقطة `/actuator/health` للعامة بحيث تعيد فقط الحالة العامة دون تفاصيل، وحظر أي استعلام غير مصرح لنقاط `/actuator/**` الحساسة.
    6. التحقق عبر الاختبارات المؤتمتة: نجاح 15/15 اختباراً في `AdminHealthDashboardIntegrationTest` و `ArchitectureRulesTest`.
  - `ADM-002` (إدارة الإعدادات العامة والجداول المرجعية المركزية — `D-047`، ص 20 في المواصفة):
    1. إنشاء جدول `platform_lookups` وجدول `platform_settings` عبر هجرة Flyway رقم `V016`.
    2. بذر الصفوف والمواد والمحافظات الـ 27 المصرية مع أولوية فرز محافظات الصعيد (`D-007`) وإعدادات وسياسات الاحتفاظ الافتراضية.
    3. تطبيق التخزين المؤقت عبر Spring Cache / Redis (`platform_lookups` و `platform_settings`) مع إبطال الكاش فورياً (`@CacheEvict(allEntries = true)`)، وتوفير `CacheErrorHandler` مرن (Fail-Open) للتحول التلقائي لقاعدة البيانات في حال انقطاع Redis دون إطلاق 500.
    4. قفل تفاؤلي (`@Version`) على الإعدادات لحماية التحديث المتزامن من التضارب وإرجاع `409 BIZ-001`.
    5. نقاط نهاية عامة للواجهات (`/api/v1/public/settings/config`, `/api/v1/public/lookups`) بدون تسريب أسرار الإدارة، ونقاط تحكم كاملة لـ Super Admin مع توثيق كافة العمليات في `audit_log`.
  - `ADM-003` (إدارة كوتة وحدود الأساتذة من قبل Super Admin — `D-047`، ص 20 في المواصفة):
    1. نقطة نهاية Super Admin لتعديل الكوتة: `PUT /api/v1/admin/teachers/{teacherId}/quotas` بقفل تشاؤمي (`PESSIMISTIC_WRITE`).
    2. منع القيم غير المنطقية أو السالبة (`maxStudents >= 1`, `maxStaff >= 0`, `maxVideoAssets >= 0`, `maxVideoMinutes >= 0`).
    3. فحص الاستهلاك الحي الفعلي ومنع تخفيض الكوتة إلى ما دون عدد الطلاب المسجلين أو المساعدين النشطين أو أصول/دقائق الفيديو المستخدمة حالياً مع إرجاع `400 ADM-003 (QUOTA_INVALID_VALUE)`.
    4. اشتراط سبب إداري إلزامي (5 إلى 500 حرف) وتوثيق سجل تدقيق `TEACHER_QUOTA_UPDATED` بالقيم القديمة والجديدة والسبب.
    5. التحقق عبر الاختبارات المؤتمتة: نجاح 27/27 اختبار تكامل وتوافقية PostgreSQL 18 بنسبة 100%.
  - `ADM-001` (إدارة حسابات الأساتذة من قبل Super Admin — `D-046`، قاعدة `BR-13`، ص 10، 20):
    1. توفير وحدة تحكم إدارية عليا `AdminTeacherSpaceController` تحت `/api/v1/admin/teachers` محمية حصرياً بـ `@SuperAdminOnly`.
    2. دعم استعراض وفلترة وبحث حسابات ومساحات الأساتذة مع الترقيم الموحد `PageResponse` وفلترة الحالة والبحث النصي في الاسم واسم المستخدم والمساحة (`TeacherProfileRepository`: دوال منفصلة لتجنب خطأ `lower(bytea)` في PostgreSQL).
    3. تأهيل المدرس الشامل والذري (`OnboardTeacherRequest`) لإنشاء حساب المستخدم (`UserRole.TEACHER`) ومساحته (`TeacherProfile`) ذرياً وتدقيق `TEACHER_ACCOUNT_ONBOARDED`.
    4. تفعيل وإيقاف مساحات الأساتذة مع إلزامية تعليل سبب الإيقاف في سجل التدقيق (`TEACHER_SPACE_SUSPENDED`)، وتزامن إيقاف حساب المستخدم وإلغاء جلساته النشطة وتوكنات التحديث فورياً لمنع الوصول غير المصرح.
    5. حظر الحذف النهائي لمساحات الأساتذة نهائياً تنفيذاً لـ BR-13 لحماية تسجيلات وسجلات الطلاب مع إرجاع `400 ADM-001`.
  - `ADM-004` (أدوات دعم الطلاب وعمليات المساعدة المقيدة — `D-046`، ص 10، 20):
    1. تقييد أدوات الدعم بنطاق الصلاحيات المشترك `@SupportOrSuperAdmin` تحت `/api/v1/support/students`.
    2. استعلام وبحث الطلاب مع تقنيع أرقام الهواتف PII واشتراط سبب إداري إلزامي لا يقل عن 5 أحرف في كافة العمليات لمنع التطفل.
    3. حظر استهداف أي حساب من غير فئة الطلاب (`403 SUP-001 SUPPORT_TARGET_NOT_STUDENT`).
    4. فك القفل المؤقت الناتج عن محاولات تسجيل الدخول الفاشلة (`POST .../unlock`) وتصفير عداد المحاولات الفاشلة مع تدقيق إلزامي `SUPPORT_STUDENT_UNLOCKED`.
    5. فحص تفاصيل جلسة الطالب وأجهزته وحالة قفله (`GET .../session`) ونموذج عرض مقنع `SupportStudentSessionView` دون تسريب أي أسرار أو UUID الجلسة أو التوكنات، مع تدقيق الاستعراض.
    6. التحقق من حظر فريق الدعم من الوصول للأسرار أو تعديل الكورسات أو الامتحانات عبر اختبارات سلبية شاملة `SupportScopeIntegrationTest`.
- **Phase 12_ADMIN_SUPPORT Status:** **5 / 5 MVP BACKEND TASKS COMPLETED (ADM-001, ADM-002, ADM-003, ADM-004, ADM-005) — 100% PHASE 12 MVP COMPLETE**.
- **Next Task IDs:** البدء في المرحلة 13 (`13_FRONTEND`): `FE-001` (إنشاء تطبيق React / Vite / TypeScript / Tailwind CSS مع دعم RTL والخطوط العربية وأدوات التوجيه وإدارة الحالة).
- **Next exact action:** Read `TalebSaidi_Antigravity_Prompt_v2_Kit/13_FRONTEND/FE-001__EXECUTE.md`.

## Work Performed Up to This Checkpoint
| Epic | Completed Tasks | Key Deliverables | Test Evidence |
|---|---|---|---|
| **01_PRODUCT_DISCOVERY** | PRD-001 .. PRD-008 | Requirements, Personas, Scope freeze, Decisions log | [PRODUCT_DISCOVERY_DECISIONS.md](../PRODUCT_DISCOVERY_DECISIONS.md), [DECISION_LOG.md](../DECISION_LOG.md) |
| **02_FOUNDATION_ARCHITECTURE** | ARC-001 .. ARC-011 | Modular Monolith layout, Common layer, Redis configuration, ArchUnit rules, CI workflow | 5 ArchUnit tests, ApiConventionsTest, RedisConfigTest, ci.yml |
| **03_DATABASE** | DB-001 .. DB-012 | 30 tables, Flyway V001..V015, UUIDv7, Concurrency tests, PG18 audit, Backup/Restore test | 48 database tests across 8 test suites (PG18 + Backup/Restore updated to V015) |
| **04_IDENTITY_SECURITY** | ID-001 .. ID-014 | User, PhoneNormalizer, OtpChallenge, SmsProvider, StudentRegistration, PasswordHash, Auth, JWT, RefreshRotation, DeviceManagement (D-021), RBAC, RateLimiting & OTP Abuse Controls, PasswordRecovery + Notification Event, Comprehensive Security Audit & Hardening | 127 identity/security tests passing + [SECURITY_AUDIT_PHASE04.md](../SECURITY_AUDIT_PHASE04.md) |
| **05_TEACHER_SPACE** | TEN-001 .. TEN-007 | TeacherProfile, TeacherStaff + race test, 7-key StaffPermission catalog & bundles, TeacherScope (`@scope`) + Cross-Tenant Matrix, Teacher team admin + `audit` module (`audit_log`), Quotas (`V007` + `TeacherQuotaGuard`), Bounded `SUPPORT` scope | 103/103 CrossTenantMatrix endpoints + 86 teacherspace tests passing |
| **06_CATALOG_CONTENT** | CAT-001 .. CAT-007 | Course, CourseSection (`V008`), Lesson & LessonAttachment (`V011`, `VideoAssetCatalogGateway`, media READY gate, soft delete), LearningPath (`V009`), Public Catalog search/filter, Strict `ContentPublishingStateMachine`, Fail-Closed Anti-Tampering Content Access (`CAT-007`) | 45 StateMachine unit tests + 16 Lesson domain tests + 3 E2E Lesson/Workflow suites + 18/18 StudentContentAccessApiIntegrationTest |
| **07_MEDIA_VIDEO** | MED-001 .. MED-008 (MVP Complete) | Bunny Stream PoC (`D-027`), `VideoProvider` SPI, Direct Upload (`MED-003`), Webhooks (`MED-004`), Signed Playback (`MED-005`), Progress Heartbeat & Resume (`MED-006`), Dynamic Signed Watermark (`MED-007`), Protected PDF Temporary Signed URLs (`MED-008`) | `MediaVideoPhaseSevenIntegrationTest` (9/9), `LessonProgressHeartbeatTest` (5/5), `VideoWatermarkServiceTest` (4/4), `AttachmentMagicValidatorTest` (5/5), `SignedAttachmentServiceTest` (3/3), `SignedPlaybackAuthorizationApiIntegrationTest` (11/11) |
| **08_ENROLLMENT_LEARNING** | ENR-001 .. ENR-005, LRN-001, LRN-004 (Backend Complete) | Enrollment & `EnrollmentAccessPolicy` (`V012`), Activation Code Batches (`ENR-002`), Atomic Single-Use Code Redemption (`ENR-003`), Printable Encrypted Burn-After-Export CSV/PDF (`ENR-004`), Student Subscription Management + Scoped Search + Revocation + Audit + Notifications (`ENR-005`, `V013`), Lesson Progress (`LRN-001`), Post-Revocation Access Enforcement & Cache/Session Invalidation (`LRN-004`) | `ActiveMediaSessionRevocationTest` (4/4), `PostRevocationAccessEnforcementIntegrationTest` (3/3), `ActivationCodeExportApiIntegrationTest` (3/3), `TeacherEnrollmentManagementApiIntegrationTest` (3/3) |
| **09_ASSESSMENT_EXAMS** | ASM-001 .. ASM-010, ASM-012 .. ASM-014 (Backend Complete) | Question Bank (`ASM-001..002`, `V014`), Homework & Exam Config (`ASM-003..004`), Assembly, Snapshot Freeze & PR-Review (`ASM-005..007`), Idempotent Start & UTC Deadline (`ASM-008..009`, `V015`), Conditional JSONB Autosave & Out-of-Order Protection (`ASM-010`), Atomic Idempotent Submit & ShedLock/SKIP LOCKED Auto-Submit (`ASM-012`), Pure Auto-Grading Engine (`ASM-013`), Result & Explanation Policies + Release Endpoint (`ASM-014`, `D-040`) | `AutoGradingAndResultDisclosureDomainTest` (30/30), `AutoGradingAndResultDisclosureIntegrationTest` (5/5), `ExamAutosaveAndSubmitIntegrationTest` (4/4), `ExamAttemptStartAndDeadlineIntegrationTest` (5/5) |
| **10_GRADING_RESULTS** | GRD-001 .. GRD-006 (100% Complete) | Decoupled `grading` module (`JdbcManualGradingRepository`, `ScoreCalculationPolicy`, `ManualGradingService`, `TeacherManualGradingController`, `TeacherGradingReportsController`), Manual Grading Queue (`GRD-001`), Essay Grading + Feedback + Idempotency (`GRD-002`), Final Score Aggregation (`GRD-003`, `D-041`), Audited Score Adjustment with mandatory reason (`GRD-004`, `BR-12`), Student Result & Notification Delivery (`GRD-005`), Basic Teacher Reports (`GRD-006`, `REPORTS_VIEW`, `D-042`) | `ScoreCalculationPolicyTest` (13/13), `ManualGradingAndFinalScoreIntegrationTest` (4/4), `GradingAdjustmentAndReportsIntegrationTest` (7/7), `CrossTenantMatrixIntegrationTest` (99/99), `ArchitectureRulesTest` (5/5) — 129/129 PASS |
| **11_REVIEW_NOTIFICATIONS_AUDIT** | REV-001 .. REV-004, AUD-001, AUD-002 (6 tasks completed) | Content Review State Machine & Moderator Publishing Ban (BR-02), Teacher Review Inbox & Pending Counter (REV-002), Append-Only Review Audit Trail & Mandatory Rejection Reason (REV-003), Append-Only DB Trigger (AUD-001), Secret & PII Auto-Redaction, Scoped Admin Audit Queries, In-App Notification Domain (REV-004), Sensitive Event Auditing & Correlation ID Propagation (AUD-002) | `ContentReviewWorkflowIntegrationTest` (3/3), `AuditAndNotificationIntegrationTest` (10/10), `SensitiveWorkflowsAuditIntegrationTest` (7/7), `CrossTenantMatrixIntegrationTest` (103/103), `ArchitectureRulesTest` (5/5) |
| **12_ADMIN_SUPPORT** | ADM-001, ADM-004 (2 tasks completed) | Teacher Account & Space Management by Super Admin (ADM-001, onboarding, suspend with session/token purge, no hard delete BR-13), Student Support Operations (ADM-004, unlock lockout, inspect session/devices without secret leakage, mandatory audited reason, PII phone masking) | `AdminAndSupportIntegrationTest` (10/10), `SupportScopeIntegrationTest` (26/26), `CrossTenantMatrixIntegrationTest` (102/102), `ArchitectureRulesTest` (5/5) |

## Exact Resume Instruction (Final Frontend Wave 6 Launchpad — Admin, Support & PWA Polish)
Read `docs/project-control/PROJECT_STATE.md`, `docs/project-control/TASK_LEDGER.csv`, and this `HANDOFF.md`. Verify Git HEAD/status, then execute **Wave 6 (`FE-010` + `FE-012`)** (closes 100% of Phase 13 Frontend!):
1. Surgically copy-and-adapt from `D:\elsaidi_ya_3am\Complete Taleb Saidi LMS Frontend` (READ-ONLY):
   - `src/pages/admin/AdminPages.tsx` -> «ديوان الإدارة» (5 screens):
     - `/admin/dashboard` -> `AdminHealthPage` (`GET /api/v1/admin/health/dashboard`)
     - `/admin/teachers` -> `AdminTeachersPage` (`GET /api/v1/admin/teachers`, `POST .../onboard`, `PUT .../{id}/quotas`, `PATCH .../suspend` & `activate`, strictly NO delete per `BR-13`)
     - `/admin/settings` -> `AdminSettingsPage` (`GET/PUT /api/v1/admin/settings` & `/lookups`)
     - `/admin/audit-log` -> `AdminAuditLogPage` (`GET /api/v1/admin/audit-logs` with `correlationId` / `action` / `entityType` filters & read-only detail drawer)
     - `/admin/security-controls` -> `AdminSecurityControlsPage` (wired to our **live Wave 0** `GET /api/v1/admin/security/otp-controls` & `PUT .../circuit-breaker` toggle with mandatory audit reason!)
   - `src/pages/support/SupportPages.tsx` -> «باب العون» (2–3 screens):
     - `/support/students` & `/support/students/:studentId` -> `SupportStudentsPage` & `SupportStudentDetailPage` (`GET /api/v1/support/students/search?q=&reason=`, `GET .../students/{id}`, `GET .../session`, `POST .../unlock`, `POST .../devices/reset`, `POST .../otp/resend` — all with mandatory operational reason `>= 5` chars & masked PII!)
     - `/support/diagnostics` -> `SupportDiagnosticsPage` (read-only session/diagnostics lookup without leaking secret codes)
2. Finalize `FE-012` (PWA & Weak-Connection Experience): verify `public/manifest.webmanifest` + `public/sw.js` registration in `src/main.tsx` (strictly static shell only — NEVER caching `/api/**` or signed video/PDF URLs!) + mobile installability prompt / offline status polish.
3. Verify `npm run typecheck`, `npm test`, and `npm run build` (`0` errors, 100% green). Do not repeat any Task marked DONE.
