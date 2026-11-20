# PROJECT STATE — Taleb Saidi (منصة طالب صعيدي)

- **Last updated:** 2026-11-20 16:20 Cairo Time
- **Workspace path:** `D:\elsaidi_ya_3am`
- **Application repository:** `D:\elsaidi_ya_3am\TalebSaidi`
- **Branch / HEAD:** `main`
- **Git status:** Phase 05 initial slice (TEN-001..TEN-007) 100% complete, tested, ready for commit
- **Current phase / Sprint:** Phase 05_TEACHER_SPACE (7 / 9 DONE — TEN-008 & TEN-009 await CAT-001 & ENR-001 per roadmap) -> Entering Phase 06_CATALOG_CONTENT
- **Overall canonical task count:** 162 tasks (from `MASTER_BACKLOG.csv`)
- **DONE:** 52 (PRD-001..PRD-008, ARC-001..ARC-011, DB-001..DB-012, ID-001..ID-014, TEN-001..TEN-007)
- **IN_PROGRESS:** 0
- **READY:** 1 (CAT-001 — plus unblocked ADM-001, ADM-003, ADM-004, MED-001, ASM-001)
- **BLOCKED:** 0
- **NOT_STARTED:** 109
- **MVP gate:** IN PROGRESS (52 of 118 MVP tasks completed)
- **M2 gate:** NOT STARTED
- **M3 gate:** NOT STARTED

## Current Task Status
- **Last Completed Tasks:**
  - `TEN-005` (إنشاء Teacher Admin endpoints): إضافة `POST /api/v1/teacher/staff/invite` لدعوة وإنشاء المساعد مباشرة بالباقة/الصلاحيات، و`GET /api/v1/teacher/team` لعرض الفريق مع الأسماء والهواتف المقنعة والصلاحيات الحية، وبناء وحدة `audit` المنفصلة عبر `AuditRecordEvent` + `AuditTrailPublisher` + `JdbcAuditLogWriter` لتسجيل كل تغيير إداري وصلاحياتي وأمني في جدول `audit_log` (append-only).
  - `TEN-006` (إدارة حدود مساحة الأستاذ): إضافة هجرة `V007__teacher_video_quota.sql` (`max_video_assets`, `max_video_minutes`)، وتنفيذ `TeacherQuotaGuard` / `TeacherQuotaService` و`JdbcTeacherQuotaRepository` بقفل صف `PESSIMISTIC_WRITE` لفرض حدود الطلاب المميزين والمساعدين وأصول/دقائق الفيديو على مستوى السيرفر، وتحديث حدود الأدمن (`PATCH /limits`) واستعلام الاستهلاك الحي (`GET /teacher/quotas` و`GET /admin/teachers/{id}/quotas`).
  - `TEN-007` (بناء SUPPORT scope): بناء `SupportPermission` + `SupportOperationsService` + `SupportOperationsController` للبحث المحدود عن الطلاب فقط (`STUDENT_SEARCH`) وإعادة ضبط الأجهزة والجلسات (`DEVICE_AND_SESSION_RESET`) وإعادة إرسال OTP وفق سياسة الحالة والتهدئة (`OTP_RESEND`) مع إلزامية ذكر السبب (`400 SUP-002`) وتسجيله في `audit_log`، وحظر استهداف غير الطلاب (`403 SUP-001`)، وإخفاء كامل للأسرار والـ PII، ومصفوفة رفض 22 مساراً محظوراً لـ SUPPORT.
- **Next Ready Tasks:** `CAT-001` (06_CATALOG_CONTENT: تنفيذ Course aggregate)، `CAT-002` (Sections وترتيبها)

## Completed Tasks Summary (52 Tasks)
| Epic | Task IDs | Scope | Status | Verification Evidence |
|---|---|---|---|---|
| **01_PRODUCT_DISCOVERY** | PRD-001 .. PRD-008 (8 tasks) | Product, Personas, Scope freeze, BRs, NFRs | **DONE** | [PRODUCT_DISCOVERY_DECISIONS.md](../PRODUCT_DISCOVERY_DECISIONS.md), [DECISION_LOG.md](../DECISION_LOG.md) |
| **02_FOUNDATION_ARCHITECTURE** | ARC-001 .. ARC-011 (11 tasks) | Toolchain, Modular layout, Common, Redis, API, ArchUnit, CI | **DONE** | `ArchitectureRulesTest`, `ApiConventionsTest`, `RedisConfigTest`, `.github/workflows/ci.yml` |
| **03_DATABASE** | DB-001 .. DB-012 (12 tasks) | Data dictionary, UUIDv7, Flyway, V001..V006 (+V007), Concurrency, PG18 audit, Backup/Restore | **DONE** | 7 Flyway migrations (`V001..V007`), 9 EXPLAIN ANALYZE plans, DB test suites |
| **04_IDENTITY_SECURITY** | ID-001 .. ID-014 (14 tasks) | User aggregate, PhoneNormalizer, OtpChallenge, SmsProvider, StudentRegistration, PasswordHashService, Authentication, JWT, RefreshRotation, DeviceManagement (D-021), RBAC, RateLimiting & OTP Abuse Controls, PasswordRecovery, Security Audit & Hardening | **DONE** | 127 identity/architecture tests passing + [SECURITY_AUDIT_PHASE04.md](../SECURITY_AUDIT_PHASE04.md) |
| **05_TEACHER_SPACE** | TEN-001 .. TEN-007 (7 tasks) | TeacherProfile, TeacherStaff + race test, 7-key StaffPermission catalog & bundles, TeacherScope (`@scope`) + Cross-Tenant Matrix, Teacher team admin + Audit log writer (`audit`), Quotas (`V007` + `TeacherQuotaGuard`), Bounded `SUPPORT` scope | **DONE** | 79 teacherspace tests passing (`87/87` targeted run with RBAC [5] + ArchUnit [3]) |

## Test and Environment Health
| Component | Observed Version / Status | Evidence | Limitation |
|---|---|---|---|
| **Java JDK** | OpenJDK 25.0.4.1 (target release 21) | `mvnw test -o` compiles and runs cleanly | None |
| **Spring Boot** | 4.1.2 (Spring Framework 7.0.10) | Spring context bootstrap tested | None |
| **PostgreSQL** | 18.6 (Local cluster & Docker image) | Tests run against native PG18.6 | None |
| **Redis** | 7.x (Lettuce connection pooling configured) | `RedisConfigTest` + Redis restart/outage fallback + RateLimitStore passing | Standalone local / docker |
| **Flyway** | 10.x (Migrations V001..V007) | Applied cleanly on empty PG18.6 DB | None |
| **Test Suite** | 263 tests passing (0 failures, 0 errors, 0 skipped; 87/87 targeted TEN-001..007 + RBAC + ArchUnit PASS) | `mvnw test -o` | None |

## Next 1–3 READY Tasks
1. **CAT-001** (06_CATALOG_CONTENT): تنفيذ Course aggregate (الكيان، حالات المسودة/المراجعة/النشر، الـ slug الفريد للأستاذ، العزل بـ `TeacherScope`).
2. **CAT-002** (06_CATALOG_CONTENT): تنفيذ Sections وترتيبها داخل الكورس.
3. **MED-001 / ADM-001**: اختيار/تجريد VideoProvider، أو إدارة حسابات الأساتذة من لوحة السوبر أدمن.
