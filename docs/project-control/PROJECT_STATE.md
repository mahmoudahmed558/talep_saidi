# PROJECT STATE — Taleb Saidi (منصة طالب صعيدي)

- **Last updated:** 2026-11-22 18:28 Cairo Time
- **Workspace path:** `D:\elsaidi_ya_3am`
- **Application repository:** `D:\elsaidi_ya_3am\TalebSaidi`
- **Branch / HEAD:** `main`
- **Git status:** Phase 07 Media MVP complete (8/9 DONE), Phase 08 Backend 100% complete (7/9 DONE), Phase 09 Assessment progressing (ASM-001..ASM-009 DONE: 9/14), 618 tests green (15 Flyway migrations V001..V015, 90/90 CrossTenantMatrix, 5/5 ArchUnit), ready for commit
- **Current phase / Sprint:** Phase 09_ASSESSMENT_EXAMS (9 / 14 DONE: ASM-001..ASM-009)
- **Overall canonical task count:** 162 tasks (from `MASTER_BACKLOG.csv`)
- **DONE:** 83 (PRD-001..PRD-008, ARC-001..ARC-011, DB-001..DB-012, ID-001..ID-014, TEN-001..TEN-007, CAT-001..CAT-007, MED-001..MED-008, ENR-001..ENR-005, LRN-001, LRN-004, ASM-001..ASM-009)
- **IN_PROGRESS:** 0
- **READY:** 2 (ASM-010 Autosave answers & heartbeat, ASM-012 Attempt submission & duplicate-submit guard)
- **BLOCKED:** 0
- **NOT_STARTED:** 77
- **MVP gate:** IN PROGRESS (83 of 118 MVP tasks completed)
- **M2 gate:** NOT STARTED
- **M3 gate:** NOT STARTED

## Current Task Status
- **Last Completed Tasks:**
  - `ASM-008` (بدء المحاولة Idempotently — `D-038`, `V015`, `BR-08`, `DB-010`): بناء كيان `ExamAttempt` و`ExamAttemptRepository` و`ExamAttemptService` مع هجرة `V015__exam_attempts_idempotency_and_timing.sql` (`idempotency_key` + فهرس فريد جزئي `ux_attempt_idempotency_key`) ومعالجة تزامن `REQUIRES_NEW` تضمن إنشاء صف واحد حصراً تحت سباق 12 خيطاً متوازياً سواء بمفتاح `Idempotency-Key` مشترك أو نقر مزدوج بلا مفتاح، مع رفض المفاتيح المتعارضة (`409 ASM-008`) وسقف المحاولات (`403 ASM-009`) وعزل IDOR بين الطلاب (`404 ASM-010`) وتجريد الإجابات الصحيحة.
  - `ASM-009` (حساب `deadline_at` server-side — `D-038`, `BR-06`, `DB-010`): حساب `deadline_at = min(started_at + duration, ends_at)` حصراً بتوقيت `Clock.systemUTC()` مقصوصاً لدقة الميكروثانية لمطابقة PostgreSQL مع تجاهل كامل لساعة وترويسات وحقول العميل، وتطبيق سياسة السماح الشبكي 5 ثوانٍ (`AppProperties.AssessmentProperties.deadlineGraceSeconds = 5`) مع اختبارات دقيقة للحدود (`deadlineAt`, `+3s`, `+5s`, `+6s`).
- **Next Ready Tasks:** `ASM-010` (تنفيذ autosave للإجابات بـ JSONB المشروط وتحديث `last_seen_at` ومهلة الانقطاع 60 ثانية)، `ASM-012` (تسليم المحاولة ومنع التكرار والتسليم الآلي للـ timeout).

## Completed Tasks Summary (83 Tasks)
| Epic | Task IDs | Scope | Status | Verification Evidence |
|---|---|---|---|---|
| **01_PRODUCT_DISCOVERY** | PRD-001 .. PRD-008 (8 tasks) | Product, Personas, Scope freeze, BRs, NFRs | **DONE** | [PRODUCT_DISCOVERY_DECISIONS.md](../PRODUCT_DISCOVERY_DECISIONS.md), [DECISION_LOG.md](../DECISION_LOG.md) |
| **02_FOUNDATION_ARCHITECTURE** | ARC-001 .. ARC-011 (11 tasks) | Toolchain, Modular layout, Common, Redis, API, ArchUnit, CI | **DONE** | `ArchitectureRulesTest` (5/5), `ApiConventionsTest`, `RedisConfigTest`, `.github/workflows/ci.yml` |
| **03_DATABASE** | DB-001 .. DB-012 (12 tasks) | Data dictionary, UUIDv7, Flyway, V001..V015, Concurrency, PG18 audit, Backup/Restore | **DONE** | 15 Flyway migrations (`V001..V015`), 9 EXPLAIN ANALYZE plans, DB test suites (PG18 + Backup/Restore) |
| **04_IDENTITY_SECURITY** | ID-001 .. ID-014 (14 tasks) | User aggregate, PhoneNormalizer, OtpChallenge, SmsProvider, StudentRegistration, PasswordHashService, Authentication, JWT, RefreshRotation, DeviceManagement (D-021), RBAC, RateLimiting & OTP Abuse Controls, PasswordRecovery, Security Audit & Hardening | **DONE** | 127 identity/architecture tests passing + [SECURITY_AUDIT_PHASE04.md](../SECURITY_AUDIT_PHASE04.md) |
| **05_TEACHER_SPACE** | TEN-001 .. TEN-007 (7 tasks) | TeacherProfile, TeacherStaff + race test, 7-key StaffPermission catalog & bundles, TeacherScope (`@scope`) + Cross-Tenant Matrix, Teacher team admin + Audit log writer (`audit`), Quotas (`V007` + `TeacherQuotaGuard`), Bounded `SUPPORT` scope | **DONE** | 86 teacherspace tests passing + `CrossTenantMatrixIntegrationTest` expanded (90/90 endpoints) |
| **06_CATALOG_CONTENT** | CAT-001 .. CAT-007 (7 tasks) | Course, CourseSection + `V008`, Lesson & LessonAttachment + `V011` + `VideoAssetCatalogGateway`, LearningPath (`V009`), Public Catalog search/filter, Strict `ContentPublishingStateMachine`, Fail-Closed BR-01 Anti-Tampering (`CAT-007`) | **DONE** | `ContentPublishingStateMachineTest` (45 tests), `LessonDomainTest` (16 tests), `CatalogLessonAndWorkflowApiIntegrationTest` (3 E2E suites), `StudentContentAccessApiIntegrationTest` (18/18 PASS) |
| **07_MEDIA_VIDEO** | MED-001 .. MED-008 (8 tasks — MVP Complete) | Bunny Stream PoC (`D-027`), `VideoProvider` SPI, Direct Upload (`MED-003`), Webhooks (`MED-004`), Signed Playback (`MED-005`), Progress Heartbeat & Resume (`MED-006`), Dynamic Signed Watermark (`MED-007`), Protected PDF Temporary Signed URLs (`MED-008`) | **DONE** | `MediaVideoPhaseSevenIntegrationTest` (9/9), `LessonProgressHeartbeatTest` (5/5), `VideoWatermarkServiceTest` (4/4), `AttachmentMagicValidatorTest` (5/5), `SignedAttachmentServiceTest` (3/3), `SignedPlaybackAuthorizationApiIntegrationTest` (11/11) |
| **08_ENROLLMENT_LEARNING** | ENR-001 .. ENR-005, LRN-001, LRN-004 (7 tasks — Backend Complete) | Enrollment & `EnrollmentAccessPolicy` (`V012`), Activation Code Batches (`ENR-002`), Atomic Single-Use Code Redemption (`ENR-003`), Printable Encrypted Burn-After-Export CSV/PDF (`ENR-004`), Student Subscription Management + Scoped Search + Revocation + Audit + Notifications (`ENR-005`, `V013`), Lesson Progress (`LRN-001`), Post-Revocation Access Enforcement & Cache/Session Invalidation (`LRN-004`) | **DONE** | `ActiveMediaSessionRevocationTest` (4/4), `PostRevocationAccessEnforcementIntegrationTest` (3/3), `ActivationCodeExportApiIntegrationTest` (3/3), `TeacherEnrollmentManagementApiIntegrationTest` (3/3) |
| **09_ASSESSMENT_EXAMS** | ASM-001 .. ASM-009 (9 tasks) | Question Domain Model (`ASM-001`), Question Bank CRUD (`ASM-002`, `V014`), Homework Linked to Lesson (`ASM-003`), Scheduled Exam Configuration (`ASM-004`), Exam Question Assembly & Auto Marks (`ASM-005`), Exam Snapshot Freeze on Publish (`ASM-006`, `BR-07`), Exam PR-Review State Machine & Server-Side Windows (`ASM-007`, `BR-02`, `BR-06`), Idempotent Concurrent Attempt Start (`ASM-008`, `V015`, `BR-08`), Server-Side UTC Deadline & 5s Grace Policy (`ASM-009`) | **DONE** | `ExamAttemptTimingAndDomainTest` (6/6), `ExamAttemptStartAndDeadlineIntegrationTest` (5/5 incl. 12-thread race storms), `Postgres18CompatibilityTest` (V001..V015), `BackupAndRestoreIntegrationTest` (15 migrations), `CrossTenantMatrixIntegrationTest` (90/90), 618 total tests PASS |

## Test and Environment Health
| Component | Observed Version / Status | Evidence | Limitation |
|---|---|---|---|
| **Java JDK** | OpenJDK 25.0.4.1 (target release 21) | `mvnw test -o` compiles and runs cleanly | None |
| **Spring Boot** | 4.1.2 (Spring Framework 7.0.10) | Spring context bootstrap tested (`TalebSaidiApplicationTests`) | None |
| **PostgreSQL** | 18.6 (Local cluster & Docker image) | Tests run against native PG18.6 | None |
| **Redis** | 7.x (Lettuce connection pooling configured) | `RedisConfigTest` + Redis restart/outage fallback + `ActiveMediaSessionRegistry` passing | Standalone local / docker |
| **Flyway** | 10.x (Migrations V001..V015) | Applied cleanly on empty PG18.6 DB (`Postgres18CompatibilityTest` & `BackupAndRestoreIntegrationTest`) | None |
| **Test Suite** | 618 total project tests green (0 failures, 0 errors, 0 skipped; 90/90 CrossTenantMatrix, 5/5 ArchUnit, V001..V015 verified) | `mvnw test -o` | None |

## Next 1–3 READY Tasks
1. **ASM-010** (09_ASSESSMENT_EXAMS): تنفيذ autosave للإجابات بالدمج الذري لـ JSONB (`answers_draft || :patch::jsonb`) وشرط `deadline_at + 5s` وتحديث `last_seen_at` (D-014 / DB-010 Pattern 2).
2. **ASM-012** (09_ASSESSMENT_EXAMS): تسليم المحاولة ومنع التكرار وتوليد صفوف `attempt_answers` والتسليم التلقائي بالـ Scheduler (`SKIP LOCKED` + `ShedLock`, DB-010 Pattern 3).
3. **ASM-013 + ASM-014** (09_ASSESSMENT_EXAMS): محرك التصحيح الآلي للأسئلة الموضوعية (`MCQ_SINGLE`, `MCQ_MULTI`, `TRUE_FALSE`) وتوجيه المقالي لـ `PENDING_MANUAL`، وسياسات كشف الإجابات والنتائج (`IMMEDIATE` / `AFTER_CLOSE` / `MANUAL`).
