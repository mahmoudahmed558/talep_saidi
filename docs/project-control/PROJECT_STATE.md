# PROJECT STATE — Taleb Saidi (منصة طالب صعيدي)

- **Last updated:** 2026-11-21 02:10 Cairo Time
- **Workspace path:** `D:\elsaidi_ya_3am`
- **Application repository:** `D:\elsaidi_ya_3am\TalebSaidi`
- **Branch / HEAD:** `main`
- **Git status:** Phase 07 (MED-001 live PoC & ADR-006 approved, MED-002 VideoProvider SPI + Bunny/Mock adapters + ArchUnit) complete, tested, ready for commit
- **Current phase / Sprint:** Phase 07_MEDIA_VIDEO (2 / 9 DONE: MED-001, MED-002) & Phase 06_CATALOG_CONTENT (4 / 8 DONE)
- **Overall canonical task count:** 162 tasks (from `MASTER_BACKLOG.csv`)
- **DONE:** 58 (PRD-001..PRD-008, ARC-001..ARC-011, DB-001..DB-012, ID-001..ID-014, TEN-001..TEN-007, CAT-001, CAT-002, CAT-004, CAT-005, MED-001, MED-002)
- **IN_PROGRESS:** 0
- **READY:** 2 (MED-003 Direct Video Upload API, CAT-003 Lessons & Attachments)
- **BLOCKED:** 0
- **NOT_STARTED:** 102
- **MVP gate:** IN PROGRESS (58 of 118 MVP tasks completed)
- **M2 gate:** NOT STARTED
- **M3 gate:** NOT STARTED

## Current Task Status
- **Last Completed Tasks:**
  - `MED-001` (اختيار Video Provider وإثبات جدواه — ADR-006 / `D-027`): دراسة جدوى كاملة ومصفوفة تكلفة وأمان وتجربة حية على مكتبة Bunny Stream `816383` (TUS بدون AccessKey + استكمال بعد انقطاع حقيقي عبر `HEAD`، إثبات `status=4 READY` و`status=5 FAILED`، وإثبات `403/200` لـ `bcdn_token + token_path + Allowed Domains + Geo EG` على Master وMedia Playlist والـ `.ts` Segment).
  - `MED-002` (إنشاء `VideoProvider` abstraction): بناء واجهة `VideoProvider` وDTOs مستقلة عن المزودين في `media.application`، وتنفيذ `BunnyStreamVideoProvider` و`MockVideoProvider` و`VideoProviderConfig` المعزولة في `media.infrastructure.video` مع Error Mapping موحد (`MED-001..MED-006`)، وحظر تسرب الأسرار، وقاعدتي ArchUnit لعزل `media.infrastructure`، واختبارات Contract + HTTP Mock + Config (`26/26` PASS).
- **Next Ready Tasks:** `MED-003` (طلب رفع مباشر وحفظ `video_assets` مع فحص الحصة) و `MED-004` (Webhook معالجة الفيديو) أو `CAT-003` (Lessons والموارد)

## Completed Tasks Summary (58 Tasks)
| Epic | Task IDs | Scope | Status | Verification Evidence |
|---|---|---|---|---|
| **01_PRODUCT_DISCOVERY** | PRD-001 .. PRD-008 (8 tasks) | Product, Personas, Scope freeze, BRs, NFRs | **DONE** | [PRODUCT_DISCOVERY_DECISIONS.md](../PRODUCT_DISCOVERY_DECISIONS.md), [DECISION_LOG.md](../DECISION_LOG.md) |
| **02_FOUNDATION_ARCHITECTURE** | ARC-001 .. ARC-011 (11 tasks) | Toolchain, Modular layout, Common, Redis, API, ArchUnit, CI | **DONE** | `ArchitectureRulesTest` (5/5), `ApiConventionsTest`, `RedisConfigTest`, `.github/workflows/ci.yml` |
| **03_DATABASE** | DB-001 .. DB-012 (12 tasks) | Data dictionary, UUIDv7, Flyway, V001..V009, Concurrency, PG18 audit, Backup/Restore | **DONE** | 9 Flyway migrations (`V001..V009`), 9 EXPLAIN ANALYZE plans, DB test suites |
| **04_IDENTITY_SECURITY** | ID-001 .. ID-014 (14 tasks) | User aggregate, PhoneNormalizer, OtpChallenge, SmsProvider, StudentRegistration, PasswordHashService, Authentication, JWT, RefreshRotation, DeviceManagement (D-021), RBAC, RateLimiting & OTP Abuse Controls, PasswordRecovery, Security Audit & Hardening | **DONE** | 127 identity/architecture tests passing + [SECURITY_AUDIT_PHASE04.md](../SECURITY_AUDIT_PHASE04.md) |
| **05_TEACHER_SPACE** | TEN-001 .. TEN-007 (7 tasks) | TeacherProfile, TeacherStaff + race test, 7-key StaffPermission catalog & bundles, TeacherScope (`@scope`) + Cross-Tenant Matrix, Teacher team admin + Audit log writer (`audit`), Quotas (`V007` + `TeacherQuotaGuard`), Bounded `SUPPORT` scope | **DONE** | 79 teacherspace tests passing + [CrossTenantMatrixIntegrationTest] expanded |
| **06_CATALOG_CONTENT** | CAT-001, CAT-002, CAT-004, CAT-005 (4 tasks) | Course aggregate (`courses`), CourseSection + `V008`, LearningPath + `V009` deferrable unique order, Public Catalog search/filter, `TeacherScope` + `CONTENT_WRITE` + `audit_log` | **DONE** | 25 catalog unit/integration tests + 20 new CrossTenantMatrix assertions (`78/78` targeted PASS) |
| **07_MEDIA_VIDEO** | MED-001, MED-002 (2 tasks) | Live Bunny Stream PoC + Cost/Security Study + Approved ADR-006 (`D-027`), Vendor-agnostic `VideoProvider` SPI, `BunnyStreamVideoProvider` + `MockVideoProvider` + fail-fast config + ArchUnit isolation | **DONE** | [MED-001_FEASIBILITY_STUDY_AND_ADR_DRAFT.md](../media/MED-001_FEASIBILITY_STUDY_AND_ADR_DRAFT.md), 19 new MED-002/ArchUnit tests (`26/26` targeted PASS) |

## Test and Environment Health
| Component | Observed Version / Status | Evidence | Limitation |
|---|---|---|---|
| **Java JDK** | OpenJDK 25.0.4.1 (target release 21) | `mvnw test -o` compiles and runs cleanly | None |
| **Spring Boot** | 4.1.2 (Spring Framework 7.0.10) | Spring context bootstrap tested (`TalebSaidiApplicationTests`) | None |
| **PostgreSQL** | 18.6 (Local cluster & Docker image) | Tests run against native PG18.6 | None |
| **Redis** | 7.x (Lettuce connection pooling configured) | `RedisConfigTest` + Redis restart/outage fallback + RateLimitStore passing | Standalone local / docker |
| **Flyway** | 10.x (Migrations V001..V009) | Applied cleanly on empty PG18.6 DB | None |
| **Test Suite** | 334 tests passing across project (0 failures, 0 errors, 0 skipped; 26/26 MED-002 & ArchUnit tests PASS) | `mvnw test -o` | None |

## Next 1–3 READY Tasks
1. **MED-003** (07_MEDIA_VIDEO): تنفيذ طلب رفع مباشر (`POST /api/v1/teacher/videos/uploads`) مع حفظ `video_assets` وفحص حصة الأستاذ (`TeacherQuotaGuard`) وصلاحية `VIDEO_UPLOAD`.
2. **MED-004** (07_MEDIA_VIDEO): تنفيذ Webhook معالجة الفيديو (`POST /api/v1/webhooks/video`) مع التحقق من التوقيع وIdempotency وشبكة الأمان المجدولة.
3. **CAT-003** (06_CATALOG_CONTENT): تنفيذ الدروس (`Lessons`) والمرفقات وربطها بـ `video_assets`.
