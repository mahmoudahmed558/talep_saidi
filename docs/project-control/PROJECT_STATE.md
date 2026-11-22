# PROJECT STATE — Taleb Saidi (منصة طالب صعيدي)

- **Last updated:** 2026-11-22 17:35 Cairo Time
- **Workspace path:** `D:\elsaidi_ya_3am`
- **Application repository:** `D:\elsaidi_ya_3am\TalebSaidi`
- **Branch / HEAD:** `main`
- **Git status:** Phase 07 Media MVP complete (8/9 DONE), Phase 08 Backend 100% complete (7/9 DONE), Phase 09 Assessment progressing (ASM-001..ASM-007 DONE: 7/13), 607 tests green (14 Flyway migrations V001..V014, 90/90 CrossTenantMatrix, 5/5 ArchUnit), ready for commit
- **Current phase / Sprint:** Phase 09_ASSESSMENT_EXAMS (7 / 13 DONE: ASM-001..ASM-007)
- **Overall canonical task count:** 162 tasks (from `MASTER_BACKLOG.csv`)
- **DONE:** 81 (PRD-001..PRD-008, ARC-001..ARC-011, DB-001..DB-012, ID-001..ID-014, TEN-001..TEN-007, CAT-001..CAT-007, MED-001..MED-008, ENR-001..ENR-005, LRN-001, LRN-004, ASM-001..ASM-007)
- **IN_PROGRESS:** 0
- **READY:** 2 (ASM-008 Start Attempt Idempotently, ASM-009 Calculate deadline_at server-side)
- **BLOCKED:** 0
- **NOT_STARTED:** 79
- **MVP gate:** IN PROGRESS (81 of 118 MVP tasks completed)
- **M2 gate:** NOT STARTED
- **M3 gate:** NOT STARTED

## Current Task Status
- **Last Completed Tasks:**
  - `ASM-005` (تنفيذ تجميع أسئلة الامتحان — `D-037`): بناء تجميع أسئلة الامتحان والواجب (`exam_questions` + `exam_question_options`) بنمط `Copy-on-Add Snapshot` مع فصل قيد المفتاح الخارجي عمداً؛ دعم الإضافة المفردة والـ Batch مع إعادة الحساب التلقائي لـ `total_marks` وإعادة الترتيب والحذف.
  - `ASM-006` (تجميد Exam Snapshot عند النشر — `D-037`, `BR-07`): منع أي تعديل على الأسئلة بعد النشر عبر طبقة التطبيق (`400 ASSESSMENT_STATE_INVALID`) وتريجرز PostgreSQL 18 الحقيقية (`trg_exam_questions_frozen` و`trg_exam_unfreeze_forbidden` برمز `23514`) والتأكد من عدم تأثر الامتحان بأي تعديل أو أرشفة في بنك الأسئلة.
  - `ASM-007` (تنفيذ Exam state machine والنوافذ — `D-037`, `BR-02`, `BR-06`): دورة المراجعة (`DRAFT/REJECTED` -> `SUBMIT` -> `PENDING_REVIEW` -> `APPROVE/PUBLISH` أو `REJECT`) مع حظر نشر المساعد (`403 MODERATOR_CANNOT_PUBLISH`) وتوثيق المراجعات في `content_reviews`؛ وفرض مواعيد النافذة الزمنية (`UPCOMING`, `OPEN`, `CLOSED`) وحساب الوقت من الخادم فقط مع منع دخول الطالب خارج النافذة (`403 ASSESSMENT_WINDOW_CLOSED`).
- **Next Ready Tasks:** `ASM-008` (بدء المحاولة Idempotently وحصرية المحاولة النشطة `BR-08` و`DB-010`)، `ASM-009` (حساب deadline_at server-side وفق `BR-06`).

## Completed Tasks Summary (81 Tasks)
| Epic | Task IDs | Scope | Status | Verification Evidence |
|---|---|---|---|---|
| **01_PRODUCT_DISCOVERY** | PRD-001 .. PRD-008 (8 tasks) | Product, Personas, Scope freeze, BRs, NFRs | **DONE** | [PRODUCT_DISCOVERY_DECISIONS.md](../PRODUCT_DISCOVERY_DECISIONS.md), [DECISION_LOG.md](../DECISION_LOG.md) |
| **02_FOUNDATION_ARCHITECTURE** | ARC-001 .. ARC-011 (11 tasks) | Toolchain, Modular layout, Common, Redis, API, ArchUnit, CI | **DONE** | `ArchitectureRulesTest` (5/5), `ApiConventionsTest`, `RedisConfigTest`, `.github/workflows/ci.yml` |
| **03_DATABASE** | DB-001 .. DB-012 (12 tasks) | Data dictionary, UUIDv7, Flyway, V001..V014, Concurrency, PG18 audit, Backup/Restore | **DONE** | 14 Flyway migrations (`V001..V014`), 9 EXPLAIN ANALYZE plans, DB test suites (PG18 + Backup/Restore) |
| **04_IDENTITY_SECURITY** | ID-001 .. ID-014 (14 tasks) | User aggregate, PhoneNormalizer, OtpChallenge, SmsProvider, StudentRegistration, PasswordHashService, Authentication, JWT, RefreshRotation, DeviceManagement (D-021), RBAC, RateLimiting & OTP Abuse Controls, PasswordRecovery, Security Audit & Hardening | **DONE** | 127 identity/architecture tests passing + [SECURITY_AUDIT_PHASE04.md](../SECURITY_AUDIT_PHASE04.md) |
| **05_TEACHER_SPACE** | TEN-001 .. TEN-007 (7 tasks) | TeacherProfile, TeacherStaff + race test, 7-key StaffPermission catalog & bundles, TeacherScope (`@scope`) + Cross-Tenant Matrix, Teacher team admin + Audit log writer (`audit`), Quotas (`V007` + `TeacherQuotaGuard`), Bounded `SUPPORT` scope | **DONE** | 86 teacherspace tests passing + `CrossTenantMatrixIntegrationTest` expanded (90/90 endpoints) |
| **06_CATALOG_CONTENT** | CAT-001 .. CAT-007 (7 tasks) | Course, CourseSection + `V008`, Lesson & LessonAttachment + `V011` + `VideoAssetCatalogGateway`, LearningPath (`V009`), Public Catalog search/filter, Strict `ContentPublishingStateMachine`, Fail-Closed BR-01 Anti-Tampering (`CAT-007`) | **DONE** | `ContentPublishingStateMachineTest` (45 tests), `LessonDomainTest` (16 tests), `CatalogLessonAndWorkflowApiIntegrationTest` (3 E2E suites), `StudentContentAccessApiIntegrationTest` (18/18 PASS) |
| **07_MEDIA_VIDEO** | MED-001 .. MED-008 (8 tasks — MVP Complete) | Bunny Stream PoC (`D-027`), `VideoProvider` SPI, Direct Upload (`MED-003`), Webhooks (`MED-004`), Signed Playback (`MED-005`), Progress Heartbeat & Resume (`MED-006`), Dynamic Signed Watermark (`MED-007`), Protected PDF Temporary Signed URLs (`MED-008`) | **DONE** | `MediaVideoPhaseSevenIntegrationTest` (9/9), `LessonProgressHeartbeatTest` (5/5), `VideoWatermarkServiceTest` (4/4), `AttachmentMagicValidatorTest` (5/5), `SignedAttachmentServiceTest` (3/3), `SignedPlaybackAuthorizationApiIntegrationTest` (11/11) |
| **08_ENROLLMENT_LEARNING** | ENR-001 .. ENR-005, LRN-001, LRN-004 (7 tasks — Backend Complete) | Enrollment & `EnrollmentAccessPolicy` (`V012`), Activation Code Batches (`ENR-002`), Atomic Single-Use Code Redemption (`ENR-003`), Printable Encrypted Burn-After-Export CSV/PDF (`ENR-004`), Student Subscription Management + Scoped Search + Revocation + Audit + Notifications (`ENR-005`, `V013`), Lesson Progress (`LRN-001`), Post-Revocation Access Enforcement & Cache/Session Invalidation (`LRN-004`) | **DONE** | `ActiveMediaSessionRevocationTest` (4/4), `PostRevocationAccessEnforcementIntegrationTest` (3/3), `ActivationCodeExportApiIntegrationTest` (3/3), `TeacherEnrollmentManagementApiIntegrationTest` (3/3) |
| **09_ASSESSMENT_EXAMS** | ASM-001 .. ASM-007 (7 tasks) | Question Domain Model (`ASM-001`), Question Bank CRUD (`ASM-002`, `V014`), Homework Linked to Lesson (`ASM-003`), Scheduled Exam Configuration (`ASM-004`), Exam Question Assembly & Auto Marks (`ASM-005`), Exam Snapshot Freeze on Publish (`ASM-006`, `BR-07`), Exam PR-Review State Machine & Server-Side Windows (`ASM-007`, `BR-02`, `BR-06`) | **DONE** | `QuestionDomainTest` (8/8), `QuestionBankApiIntegrationTest` (4/4), `ExamConfigurationDomainTest` (6/6), `HomeworkAndExamConfigApiIntegrationTest` (3/3), `ExamLifecycleAndAssemblyDomainTest` (4/4), `ExamAssemblyAndFreezeIntegrationTest` (4/4), `CrossTenantMatrixIntegrationTest` (90/90), 607 total tests PASS |

## Test and Environment Health
| Component | Observed Version / Status | Evidence | Limitation |
|---|---|---|---|
| **Java JDK** | OpenJDK 25.0.4.1 (target release 21) | `mvnw test -o` compiles and runs cleanly | None |
| **Spring Boot** | 4.1.2 (Spring Framework 7.0.10) | Spring context bootstrap tested (`TalebSaidiApplicationTests`) | None |
| **PostgreSQL** | 18.6 (Local cluster & Docker image) | Tests run against native PG18.6 | None |
| **Redis** | 7.x (Lettuce connection pooling configured) | `RedisConfigTest` + Redis restart/outage fallback + `ActiveMediaSessionRegistry` passing | Standalone local / docker |
| **Flyway** | 10.x (Migrations V001..V014) | Applied cleanly on empty PG18.6 DB (`Postgres18CompatibilityTest` & `BackupAndRestoreIntegrationTest`) | None |
| **Test Suite** | 607 total project tests green (0 failures, 0 errors, 0 skipped; 90/90 CrossTenantMatrix, 5/5 ArchUnit, V001..V014 verified) | `mvnw test -o` | None |

## Next 1–3 READY Tasks
1. **ASM-008** (09_ASSESSMENT_EXAMS): بدء محاولة الامتحان Idempotently بـ `attempt_no` وحصرية المحاولة النشطة (`BR-08`, `DB-010`).
2. **ASM-009** (09_ASSESSMENT_EXAMS): حساب `deadline_at` server-side ومطابقته للنافذة ومحاذاة التوقيت (`BR-06`).
3. **ASM-010** (09_ASSESSMENT_EXAMS): تنفيذ autosave للإجابات والـ heartbeat وتخزين الإجابات الجزئية.
