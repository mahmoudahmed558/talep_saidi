# PROJECT STATE — Taleb Saidi (منصة طالب صعيدي)

- **Last updated:** 2026-11-21 22:50 Cairo Time
- **Workspace path:** `D:\elsaidi_ya_3am`
- **Application repository:** `D:\elsaidi_ya_3am\TalebSaidi`
- **Branch / HEAD:** `main`
- **Git status:** Phase 06 (CAT-001..CAT-007: 7/8 DONE), Phase 07 (MED-001..MED-005: 5/9 DONE) & Phase 08 (ENR-001..ENR-002: 2/9 DONE) complete, 510 tests green, ready for commit
- **Current phase / Sprint:** Phase 07_MEDIA_VIDEO (5 / 9 DONE: MED-001..MED-005) & Phase 08_ENROLLMENT_LEARNING (2 / 9 DONE: ENR-001..ENR-002)
- **Overall canonical task count:** 162 tasks (from `MASTER_BACKLOG.csv`)
- **DONE:** 66 (PRD-001..PRD-008, ARC-001..ARC-011, DB-001..DB-012, ID-001..ID-014, TEN-001..TEN-007, CAT-001..CAT-007, MED-001..MED-005, ENR-001..ENR-002)
- **IN_PROGRESS:** 0
- **READY:** 3 (ENR-003 تفعيل كود ذريًا مرة واحدة, MED-008 حماية مرفقات PDF بروابط مؤقتة, LRN-001 تنفيذ Lesson Progress)
- **BLOCKED:** 0
- **NOT_STARTED:** 94
- **MVP gate:** IN PROGRESS (66 of 118 MVP tasks completed)
- **M2 gate:** NOT STARTED
- **M3 gate:** NOT STARTED

## Current Task Status
- **Last Completed Tasks:**
  - `MED-005` (تنفيذ signed playback authorization — `D-030`): بناء بوابة الأمان المشتركة `PlaybackSessionDeviceGuard` وتنفيذها في `identity` (`IdentityPlaybackSessionDeviceGuard`) للتحقق الحي من الجلسة الوحيدة (`BR-04/D-013`) وربط الجهاز المسجل للطالب (`D-021`)، وبناء `VideoPlaybackService` المعزول في `media.application` لإصدار روابط HLS موقعة قصيرة الأجل (`30m` للمعاينة المجانية و`180m` للاشتراك الفعال، مع `Cache-Control: no-store` وحجب تام للتوكن من السجلات)، وإضافة `verifyPlaybackUrl` لـ `VideoProvider` (مختبر على Bunny وMock)، ونقطتي `POST /api/v1/courses/{courseId}/lessons/{lessonId}/playback` و`/api/v1/student/courses/{courseId}/lessons/{lessonId}/playback` مع تغطية كاملة لمصفوفة الوصول وانتهاء صلاحية الرابط.
  - `ENR-002` (توليد دفعات أكواد التفعيل — `D-030`): بناء `ActivationCodeGenerator` (أبجدية Base32 خالية من اللبس بـ 16 خانة = 80-bit CSPRNG entropy بصيغة `XXXX-XXXX-XXXX-XXXX`) و`ActivationCodeHasher` (`HMAC-SHA256` بمفتاح خادم مخصص بطول `CHAR(64)` بدون تخزين أي plaintext)، وكياني `ActivationCodeBatch` و`ActivationCode`، وخدمة `ActivationCodeBatchService` (بإدراج جماعي سريع `JdbcTemplate.batchUpdate` وتسجيل تدقيق آمن) ونقاط `@TeacherOnly` تحت `/api/v1/teacher/activation-batches` (تُعرض الأكواد الخام مرة واحدة فقط عند الإنشاء وتُحجب في كافة استعلامات GET اللاحقة والسجلات و`audit_log`).
- **Next Ready Tasks:** `ENR-003` (تفعيل كود ذريًا مرة واحدة تحت التزامن) يليه `ENR-004` (تصدير الأكواد للطباعة) و`LRN-001` (Lesson Progress) و`MED-008` (روابط مرفقات PDF المؤقتة).

## Completed Tasks Summary (66 Tasks)
| Epic | Task IDs | Scope | Status | Verification Evidence |
|---|---|---|---|---|
| **01_PRODUCT_DISCOVERY** | PRD-001 .. PRD-008 (8 tasks) | Product, Personas, Scope freeze, BRs, NFRs | **DONE** | [PRODUCT_DISCOVERY_DECISIONS.md](../PRODUCT_DISCOVERY_DECISIONS.md), [DECISION_LOG.md](../DECISION_LOG.md) |
| **02_FOUNDATION_ARCHITECTURE** | ARC-001 .. ARC-011 (11 tasks) | Toolchain, Modular layout, Common, Redis, API, ArchUnit, CI | **DONE** | `ArchitectureRulesTest` (5/5), `ApiConventionsTest`, `RedisConfigTest`, `.github/workflows/ci.yml` |
| **03_DATABASE** | DB-001 .. DB-012 (12 tasks) | Data dictionary, UUIDv7, Flyway, V001..V012, Concurrency, PG18 audit, Backup/Restore | **DONE** | 12 Flyway migrations (`V001..V012`), 9 EXPLAIN ANALYZE plans, DB test suites (PG18 + Backup/Restore) |
| **04_IDENTITY_SECURITY** | ID-001 .. ID-014 (14 tasks) | User aggregate, PhoneNormalizer, OtpChallenge, SmsProvider, StudentRegistration, PasswordHashService, Authentication, JWT, RefreshRotation, DeviceManagement (D-021), RBAC, RateLimiting & OTP Abuse Controls, PasswordRecovery, Security Audit & Hardening | **DONE** | 127 identity/architecture tests passing + [SECURITY_AUDIT_PHASE04.md](../SECURITY_AUDIT_PHASE04.md) |
| **05_TEACHER_SPACE** | TEN-001 .. TEN-007 (7 tasks) | TeacherProfile, TeacherStaff + race test, 7-key StaffPermission catalog & bundles, TeacherScope (`@scope`) + Cross-Tenant Matrix, Teacher team admin + Audit log writer (`audit`), Quotas (`V007` + `TeacherQuotaGuard`), Bounded `SUPPORT` scope | **DONE** | 86 teacherspace tests passing + [CrossTenantMatrixIntegrationTest] expanded (66 endpoints) |
| **06_CATALOG_CONTENT** | CAT-001 .. CAT-007 (7 tasks) | Course, CourseSection + `V008`, Lesson & LessonAttachment + `V011` + `VideoAssetCatalogGateway`, LearningPath + `V009`, Public Catalog search/filter, Strict `ContentPublishingStateMachine`, Fail-Closed BR-01 Anti-Tampering (`CAT-007`) | **DONE** | `ContentPublishingStateMachineTest` (46 tests), `LessonDomainTest` (17 tests), `CatalogLessonAndWorkflowApiIntegrationTest` (3 E2E suites), `StudentContentAccessApiIntegrationTest` (18/18 PASS) |
| **07_MEDIA_VIDEO** | MED-001 .. MED-005 (5 tasks) | Live Bunny Stream PoC + ADR-006 (`D-027`), Vendor-agnostic `VideoProvider` SPI, `BunnyStreamVideoProvider` + `MockVideoProvider` + ArchUnit isolation, Direct Upload API (`MED-003`), Webhook processing & HMAC-SHA256 safety net (`MED-004`), Signed Playback Authorization (`MED-005`, session/device/enrollment/BR-01/TTL/expiry proof) | **DONE** | [MED-001_FEASIBILITY_STUDY_AND_ADR_DRAFT.md](../media/MED-001_FEASIBILITY_STUDY_AND_ADR_DRAFT.md), `SignedPlaybackTokenAndServiceTest` (5/5), `SignedPlaybackAuthorizationApiIntegrationTest` (11/11), 78/78 Media & Playback tests PASS |
| **08_ENROLLMENT_LEARNING** | ENR-001 .. ENR-002 (2 tasks) | Enrollment aggregate, lifecycle (`ACTIVE`, `SUSPENDED`, `EXPIRED`), optimistic locking (`V012`), Fail-Closed `EnrollmentAccessPolicy`, Student & Teacher enrollment APIs, Cryptographic Activation Code Batches (`ENR-002`, 80-bit entropy, HMAC-SHA256 only, one-time display, TEACHER owner only) | **DONE** | `EnrollmentDomainTest` (10/10), `EnrollmentAccessPolicyTest` (10/10), `StudentAndTeacherEnrollmentApiIntegrationTest` (6/6), `ActivationCodeBatchDomainTest` (5/5), `ActivationCodeBatchApiIntegrationTest` (1/1 PASS) |

## Test and Environment Health
| Component | Observed Version / Status | Evidence | Limitation |
|---|---|---|---|
| **Java JDK** | OpenJDK 25.0.4.1 (target release 21) | `mvnw test -o` compiles and runs cleanly | None |
| **Spring Boot** | 4.1.2 (Spring Framework 7.0.10) | Spring context bootstrap tested (`TalebSaidiApplicationTests`) | None |
| **PostgreSQL** | 18.6 (Local cluster & Docker image) | Tests run against native PG18.6 | None |
| **Redis** | 7.x (Lettuce connection pooling configured) | `RedisConfigTest` + Redis restart/outage fallback + RateLimitStore passing | Standalone local / docker |
| **Flyway** | 10.x (Migrations V001..V012) | Applied cleanly on empty PG18.6 DB (`Postgres18CompatibilityTest`) | None |
| **Test Suite** | 510 total project tests green (0 failures, 0 errors, 0 skipped; 66/66 CrossTenantMatrix, 5/5 ArchUnit, 11/11 SignedPlayback, 6/6 ActivationBatches) | `mvnw test -o` | None |

## Next 1–3 READY Tasks
1. **ENR-003** (08_ENROLLMENT_LEARNING): تفعيل كود اشتراك ذريًا مرة واحدة تحت التزامن (`WHERE status='NEW'` + `ux_enrollment` + اختبار 10 خيوط متزامنة).
2. **MED-008** (07_MEDIA_VIDEO) + **LRN-001** (08_ENROLLMENT_LEARNING): حماية مرفقات PDF بروابط مؤقتة + تنفيذ Lesson Progress (شرط 60% واستئناف المشاهدة).
3. **ENR-004** (08_ENROLLMENT_LEARNING) + **MED-007** (07_MEDIA_VIDEO): تصدير الأكواد للطباعة + العلامة المائية الديناميكية للمشاهدة.
