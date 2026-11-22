# PROJECT STATE — Taleb Saidi (منصة طالب صعيدي)

- **Last updated:** 2026-11-22 13:50 Cairo Time
- **Workspace path:** `D:\elsaidi_ya_3am`
- **Application repository:** `D:\elsaidi_ya_3am\TalebSaidi`
- **Branch / HEAD:** `main`
- **Git status:** Phase 07 Media MVP complete (8/9 DONE) & Phase 08 Enrollment/Learning (ENR-001..ENR-005 + LRN-001: 6/9 DONE), 561 tests green (13 Flyway migrations V001..V013, 71/71 CrossTenantMatrix, 5/5 ArchUnit), ready for commit
- **Current phase / Sprint:** Phase 08_ENROLLMENT_LEARNING (6 / 9 DONE: ENR-001..ENR-005, LRN-001) & ready for LRN-004 + Phase 09_ASSESSMENT_EXAMS
- **Overall canonical task count:** 162 tasks (from `MASTER_BACKLOG.csv`)
- **DONE:** 73 (PRD-001..PRD-008, ARC-001..ARC-011, DB-001..DB-012, ID-001..ID-014, TEN-001..TEN-007, CAT-001..CAT-007, MED-001..MED-008, ENR-001..ENR-005, LRN-001)
- **IN_PROGRESS:** 0
- **READY:** 2 (LRN-004 Prevent access sharing after enrollment revocation, ASM-001 Question domain model)
- **BLOCKED:** 0
- **NOT_STARTED:** 87
- **MVP gate:** IN PROGRESS (73 of 118 MVP tasks completed)
- **M2 gate:** NOT STARTED
- **M3 gate:** NOT STARTED

## Current Task Status
- **Last Completed Tasks:**
  - `ENR-004` (تصدير الأكواد للطباعة CSV/PDF — `D-033`): بناء مخزن الملفات المؤقتة المشفرة `EncryptedFileSystemExportStore` بتشفير `AES-256-GCM` وربط `AAD = batchId:teacherId` مع سياسة الحرق الفوري بعد التصدير (`burn-after-export`) وانتهاء صلاحية 15 دقيقة؛ ومولّد الطباعة الخالي من الاعتماديات `ActivationCodeSheetRenderer` (CSV بترميز UTF-8 BOM وحماية حقن الصيغ `CWE-1236` + PDF 1.4 بشبكة كروت A4 قابلة للقص 12 كارت/صفحة)؛ مع نقاط `POST /api/v1/teacher/activation-batches/{batchId}/export` و`POST .../export` للمدرس المالك فقط (`@TeacherOnly`) وحظر إعادة التصدير بـ `410 GONE ENR-001` وتسجيل تدقيق `ACTIVATION_BATCH_EXPORTED` دون تسريب أي أكواد.
  - `ENR-005` (إدارة اشتراكات الطلاب — `D-033`, `V013`): إضافة الترحيل `V013__enrollment_management_and_revocation.sql` لتوسيع حالات الاشتراك لتشمل `REVOKED` وأعمدة التتبع الإداري؛ وبناء البحث المعزول بمساحة المدرس `GET /api/v1/teacher/enrollments` (بالاسم العربي/الإنجليزي، الهاتف المصري المقنّع، الكورس، والحالة)؛ وإلزام السبب الإداري (`3–500` حرف) على جميع عمليات المنح اليدوي/إعادة المنح، التعليق، إعادة التفعيل، السحب `revoke`، وتعديل الصلاحية؛ ومنع الوصول الفوري (`403 BIZ-004`) وحظر التحايل بأكواد جديدة بعد `revoke`؛ مع تسجيل `audit_log` ونشر `EnrollmentStatusChangedEvent` لكتابة إشعارات عربية للطالب في جدول `notifications`.
- **Next Ready Tasks:** `LRN-004` (تطبيق منع مشاركة الوصول بعد إلغاء الاشتراك ومزامنة إغلاق الوصول الحي)، `ASM-001` (تصميم Question domain model لبدء Phase 09 Assessment & Exams).

## Completed Tasks Summary (73 Tasks)
| Epic | Task IDs | Scope | Status | Verification Evidence |
|---|---|---|---|---|
| **01_PRODUCT_DISCOVERY** | PRD-001 .. PRD-008 (8 tasks) | Product, Personas, Scope freeze, BRs, NFRs | **DONE** | [PRODUCT_DISCOVERY_DECISIONS.md](../PRODUCT_DISCOVERY_DECISIONS.md), [DECISION_LOG.md](../DECISION_LOG.md) |
| **02_FOUNDATION_ARCHITECTURE** | ARC-001 .. ARC-011 (11 tasks) | Toolchain, Modular layout, Common, Redis, API, ArchUnit, CI | **DONE** | `ArchitectureRulesTest` (5/5), `ApiConventionsTest`, `RedisConfigTest`, `.github/workflows/ci.yml` |
| **03_DATABASE** | DB-001 .. DB-012 (12 tasks) | Data dictionary, UUIDv7, Flyway, V001..V013, Concurrency, PG18 audit, Backup/Restore | **DONE** | 13 Flyway migrations (`V001..V013`), 9 EXPLAIN ANALYZE plans, DB test suites (PG18 + Backup/Restore) |
| **04_IDENTITY_SECURITY** | ID-001 .. ID-014 (14 tasks) | User aggregate, PhoneNormalizer, OtpChallenge, SmsProvider, StudentRegistration, PasswordHashService, Authentication, JWT, RefreshRotation, DeviceManagement (D-021), RBAC, RateLimiting & OTP Abuse Controls, PasswordRecovery, Security Audit & Hardening | **DONE** | 127 identity/architecture tests passing + [SECURITY_AUDIT_PHASE04.md](../SECURITY_AUDIT_PHASE04.md) |
| **05_TEACHER_SPACE** | TEN-001 .. TEN-007 (7 tasks) | TeacherProfile, TeacherStaff + race test, 7-key StaffPermission catalog & bundles, TeacherScope (`@scope`) + Cross-Tenant Matrix, Teacher team admin + Audit log writer (`audit`), Quotas (`V007` + `TeacherQuotaGuard`), Bounded `SUPPORT` scope | **DONE** | 86 teacherspace tests passing + `CrossTenantMatrixIntegrationTest` expanded (71/71 endpoints) |
| **06_CATALOG_CONTENT** | CAT-001 .. CAT-007 (7 tasks) | Course, CourseSection + `V008`, Lesson & LessonAttachment + `V011` + `VideoAssetCatalogGateway`, LearningPath + `V009`, Public Catalog search/filter, Strict `ContentPublishingStateMachine`, Fail-Closed BR-01 Anti-Tampering (`CAT-007`) | **DONE** | `ContentPublishingStateMachineTest` (45 tests), `LessonDomainTest` (16 tests), `CatalogLessonAndWorkflowApiIntegrationTest` (3 E2E suites), `StudentContentAccessApiIntegrationTest` (18/18 PASS) |
| **07_MEDIA_VIDEO** | MED-001 .. MED-008 (8 tasks — MVP Complete) | Bunny Stream PoC (`D-027`), `VideoProvider` SPI, Direct Upload (`MED-003`), Webhooks (`MED-004`), Signed Playback (`MED-005`), Progress Heartbeat & Resume (`MED-006`), Dynamic Signed Watermark (`MED-007`), Protected PDF Temporary Signed URLs (`MED-008`) | **DONE** | `MediaVideoPhaseSevenIntegrationTest` (9/9), `LessonProgressHeartbeatTest` (5/5), `VideoWatermarkServiceTest` (4/4), `AttachmentMagicValidatorTest` (5/5), `SignedAttachmentServiceTest` (3/3), `SignedPlaybackAuthorizationApiIntegrationTest` (11/11) |
| **08_ENROLLMENT_LEARNING** | ENR-001 .. ENR-005, LRN-001 (6 tasks) | Enrollment & `EnrollmentAccessPolicy` (`V012`), Activation Code Batches (`ENR-002`), Atomic Single-Use Code Redemption (`ENR-003`), Printable Encrypted Burn-After-Export CSV/PDF (`ENR-004`), Student Subscription Lifecycle Management + Scoped Search + Revocation + Audit + Notifications (`ENR-005`, `V013`), Lesson Progress (`LRN-001`) | **DONE** | `ActivationCodeExportApiIntegrationTest` (3/3), `ActivationCodeSheetRendererTest` (3/3), `EncryptedFileSystemExportStoreTest` (3/3), `TeacherEnrollmentManagementApiIntegrationTest` (3/3), `ActivationCodeRedemptionConcurrencyIntegrationTest` (2/2), `CrossTenantMatrixIntegrationTest` (71/71), 561 total tests PASS |

## Test and Environment Health
| Component | Observed Version / Status | Evidence | Limitation |
|---|---|---|---|
| **Java JDK** | OpenJDK 25.0.4.1 (target release 21) | `mvnw test -o` compiles and runs cleanly | None |
| **Spring Boot** | 4.1.2 (Spring Framework 7.0.10) | Spring context bootstrap tested (`TalebSaidiApplicationTests`) | None |
| **PostgreSQL** | 18.6 (Local cluster & Docker image) | Tests run against native PG18.6 | None |
| **Redis** | 7.x (Lettuce connection pooling configured) | `RedisConfigTest` + Redis restart/outage fallback + RateLimitStore passing | Standalone local / docker |
| **Flyway** | 10.x (Migrations V001..V013) | Applied cleanly on empty PG18.6 DB (`Postgres18CompatibilityTest` & `BackupAndRestoreIntegrationTest`) | None |
| **Test Suite** | 561 total project tests green (0 failures, 0 errors, 0 skipped; 71/71 CrossTenantMatrix, 5/5 ArchUnit, all Phase 07 & Phase 08 suites PASS) | `mvnw test -o` | None |

## Next 1–3 READY Tasks
1. **LRN-004** (08_ENROLLMENT_LEARNING): تطبيق منع مشاركة الوصول بعد إلغاء الاشتراك ومزامنة إغلاق الوصول الحي (يُغلق كل مهام Backend في Phase 08).
2. **ASM-001 + ASM-002** (09_ASSESSMENT_EXAMS): تصميم Question domain model وتنفيذ Question Bank CRUD لبدء محرك الواجبات والامتحانات.
