# PROJECT STATE — Taleb Saidi (منصة طالب صعيدي)

- **Last updated:** 2026-11-20 15:00 Cairo Time
- **Workspace path:** `D:\elsaidi_ya_3am`
- **Application repository:** `D:\elsaidi_ya_3am\TalebSaidi`
- **Branch / HEAD:** `main`
- **Git status:** Phase 05 (TEN-001..TEN-004) complete, tested, ready for commit
- **Current phase / Sprint:** Phase 05_TEACHER_SPACE (4 / 9 DONE — All P0 core tasks TEN-001..TEN-004 DONE)
- **Overall canonical task count:** 162 tasks (from `MASTER_BACKLOG.csv`)
- **DONE:** 49 (PRD-001..PRD-008, ARC-001..ARC-011, DB-001..DB-012, ID-001..ID-014, TEN-001..TEN-004)
- **IN_PROGRESS:** 0
- **READY:** 3 (TEN-005, TEN-006, TEN-007)
- **BLOCKED:** 0
- **NOT_STARTED:** 110
- **MVP gate:** IN PROGRESS (49 of 118 MVP tasks completed)
- **M2 gate:** NOT STARTED
- **M3 gate:** NOT STARTED

## Current Task Status
- **Last Completed Tasks:**
  - `TEN-003` (تنفيذ Permission Catalog للمساعد): بناء المفاتيح السبعة القانونية (`CONTENT_WRITE`, `VIDEO_UPLOAD`, `QUESTION_WRITE`, `EXAM_DRAFT`, `ESSAY_GRADE`, `STUDENTS_VIEW`, `REPORTS_VIEW`) في `StaffPermission` مع حجب تام لصلاحيات النشر/الحذف (BR-02)، والباقات الأربع الاختيارية (`CONTENT`, `EXAM`, `GRADING`, `FULL`) في `PermissionBundle`، وكيان `StaffPermissionGrant` على جدول `staff_permissions`، وخدمة `StaffPermissionService` وواجهات `StaffPermissionController` (catalog/grant/revoke/replace/bundle)، وفحص حي مباشر من قاعدة البيانات يسري فيه السحب أو الإيقاف فوراً بلا انتظار انتهاء JWT.
  - `TEN-004` (تطبيق TeacherScope على كل query): بناء بوابة العزل متعددة المستأجرين `TeacherScope` (`@Component("scope")`) و`TeacherScopeResolver` SPI في `common.security` (مع تنفيذ `JdbcTeacherScopeResolver` في `teacherspace.infrastructure`) وفلتر `TeacherScopeFilter` (يربط `TenantContext` من الـ JWT الموثوق وقاعدة البيانات فقط ويمسحه إلزامياً في `finally`) و`TenantDatabaseSessionHelper` (`set_config('app.current_teacher_id', ..., true)`)، مع مصفوفة عبور المستأجرين الآلية `CrossTenantMatrixIntegrationTest` التي تكتشف تلقائياً كل مسار تحت `/api/v1/teacher/**` من `RequestMappingHandlerMapping`.
- **Next Ready Tasks:** `TEN-005` (إنشاء Teacher Admin endpoints)، `TEN-006` (إدارة حدود مساحة الأستاذ)، `TEN-007` (بناء SUPPORT scope)

## Completed Tasks Summary (49 Tasks)
| Epic | Task IDs | Scope | Status | Verification Evidence |
|---|---|---|---|---|
| **01_PRODUCT_DISCOVERY** | PRD-001 .. PRD-008 (8 tasks) | Product, Personas, Scope freeze, BRs, NFRs | **DONE** | [PRODUCT_DISCOVERY_DECISIONS.md](../PRODUCT_DISCOVERY_DECISIONS.md), [DECISION_LOG.md](../DECISION_LOG.md) |
| **02_FOUNDATION_ARCHITECTURE** | ARC-001 .. ARC-011 (11 tasks) | Toolchain, Modular layout, Common, Redis, API, ArchUnit, CI | **DONE** | `ArchitectureRulesTest`, `ApiConventionsTest`, `RedisConfigTest`, `.github/workflows/ci.yml` |
| **03_DATABASE** | DB-001 .. DB-012 (12 tasks) | Data dictionary, UUIDv7, Flyway, V001..V006, Concurrency, PG18 audit, Backup/Restore | **DONE** | 6 Flyway migrations, 9 EXPLAIN ANALYZE plans, `TransactionsAndConcurrencyTest`, `Postgres18CompatibilityTest`, `BackupAndRestoreIntegrationTest` |
| **04_IDENTITY_SECURITY** | ID-001 .. ID-014 (14 tasks) | User aggregate, PhoneNormalizer, OtpChallenge, SmsProvider, StudentRegistration, PasswordHashService, Authentication, JWT, RefreshRotation, DeviceManagement (D-021), RBAC, RateLimiting & OTP Abuse Controls, PasswordRecovery, Security Audit & Hardening | **DONE** | 127 identity/architecture tests passing (`PasswordRecoveryApiIntegrationTest`, `IdentityAndSessionSecurityAuditIntegrationTest`, etc.) + [SECURITY_AUDIT_PHASE04.md](../SECURITY_AUDIT_PHASE04.md) |
| **05_TEACHER_SPACE** | TEN-001 .. TEN-004 (4 tasks) | TeacherProfile tenant root, TeacherStaff single-teacher binding + concurrency race test, 7-key StaffPermission catalog + 4 bundles + immediate DB-backed revocation, TeacherScope (`@scope`) + TeacherScopeFilter + PG TX session helper + automated Cross-Tenant Matrix | **DONE** | 54 teacherspace tests passing (`TeacherProfileDomainTest` [14], `TeacherStaffDomainTest` [4], `TeacherSpaceApiIntegrationTest` [2], `TeacherStaffConcurrencyIntegrationTest` [1], `StaffPermissionCatalogDomainTest` [12], `TeacherScopeUnitTest` [2], `StaffPermissionApiIntegrationTest` [2], `CrossTenantMatrixIntegrationTest` [17]) |

## Test and Environment Health
| Component | Observed Version / Status | Evidence | Limitation |
|---|---|---|---|
| **Java JDK** | OpenJDK 25.0.4.1 (target release 21) | `mvnw.cmd test` compiles and runs cleanly | None |
| **Spring Boot** | 4.1.2 (Spring Framework 7.0.10) | Spring context bootstrap tested | None |
| **PostgreSQL** | 18.6 (Local cluster & Docker image) | Tests run against native PG18.6 | None |
| **Redis** | 7.x (Lettuce connection pooling configured) | `RedisConfigTest` + Redis restart/outage fallback + RateLimitStore passing | Standalone local / docker |
| **Flyway** | 10.x (Migrations V001..V006) | Applied in 0.56s on empty DB | None |
| **Test Suite** | 238 tests passing (0 failures, 0 errors, 0 skipped; 44/44 targeted TEN-001..004 + RBAC + ArchUnit PASS) | `mvnw test -o` | None |

## Next 1–3 READY Tasks
1. **TEN-005** (05_TEACHER_SPACE): إنشاء Teacher Admin endpoints (لوحة إدارة مساحة الأستاذ الكاملة: قائمة المساعدين مع صلاحياتهم، دعوة/إنشاء مساعد، إعدادات المساحة).
2. **TEN-006** (05_TEACHER_SPACE): إدارة حدود مساحة الأستاذ (فرض حدود `max_students` و `max_staff` وتقارير الاستهلاك والتنبيهات).
3. **TEN-007** (05_TEACHER_SPACE): بناء SUPPORT scope (عزل نطاق الدعم الفني: بحث آمن عن الطلاب وإعادة ضبط الجلسة/الجهاز بلا وصول لمحتوى الأساتذة + Audit).
