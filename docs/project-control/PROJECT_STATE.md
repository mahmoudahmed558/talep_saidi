# PROJECT STATE — Taleb Saidi (منصة طالب صعيدي)

- **Last updated:** 2026-11-20 17:15 Cairo Time
- **Workspace path:** `D:\elsaidi_ya_3am`
- **Application repository:** `D:\elsaidi_ya_3am\TalebSaidi`
- **Branch / HEAD:** `main`
- **Git status:** Phase 06 (CAT-001, CAT-002) complete, tested, ready for commit
- **Current phase / Sprint:** Phase 06_CATALOG_CONTENT (2 / 8 DONE: CAT-001, CAT-002)
- **Overall canonical task count:** 162 tasks (from `MASTER_BACKLOG.csv`)
- **DONE:** 54 (PRD-001..PRD-008, ARC-001..ARC-011, DB-001..DB-012, ID-001..ID-014, TEN-001..TEN-007, CAT-001, CAT-002)
- **IN_PROGRESS:** 0
- **READY:** 2 (CAT-004, CAT-005 — plus MED-001)
- **BLOCKED:** 0
- **NOT_STARTED:** 106
- **MVP gate:** IN PROGRESS (54 of 118 MVP tasks completed)
- **M2 gate:** NOT STARTED
- **M3 gate:** NOT STARTED

## Current Task Status
- **Last Completed Tasks:**
  - `CAT-001` (تنفيذ Course aggregate): بناء `Course` (`courses` + Optimistic Locking `@Version` + `CHAR(3)` + `CourseGradeLevel` + `CourseStatus`)، تفرد الـ slug لكل أستاذ (`ux_course_slug`)، فرض `CONTENT_WRITE` و`TeacherScope` على الإنشاء/التعديل/القراءة، حصر الأرشفة والاستعادة (`BR-13`) في المالك `TEACHER` فقط، وعزل تام للمستأجرين (`404 CAT-001`) مع توثيق `audit_log`.
  - `CAT-002` (تنفيذ Sections وترتيبها): بناء `CourseSection` + هجرة `V008__course_sections_visibility_and_order.sql` (`hidden`, قيد `ux_section_course_order DEFERRABLE INITIALLY DEFERRED`)، قفل صف الكورس `FOR UPDATE` أثناء الإنشاء والإزاحة وإعادة الترتيب الذرية (`0..N-1`) والإخفاء/الإظهار، والتحقق الصارم لنقل الأقسام بين كورسات نفس الأستاذ بقفل تصاعدي مانع للـ Deadlock وحظر النقل عبر الأساتذة أو للأقسام التي تحوي دروساً.
- **Next Ready Tasks:** `CAT-004` (تنفيذ Learning Paths) و `CAT-005` (تنفيذ بحث وفلاتر الكتالوج العام) — يليهما `MED-001..MED-002` لفتح `CAT-003` (Lessons)

## Completed Tasks Summary (54 Tasks)
| Epic | Task IDs | Scope | Status | Verification Evidence |
|---|---|---|---|---|
| **01_PRODUCT_DISCOVERY** | PRD-001 .. PRD-008 (8 tasks) | Product, Personas, Scope freeze, BRs, NFRs | **DONE** | [PRODUCT_DISCOVERY_DECISIONS.md](../PRODUCT_DISCOVERY_DECISIONS.md), [DECISION_LOG.md](../DECISION_LOG.md) |
| **02_FOUNDATION_ARCHITECTURE** | ARC-001 .. ARC-011 (11 tasks) | Toolchain, Modular layout, Common, Redis, API, ArchUnit, CI | **DONE** | `ArchitectureRulesTest`, `ApiConventionsTest`, `RedisConfigTest`, `.github/workflows/ci.yml` |
| **03_DATABASE** | DB-001 .. DB-012 (12 tasks) | Data dictionary, UUIDv7, Flyway, V001..V008, Concurrency, PG18 audit, Backup/Restore | **DONE** | 8 Flyway migrations (`V001..V008`), 9 EXPLAIN ANALYZE plans, DB test suites |
| **04_IDENTITY_SECURITY** | ID-001 .. ID-014 (14 tasks) | User aggregate, PhoneNormalizer, OtpChallenge, SmsProvider, StudentRegistration, PasswordHashService, Authentication, JWT, RefreshRotation, DeviceManagement (D-021), RBAC, RateLimiting & OTP Abuse Controls, PasswordRecovery, Security Audit & Hardening | **DONE** | 127 identity/architecture tests passing + [SECURITY_AUDIT_PHASE04.md](../SECURITY_AUDIT_PHASE04.md) |
| **05_TEACHER_SPACE** | TEN-001 .. TEN-007 (7 tasks) | TeacherProfile, TeacherStaff + race test, 7-key StaffPermission catalog & bundles, TeacherScope (`@scope`) + Cross-Tenant Matrix, Teacher team admin + Audit log writer (`audit`), Quotas (`V007` + `TeacherQuotaGuard`), Bounded `SUPPORT` scope | **DONE** | 79 teacherspace tests passing + [CrossTenantMatrixIntegrationTest] expanded |
| **06_CATALOG_CONTENT** | CAT-001, CAT-002 (2 tasks) | Course aggregate (`courses`), CourseSection + `V008` visibility & deferrable unique order, deadlock-safe move guard, `TeacherScope` + `CONTENT_WRITE` + `audit_log` | **DONE** | 15 catalog unit/integration tests + 11 new CrossTenantMatrix assertions (`46/46` targeted PASS) |

## Test and Environment Health
| Component | Observed Version / Status | Evidence | Limitation |
|---|---|---|---|
| **Java JDK** | OpenJDK 25.0.4.1 (target release 21) | `mvnw test -o` compiles and runs cleanly | None |
| **Spring Boot** | 4.1.2 (Spring Framework 7.0.10) | Spring context bootstrap tested | None |
| **PostgreSQL** | 18.6 (Local cluster & Docker image) | Tests run against native PG18.6 | None |
| **Redis** | 7.x (Lettuce connection pooling configured) | `RedisConfigTest` + Redis restart/outage fallback + RateLimitStore passing | Standalone local / docker |
| **Flyway** | 10.x (Migrations V001..V008) | Applied cleanly on empty PG18.6 DB | None |
| **Test Suite** | 289 tests passing (0 failures, 0 errors, 0 skipped; 46/46 CAT-001..002 + CrossTenant + ArchUnit PASS) | `mvnw test -o` | None |

## Next 1–3 READY Tasks
1. **CAT-004** (06_CATALOG_CONTENT): تنفيذ Learning Paths (مسارات التعلم وترتيب الكورسات بداخلها مع التحقق من ملكية الأستاذ).
2. **CAT-005** (06_CATALOG_CONTENT): تنفيذ بحث وفلاتر الكتالوج العام (الصف، المادة، الكلمات المفتاحية، الكورسات المنشورة فقط `PUBLISHED`).
3. **MED-001 / MED-002**: تهيئة VideoProvider Abstraction تمهيداً لـ `CAT-003` (الدروس).
