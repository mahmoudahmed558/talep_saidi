# PROJECT STATE — Taleb Saidi (منصة طالب صعيدي)

- **Last updated:** 2026-11-22 02:18 Cairo Time
- **Workspace path:** `D:\elsaidi_ya_3am`
- **Application repository:** `D:\elsaidi_ya_3am\TalebSaidi`
- **Branch / HEAD:** `main`
- **Git status:** Phase 07 Media MVP complete (MED-001..MED-008: 8/9 DONE, Phase 07 MVP 100% complete) & Phase 08 (ENR-001..ENR-003 + LRN-001: 4/9 DONE), 542 tests green, ready for commit
- **Current phase / Sprint:** Phase 07_MEDIA_VIDEO (8 / 9 DONE: MED-001..MED-008 MVP Complete) & Phase 08_ENROLLMENT_LEARNING (4 / 9 DONE: ENR-001..ENR-003, LRN-001)
- **Overall canonical task count:** 162 tasks (from `MASTER_BACKLOG.csv`)
- **DONE:** 71 (PRD-001..PRD-008, ARC-001..ARC-011, DB-001..DB-012, ID-001..ID-014, TEN-001..TEN-007, CAT-001..CAT-007, MED-001..MED-008, ENR-001..ENR-003, LRN-001)
- **IN_PROGRESS:** 0
- **READY:** 2 (ENR-004 CSV/PDF activation code export, ENR-005 Student subscription lifecycle management)
- **BLOCKED:** 0
- **NOT_STARTED:** 89
- **MVP gate:** IN PROGRESS (71 of 118 MVP tasks completed)
- **M2 gate:** NOT STARTED
- **M3 gate:** NOT STARTED

## Current Task Status
- **Last Completed Tasks:**
  - `MED-006` (تنفيذ progress heartbeat واستئناف الدرس — `D-032`): بناء `POST /api/v1/student/courses/{courseId}/lessons/{lessonId}/heartbeat` مع تقييد زمني للدلتا المشاهدة (`deltaSec <= 60s`) لمنع الغش، وتحديث موضع الاستئناف `lastPositionSec` والثواني المشاهدة الصادقة، وتطبيق سقف المشاهدات `max_views` المعتمد في `BR-15` ومنع التجاوز بـ `403 Forbidden MED-007`.
  - `MED-007` (تطبيق watermark للمشاهدة — `D-032`): بناء خدمة `VideoWatermarkService` والمنفذ المشترك `StudentWatermarkProfileProvider` (المُنفذ في موديول `identity`) لجلب اسم الطالب الحقيقي ورقم هاتفه المقنع جزئياً (`PhoneNormalizer.maskSafe` مثل `010****5678`)، وتوليد تذكرة علامة مائية متحركة كل 20–30 ثانية (افتراضي 25 ثانية) موقّعة بـ `HMAC-SHA256` لضمان تكامل المشغل، وتوثيق صريح بأنها وسيلة ردع بصري وتتبع وليست DRM عتادي مشفر للذاكرة، وتضمينها في ترخيص التشغيل `LessonPlaybackView` وبنقطة استعلام `GET .../watermark`.
  - `MED-008` (حماية مرفقات PDF بروابط مؤقتة — `D-032`): بناء التخزين الخاص `PrivateAttachmentStorage` وفاحص البايتات السحرية `AttachmentMagicValidator` للتحقق من هوية الملفات الحقيقية (PDF `%PDF-` والصور والمستندات) وحظر التزييف MIME Spoofing، وإصدار تذاكر تحميل مؤقتة موقعة بـ `HMAC-SHA256` لمدة 5 دقائق عبر `POST .../attachments/{id}/ticket` ونقطة تنزيل آمنة `GET .../download` مع ترويسات `Content-Disposition`, `nosniff`, `no-store` وحظر الروابط المنتهية (`403 MED-008`) والمتلاعب بها (`403 MED-009`) وتسجيل حدث التدقيق `MEDIA_EVENT=LESSON_ATTACHMENT_DOWNLOADED`.
- **Next Ready Tasks:** `ENR-004` (تصدير الأكواد للطباعة CSV/PDF)، `ENR-005` (إدارة دورة حياة اشتراكات الطلاب)، `LRN-004` (منع مشاركة الوصول بعد إلغاء الاشتراك).

## Completed Tasks Summary (71 Tasks)
| Epic | Task IDs | Scope | Status | Verification Evidence |
|---|---|---|---|---|
| **01_PRODUCT_DISCOVERY** | PRD-001 .. PRD-008 (8 tasks) | Product, Personas, Scope freeze, BRs, NFRs | **DONE** | [PRODUCT_DISCOVERY_DECISIONS.md](../PRODUCT_DISCOVERY_DECISIONS.md), [DECISION_LOG.md](../DECISION_LOG.md) |
| **02_FOUNDATION_ARCHITECTURE** | ARC-001 .. ARC-011 (11 tasks) | Toolchain, Modular layout, Common, Redis, API, ArchUnit, CI | **DONE** | `ArchitectureRulesTest` (5/5), `ApiConventionsTest`, `RedisConfigTest`, `.github/workflows/ci.yml` |
| **03_DATABASE** | DB-001 .. DB-012 (12 tasks) | Data dictionary, UUIDv7, Flyway, V001..V012, Concurrency, PG18 audit, Backup/Restore | **DONE** | 12 Flyway migrations (`V001..V012`), 9 EXPLAIN ANALYZE plans, DB test suites (PG18 + Backup/Restore) |
| **04_IDENTITY_SECURITY** | ID-001 .. ID-014 (14 tasks) | User aggregate, PhoneNormalizer, OtpChallenge, SmsProvider, StudentRegistration, PasswordHashService, Authentication, JWT, RefreshRotation, DeviceManagement (D-021), RBAC, RateLimiting & OTP Abuse Controls, PasswordRecovery, Security Audit & Hardening | **DONE** | 127 identity/architecture tests passing + [SECURITY_AUDIT_PHASE04.md](../SECURITY_AUDIT_PHASE04.md) |
| **05_TEACHER_SPACE** | TEN-001 .. TEN-007 (7 tasks) | TeacherProfile, TeacherStaff + race test, 7-key StaffPermission catalog & bundles, TeacherScope (`@scope`) + Cross-Tenant Matrix, Teacher team admin + Audit log writer (`audit`), Quotas (`V007` + `TeacherQuotaGuard`), Bounded `SUPPORT` scope | **DONE** | 86 teacherspace tests passing + [CrossTenantMatrixIntegrationTest] expanded (66 endpoints) |
| **06_CATALOG_CONTENT** | CAT-001 .. CAT-007 (7 tasks) | Course, CourseSection + `V008`, Lesson & LessonAttachment + `V011` + `VideoAssetCatalogGateway`, LearningPath + `V009`, Public Catalog search/filter, Strict `ContentPublishingStateMachine`, Fail-Closed BR-01 Anti-Tampering (`CAT-007`) | **DONE** | `ContentPublishingStateMachineTest` (46 tests), `LessonDomainTest` (17 tests), `CatalogLessonAndWorkflowApiIntegrationTest` (3 E2E suites), `StudentContentAccessApiIntegrationTest` (18/18 PASS) |
| **07_MEDIA_VIDEO** | MED-001 .. MED-008 (8 tasks — MVP Complete) | Bunny Stream PoC (`D-027`), `VideoProvider` SPI, Direct Upload (`MED-003`), Webhooks (`MED-004`), Signed Playback (`MED-005`), Progress Heartbeat & Resume (`MED-006`), Dynamic Signed Watermark (`MED-007`), Protected PDF Temporary Signed URLs (`MED-008`) | **DONE** | `MediaVideoPhaseSevenIntegrationTest` (9/9), `LessonProgressHeartbeatTest` (5/5), `VideoWatermarkServiceTest` (4/4), `AttachmentMagicValidatorTest` (5/5), `SignedAttachmentServiceTest` (3/3), `SignedPlaybackAuthorizationApiIntegrationTest` (11/11) |
| **08_ENROLLMENT_LEARNING** | ENR-001 .. ENR-003, LRN-001 (4 tasks) | Enrollment aggregate & `EnrollmentAccessPolicy` (`V012`), Activation Code Batches (`ENR-002`, 80-bit entropy, HMAC-SHA256 only), Atomic Single-Use Code Redemption (`ENR-003`, 10-thread concurrency + idempotency + rollback safety), Lesson Progress (`LRN-001`, 60% completion rule, resume position, single source of truth) | **DONE** | `ActivationCodeRedemptionConcurrencyIntegrationTest` (2/2 incl. 10-thread race), `LessonProgressDomainTest` (3/3), `LessonProgressApiIntegrationTest` (1/1 incl. 5-thread concurrent upsert), 542 total project tests PASS |

## Test and Environment Health
| Component | Observed Version / Status | Evidence | Limitation |
|---|---|---|---|
| **Java JDK** | OpenJDK 25.0.4.1 (target release 21) | `mvnw test -o` compiles and runs cleanly | None |
| **Spring Boot** | 4.1.2 (Spring Framework 7.0.10) | Spring context bootstrap tested (`TalebSaidiApplicationTests`) | None |
| **PostgreSQL** | 18.6 (Local cluster & Docker image) | Tests run against native PG18.6 | None |
| **Redis** | 7.x (Lettuce connection pooling configured) | `RedisConfigTest` + Redis restart/outage fallback + RateLimitStore passing | Standalone local / docker |
| **Flyway** | 10.x (Migrations V001..V012) | Applied cleanly on empty PG18.6 DB (`Postgres18CompatibilityTest`) | None |
| **Test Suite** | 542 total project tests green (0 failures, 0 errors, 0 skipped; 66/66 CrossTenantMatrix, 5/5 ArchUnit, 10-thread code redemption, 5-thread progress concurrency, and full Phase 07 suites PASS) | `mvnw test -o` | None |

## Next 1–3 READY Tasks
1. **ENR-004** (08_ENROLLMENT_LEARNING): تصدير أكواد التفعيل بصيغ الطباعة والتوزيع (CSV / PDF Export) مع ترويسات التدقيق وتتبع من قام بالتصدير.
2. **ENR-005** (08_ENROLLMENT_LEARNING): إدارة دورة حياة اشتراكات الطلاب وتجديدها يدويًا وإيقافها مؤقتًا.
3. **LRN-004** (08_ENROLLMENT_LEARNING): منع مشاركة الوصول بعد إلغاء أو انتهاء الاشتراك ومزامنة إغلاق الوصول الحي.
