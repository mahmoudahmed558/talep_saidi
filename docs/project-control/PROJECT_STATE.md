# PROJECT STATE — Taleb Saidi (منصة طالب صعيدي)

- **Last updated:** 2026-11-22 14:46 Cairo Time
- **Workspace path:** `D:\elsaidi_ya_3am`
- **Application repository:** `D:\elsaidi_ya_3am\TalebSaidi`
- **Branch / HEAD:** `main`
- **Git status:** Phase 07 Media MVP complete (8/9 DONE) & Phase 08 Backend 100% complete (ENR-001..ENR-005, LRN-001, LRN-004: 7/9 DONE), 568 tests green (13 Flyway migrations V001..V013, 71/71 CrossTenantMatrix, 5/5 ArchUnit), ready for commit
- **Current phase / Sprint:** Phase 08_ENROLLMENT_LEARNING Backend Complete (7 / 9 DONE; remaining LRN-002 needs FE-001, LRN-003 needs ASM-001) -> Advancing to Phase 09_ASSESSMENT_EXAMS
- **Overall canonical task count:** 162 tasks (from `MASTER_BACKLOG.csv`)
- **DONE:** 74 (PRD-001..PRD-008, ARC-001..ARC-011, DB-001..DB-012, ID-001..ID-014, TEN-001..TEN-007, CAT-001..CAT-007, MED-001..MED-008, ENR-001..ENR-005, LRN-001, LRN-004)
- **IN_PROGRESS:** 0
- **READY:** 2 (ASM-001 Question domain model, ASM-002 Question Bank CRUD)
- **BLOCKED:** 0
- **NOT_STARTED:** 86
- **MVP gate:** IN PROGRESS (74 of 118 MVP tasks completed)
- **M2 gate:** NOT STARTED
- **M3 gate:** NOT STARTED

## Current Task Status
- **Last Completed Task:**
  - `LRN-004` (تطبيق منع مشاركة الوصول بعد إلغاء الاشتراك — `D-034`):
    - فحص حي للاشتراك وقطع زمني للـ `revocation` عند إصدار وتشغيل روابط الفيديو وعند تحميل روابط المرفقات PDF حتى الصادرة منها قبل السحب (`downloadAttachment` يحظرها فوراً بـ `403 BIZ-004`).
    - تقييد عمر روابط الفيديو (`VideoPlaybackService` / `CreatePlaybackCommand.hardMaxExpiresAt`) وتذاكر المرفقات (`SignedAttachmentService`) بتاريخ انتهاء الاشتراك `enrollment.expiresAt` لمنع إصدار روابط طويلة تتجاوز صلاحية الاشتراك.
    - بناء `ActiveMediaSessionRegistry` (Redis + fallback محلي) لحذف مفاتيح الكاش (`media:sessions:*`, `enrollment:access:*`) وتسجيل علامة القطع `media:revoked:*`، وربطه عبر المستمع المفصول `EnrollmentRevocationMediaListener` بـ `VideoProvider.revokeViewerSessions` (إلغاء فوري للتوكنات في `MockVideoProvider` مع توثيق شفاف لمحدودية Bunny Stateless Edge Tokens وفق `D-027`).
- **Next Ready Tasks:** `ASM-001` (تصميم Question domain model)، `ASM-002` (تنفيذ Question Bank CRUD) لبدء Phase 09 (Assessment & Exams).

## Completed Tasks Summary (74 Tasks)
| Epic | Task IDs | Scope | Status | Verification Evidence |
|---|---|---|---|---|
| **01_PRODUCT_DISCOVERY** | PRD-001 .. PRD-008 (8 tasks) | Product, Personas, Scope freeze, BRs, NFRs | **DONE** | [PRODUCT_DISCOVERY_DECISIONS.md](../PRODUCT_DISCOVERY_DECISIONS.md), [DECISION_LOG.md](../DECISION_LOG.md) |
| **02_FOUNDATION_ARCHITECTURE** | ARC-001 .. ARC-011 (11 tasks) | Toolchain, Modular layout, Common, Redis, API, ArchUnit, CI | **DONE** | `ArchitectureRulesTest` (5/5), `ApiConventionsTest`, `RedisConfigTest`, `.github/workflows/ci.yml` |
| **03_DATABASE** | DB-001 .. DB-012 (12 tasks) | Data dictionary, UUIDv7, Flyway, V001..V013, Concurrency, PG18 audit, Backup/Restore | **DONE** | 13 Flyway migrations (`V001..V013`), 9 EXPLAIN ANALYZE plans, DB test suites (PG18 + Backup/Restore) |
| **04_IDENTITY_SECURITY** | ID-001 .. ID-014 (14 tasks) | User aggregate, PhoneNormalizer, OtpChallenge, SmsProvider, StudentRegistration, PasswordHashService, Authentication, JWT, RefreshRotation, DeviceManagement (D-021), RBAC, RateLimiting & OTP Abuse Controls, PasswordRecovery, Security Audit & Hardening | **DONE** | 127 identity/architecture tests passing + [SECURITY_AUDIT_PHASE04.md](../SECURITY_AUDIT_PHASE04.md) |
| **05_TEACHER_SPACE** | TEN-001 .. TEN-007 (7 tasks) | TeacherProfile, TeacherStaff + race test, 7-key StaffPermission catalog & bundles, TeacherScope (`@scope`) + Cross-Tenant Matrix, Teacher team admin + Audit log writer (`audit`), Quotas (`V007` + `TeacherQuotaGuard`), Bounded `SUPPORT` scope | **DONE** | 86 teacherspace tests passing + `CrossTenantMatrixIntegrationTest` expanded (71/71 endpoints) |
| **06_CATALOG_CONTENT** | CAT-001 .. CAT-007 (7 tasks) | Course, CourseSection + `V008`, Lesson & LessonAttachment + `V011` + `VideoAssetCatalogGateway`, LearningPath + `V009`, Public Catalog search/filter, Strict `ContentPublishingStateMachine`, Fail-Closed BR-01 Anti-Tampering (`CAT-007`) | **DONE** | `ContentPublishingStateMachineTest` (45 tests), `LessonDomainTest` (16 tests), `CatalogLessonAndWorkflowApiIntegrationTest` (3 E2E suites), `StudentContentAccessApiIntegrationTest` (18/18 PASS) |
| **07_MEDIA_VIDEO** | MED-001 .. MED-008 (8 tasks — MVP Complete) | Bunny Stream PoC (`D-027`), `VideoProvider` SPI, Direct Upload (`MED-003`), Webhooks (`MED-004`), Signed Playback (`MED-005`), Progress Heartbeat & Resume (`MED-006`), Dynamic Signed Watermark (`MED-007`), Protected PDF Temporary Signed URLs (`MED-008`) | **DONE** | `MediaVideoPhaseSevenIntegrationTest` (9/9), `LessonProgressHeartbeatTest` (5/5), `VideoWatermarkServiceTest` (4/4), `AttachmentMagicValidatorTest` (5/5), `SignedAttachmentServiceTest` (3/3), `SignedPlaybackAuthorizationApiIntegrationTest` (11/11) |
| **08_ENROLLMENT_LEARNING** | ENR-001 .. ENR-005, LRN-001, LRN-004 (7 tasks — Backend Complete) | Enrollment & `EnrollmentAccessPolicy` (`V012`), Activation Code Batches (`ENR-002`), Atomic Single-Use Code Redemption (`ENR-003`), Printable Encrypted Burn-After-Export CSV/PDF (`ENR-004`), Student Subscription Management + Scoped Search + Revocation + Audit + Notifications (`ENR-005`, `V013`), Lesson Progress (`LRN-001`), Post-Revocation Access Enforcement & Cache/Session Invalidation (`LRN-004`) | **DONE** | `ActiveMediaSessionRevocationTest` (4/4), `PostRevocationAccessEnforcementIntegrationTest` (3/3), `ActivationCodeExportApiIntegrationTest` (3/3), `TeacherEnrollmentManagementApiIntegrationTest` (3/3), `CrossTenantMatrixIntegrationTest` (71/71), 568 total tests PASS |

## Test and Environment Health
| Component | Observed Version / Status | Evidence | Limitation |
|---|---|---|---|
| **Java JDK** | OpenJDK 25.0.4.1 (target release 21) | `mvnw test -o` compiles and runs cleanly | None |
| **Spring Boot** | 4.1.2 (Spring Framework 7.0.10) | Spring context bootstrap tested (`TalebSaidiApplicationTests`) | None |
| **PostgreSQL** | 18.6 (Local cluster & Docker image) | Tests run against native PG18.6 | None |
| **Redis** | 7.x (Lettuce connection pooling configured) | `RedisConfigTest` + Redis restart/outage fallback + `ActiveMediaSessionRegistry` passing | Standalone local / docker |
| **Flyway** | 10.x (Migrations V001..V013) | Applied cleanly on empty PG18.6 DB (`Postgres18CompatibilityTest` & `BackupAndRestoreIntegrationTest`) | None |
| **Test Suite** | 568 total project tests green (0 failures, 0 errors, 0 skipped; 71/71 CrossTenantMatrix, 5/5 ArchUnit, all Phase 07 & Phase 08 backend suites PASS) | `mvnw test -o` | None |

## Next 1–3 READY Tasks
1. **ASM-001** (09_ASSESSMENT_EXAMS): تصميم Question domain model (MCQ / True-False / Essay / Image support / validation).
2. **ASM-002** (09_ASSESSMENT_EXAMS): تنفيذ Question Bank CRUD معزول بمساحة المدرس مع صلاحية `QUESTION_WRITE`.
3. **ASM-003** (09_ASSESSMENT_EXAMS): إنشاء Homework linked to Lesson.
