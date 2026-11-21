# PROJECT STATE — Taleb Saidi (منصة طالب صعيدي)

- **Last updated:** 2026-11-21 04:38 Cairo Time
- **Workspace path:** `D:\elsaidi_ya_3am`
- **Application repository:** `D:\elsaidi_ya_3am\TalebSaidi`
- **Branch / HEAD:** `main`
- **Git status:** Phase 07 (MED-001, MED-002, MED-003 Direct Video Upload API, MED-004 Video Webhook & Safety Net) complete, tested, ready for commit
- **Current phase / Sprint:** Phase 07_MEDIA_VIDEO (4 / 9 DONE: MED-001, MED-002, MED-003, MED-004) & Phase 06_CATALOG_CONTENT (4 / 8 DONE)
- **Overall canonical task count:** 162 tasks (from `MASTER_BACKLOG.csv`)
- **DONE:** 60 (PRD-001..PRD-008, ARC-001..ARC-011, DB-001..DB-012, ID-001..ID-014, TEN-001..TEN-007, CAT-001, CAT-002, CAT-004, CAT-005, MED-001, MED-002, MED-003, MED-004)
- **IN_PROGRESS:** 0
- **READY:** 2 (MED-005 Signed Playback Authorization, CAT-003 Lessons & Attachments)
- **BLOCKED:** 0
- **NOT_STARTED:** 100
- **MVP gate:** IN PROGRESS (60 of 118 MVP tasks completed)
- **M2 gate:** NOT STARTED
- **M3 gate:** NOT STARTED

## Current Task Status
- **Last Completed Tasks:**
  - `MED-001` (اختيار Video Provider وإثبات جدواه — ADR-006 / `D-027`): دراسة جدوى كاملة ومصفوفة تكلفة وأمان وتجربة حية على مكتبة Bunny Stream `816383` (TUS بدون AccessKey + استكمال بعد انقطاع حقيقي عبر `HEAD`، إثبات `status=4 READY` و`status=5 FAILED`، وإثبات `403/200` لـ `bcdn_token + token_path + Allowed Domains + Geo EG` على Master وMedia Playlist والـ `.ts` Segment).
  - `MED-002` (إنشاء `VideoProvider` abstraction): بناء واجهة `VideoProvider` وDTOs مستقلة عن المزودين في `media.application`، وتنفيذ `BunnyStreamVideoProvider` و`MockVideoProvider` و`VideoProviderConfig` المعزولة في `media.infrastructure.video` مع Error Mapping موحد (`MED-001..MED-006`)، وحظر تسرب الأسرار، وقاعدتي ArchUnit لعزل `media.infrastructure`، واختبارات Contract + HTTP Mock + Config (`26/26` PASS).
  - `MED-003` (تنفيذ طلب رفع مباشر Direct Upload API): بناء مسارات `POST /api/v1/teacher/videos/uploads` و`GET /api/v1/teacher/videos` و`GET /api/v1/teacher/videos/{assetId}` بصلاحية `VIDEO_UPLOAD` وحماية الحصة `TeacherQuotaGuard`، وتوليد تذاكر الرفع المباشر دون مرور بايتات الفيديو عبر السيرفر إطلاقاً (DoD)، مع إنشاء هجرة قاعدة البيانات `V010__video_assets_tuning.sql`، واختبارات تكامل شاملة مع حظر `multipart/form-data` بـ `415 Unsupported Media Type` وعزل كامل للمستأجرين (404 Not Found).
  - `MED-004` (تنفيذ Webhook معالجة الفيديو وشبكة الأمان): بناء مسار `POST /api/v1/webhooks/video` بقراءة البايتات الخام والتحقق الصارم من توقيع HMAC-SHA256 بتوقيت ثابت، ودعم مخططي البيانات (Bunny Stream و Normalized)، وتطبيق Idempotency الكامل وتجنب تراجع الحالة من `READY`، مع بناء مجدول دوري للأمان `StaleVideoProcessingSafetyNet` كل 30 دقيقة لمطابقة الفيديوهات العالقة مع المزود وتسجيل أحداث التدقيق.
- **Next Ready Tasks:** `MED-005` (Signed Playback Authorization) أو `CAT-003` (Lessons والموارد)

## Completed Tasks Summary (60 Tasks)
| Epic | Task IDs | Scope | Status | Verification Evidence |
|---|---|---|---|---|
| **01_PRODUCT_DISCOVERY** | PRD-001 .. PRD-008 (8 tasks) | Product, Personas, Scope freeze, BRs, NFRs | **DONE** | [PRODUCT_DISCOVERY_DECISIONS.md](../PRODUCT_DISCOVERY_DECISIONS.md), [DECISION_LOG.md](../DECISION_LOG.md) |
| **02_FOUNDATION_ARCHITECTURE** | ARC-001 .. ARC-011 (11 tasks) | Toolchain, Modular layout, Common, Redis, API, ArchUnit, CI | **DONE** | `ArchitectureRulesTest` (5/5), `ApiConventionsTest`, `RedisConfigTest`, `.github/workflows/ci.yml` |
| **03_DATABASE** | DB-001 .. DB-012 (12 tasks) | Data dictionary, UUIDv7, Flyway, V001..V010, Concurrency, PG18 audit, Backup/Restore | **DONE** | 10 Flyway migrations (`V001..V010`), 9 EXPLAIN ANALYZE plans, DB test suites (PG18 + Backup/Restore) |
| **04_IDENTITY_SECURITY** | ID-001 .. ID-014 (14 tasks) | User aggregate, PhoneNormalizer, OtpChallenge, SmsProvider, StudentRegistration, PasswordHashService, Authentication, JWT, RefreshRotation, DeviceManagement (D-021), RBAC, RateLimiting & OTP Abuse Controls, PasswordRecovery, Security Audit & Hardening | **DONE** | 127 identity/architecture tests passing + [SECURITY_AUDIT_PHASE04.md](../SECURITY_AUDIT_PHASE04.md) |
| **05_TEACHER_SPACE** | TEN-001 .. TEN-007 (7 tasks) | TeacherProfile, TeacherStaff + race test, 7-key StaffPermission catalog & bundles, TeacherScope (`@scope`) + Cross-Tenant Matrix, Teacher team admin + Audit log writer (`audit`), Quotas (`V007` + `TeacherQuotaGuard`), Bounded `SUPPORT` scope | **DONE** | 79 teacherspace tests passing + [CrossTenantMatrixIntegrationTest] expanded |
| **06_CATALOG_CONTENT** | CAT-001, CAT-002, CAT-004, CAT-005 (4 tasks) | Course aggregate (`courses`), CourseSection + `V008`, LearningPath + `V009` deferrable unique order, Public Catalog search/filter, `TeacherScope` + `CONTENT_WRITE` + `audit_log` | **DONE** | 25 catalog unit/integration tests + 20 new CrossTenantMatrix assertions (`78/78` targeted PASS) |
| **07_MEDIA_VIDEO** | MED-001, MED-002, MED-003, MED-004 (4 tasks) | Live Bunny Stream PoC + Cost/Security Study + Approved ADR-006 (`D-027`), Vendor-agnostic `VideoProvider` SPI, `BunnyStreamVideoProvider` + `MockVideoProvider` + fail-fast config + ArchUnit isolation, Direct Upload API (`MED-003`) with zero server payload pass-through, Webhook processing & HMAC-SHA256 safety net (`MED-004`) | **DONE** | [MED-001_FEASIBILITY_STUDY_AND_ADR_DRAFT.md](../media/MED-001_FEASIBILITY_STUDY_AND_ADR_DRAFT.md), 352 passing tests across project (62/62 targeted Media & Architecture tests PASS) |

## Test and Environment Health
| Component | Observed Version / Status | Evidence | Limitation |
|---|---|---|---|
| **Java JDK** | OpenJDK 25.0.4.1 (target release 21) | `mvnw test -o` compiles and runs cleanly | None |
| **Spring Boot** | 4.1.2 (Spring Framework 7.0.10) | Spring context bootstrap tested (`TalebSaidiApplicationTests`) | None |
| **PostgreSQL** | 18.6 (Local cluster & Docker image) | Tests run against native PG18.6 | None |
| **Redis** | 7.x (Lettuce connection pooling configured) | `RedisConfigTest` + Redis restart/outage fallback + RateLimitStore passing | Standalone local / docker |
| **Flyway** | 10.x (Migrations V001..V010) | Applied cleanly on empty PG18.6 DB | None |
| **Test Suite** | 352 tests passing across project (0 failures, 0 errors, 0 skipped; 62/62 Media, Webhook & ArchUnit tests PASS) | `mvnw test -o` | None |

## Next 1–3 READY Tasks
1. **MED-005** (07_MEDIA_VIDEO): تنفيذ signed playback authorization (`GET /api/v1/student/videos/{lessonId}/playback-token` مع التحقق من الاشتراك `ENR-001` وحظر مشاركة الحساب `LRN-004`).
2. **CAT-003** (06_CATALOG_CONTENT): تنفيذ الدروس (`Lessons`) والموارد وربطها بـ `video_assets` والمرفقات.
3. **MED-006** (07_MEDIA_VIDEO): تنفيذ progress heartbeat واستئناف الدرس.
