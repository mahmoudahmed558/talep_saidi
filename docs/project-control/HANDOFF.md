# HANDOFF — Taleb Saidi (منصة طالب صعيدي)

- **Handoff timestamp:** 2026-11-22 15:26 Cairo Time
- **Workspace path:** `D:\elsaidi_ya_3am`
- **App repository path:** `D:\elsaidi_ya_3am\TalebSaidi`
- **Canonical execution kit path:** `D:\elsaidi_ya_3am\TalebSaidi_SpringBoot_Mahmoud_Kit`
- **Antigravity Prompt Kit paths:**
  - `D:\elsaidi_ya_3am\TalebSaidi_Antigravity_Prompt_v2_Kit`
  - `D:\elsaidi_ya_3am\TalebSaidi_Antigravity_Prompt_Kit`
- **Branch:** `main`
- **Git status:** Phase 07 MVP (8/9 DONE), Phase 08 Backend 100% complete (7/9 DONE), Phase 09 Assessment started (ASM-001, ASM-002 DONE: 2/13), 584 tests green (V001..V014, 75/75 CrossTenantMatrix, 5/5 ArchUnit), ready for commit.

## Exact Stopping Point
- **Last fully DONE Task IDs:**
  - `ASM-001` (تصميم Question domain model — `D-035`, `V014`): نموذج `Question` + `QuestionOption` للأنواع الأربعة (`MCQ_SINGLE`, `MCQ_MULTI`, `TRUE_FALSE`, `ESSAY`) مع تحقق الخيارات والدرجات، `QuestionScoringMetadata`, `ExplanationPolicy`, `StudentQuestionProjection` (عزل الإجابة الصحيحة على الخادم فقط)، والقفل التفاؤلي `@Version`.
  - `ASM-002` (تنفيذ Question Bank CRUD — `D-035`, `V014`): ترحيل `V014__question_bank_versioning_and_metadata.sql` + نقاط `/api/v1/teacher/questions` (CRUD + أرشفة/استعادة + بحث وتصفية متعددة الأبعاد شاملة `jsonb_exists` للوسوم) محمية بصلاحية `QUESTION_WRITE` و`TeacherScope` مع القفل التفاؤلي `expectedVersion` (`409 BIZ-001`) وسجل التدقيق `audit_log`.
- **Phase 09_ASSESSMENT_EXAMS Status:** **2 / 13 COMPLETED** (`ASM-001`, `ASM-002` DONE).
- **Next Task IDs:** `ASM-003` (Homework linked to Lesson) + `ASM-004` (Exam configuration) + `ASM-005` (Exam question assembly).
- **Next exact action:** Read `TalebSaidi_Antigravity_Prompt_v2_Kit/09_ASSESSMENT_EXAMS/ASM-003__EXECUTE.md` and `ASM-004__EXECUTE.md`.

## Work Performed Up to This Checkpoint
| Epic | Completed Tasks | Key Deliverables | Test Evidence |
|---|---|---|---|
| **01_PRODUCT_DISCOVERY** | PRD-001 .. PRD-008 | Requirements, Personas, Scope freeze, Decisions log | [PRODUCT_DISCOVERY_DECISIONS.md](../PRODUCT_DISCOVERY_DECISIONS.md), [DECISION_LOG.md](../DECISION_LOG.md) |
| **02_FOUNDATION_ARCHITECTURE** | ARC-001 .. ARC-011 | Modular Monolith layout, Common layer, Redis configuration, ArchUnit rules, CI workflow | 5 ArchUnit tests, ApiConventionsTest, RedisConfigTest, ci.yml |
| **03_DATABASE** | DB-001 .. DB-012 | 30 tables, Flyway V001..V014, UUIDv7, Concurrency tests, PG18 audit, Backup/Restore test | 48 database tests across 8 test suites (PG18 + Backup/Restore updated to V014) |
| **04_IDENTITY_SECURITY** | ID-001 .. ID-014 | User, PhoneNormalizer, OtpChallenge, SmsProvider, StudentRegistration, PasswordHash, Auth, JWT, RefreshRotation, DeviceManagement (D-021), RBAC, RateLimiting & OTP Abuse Controls, PasswordRecovery + Notification Event, Comprehensive Security Audit & Hardening | 127 identity/security tests passing + [SECURITY_AUDIT_PHASE04.md](../SECURITY_AUDIT_PHASE04.md) |
| **05_TEACHER_SPACE** | TEN-001 .. TEN-007 | TeacherProfile, TeacherStaff + race test, 7-key StaffPermission catalog & bundles, TeacherScope (`@scope`) + Cross-Tenant Matrix, Teacher team admin + `audit` module (`audit_log`), Quotas (`V007` + `TeacherQuotaGuard`), Bounded `SUPPORT` scope | 75/75 CrossTenantMatrix endpoints + 86 teacherspace tests passing |
| **06_CATALOG_CONTENT** | CAT-001 .. CAT-007 | Course, CourseSection (`V008`), Lesson & LessonAttachment (`V011`, `VideoAssetCatalogGateway`, media READY gate, soft delete), LearningPath (`V009`), Public Catalog search/filter, Strict `ContentPublishingStateMachine`, Fail-Closed Anti-Tampering Content Access (`CAT-007`) | 45 StateMachine unit tests + 16 Lesson domain tests + 3 E2E Lesson/Workflow suites + 18/18 StudentContentAccessApiIntegrationTest |
| **07_MEDIA_VIDEO** | MED-001 .. MED-008 (MVP Complete) | Bunny Stream PoC (`D-027`), `VideoProvider` SPI, Direct Upload (`MED-003`), Webhooks (`MED-004`), Signed Playback (`MED-005`), Progress Heartbeat & Resume (`MED-006`), Dynamic Signed Watermark (`MED-007`), Protected PDF Temporary Signed URLs (`MED-008`) | `MediaVideoPhaseSevenIntegrationTest` (9/9), `LessonProgressHeartbeatTest` (5/5), `VideoWatermarkServiceTest` (4/4), `AttachmentMagicValidatorTest` (5/5), `SignedAttachmentServiceTest` (3/3), `SignedPlaybackAuthorizationApiIntegrationTest` (11/11) |
| **08_ENROLLMENT_LEARNING** | ENR-001 .. ENR-005, LRN-001, LRN-004 (Backend Complete) | Enrollment & `EnrollmentAccessPolicy` (`V012`), Activation Code Batches (`ENR-002`), Atomic Single-Use Code Redemption (`ENR-003`), Printable Encrypted Burn-After-Export CSV/PDF (`ENR-004`), Student Subscription Management + Scoped Search + Revocation + Audit + Notifications (`ENR-005`, `V013`), Lesson Progress (`LRN-001`), Post-Revocation Access Enforcement & Cache/Session Invalidation (`LRN-004`) | `ActiveMediaSessionRevocationTest` (4/4), `PostRevocationAccessEnforcementIntegrationTest` (3/3), `ActivationCodeExportApiIntegrationTest` (3/3), `TeacherEnrollmentManagementApiIntegrationTest` (3/3) |
| **09_ASSESSMENT_EXAMS** | ASM-001, ASM-002 | Question Domain Model (`MCQ_SINGLE`, `MCQ_MULTI`, `TRUE_FALSE`, `ESSAY`, scoring metadata, explanation policy, student projection) + Question Bank CRUD (`V014`, `QUESTION_WRITE`, JSONB tags, optimistic versioning, audit) | `QuestionDomainTest` (8/8), `QuestionBankApiIntegrationTest` (4/4), `CrossTenantMatrixIntegrationTest` (75/75), `Postgres18CompatibilityTest` (V001..V014), 584 total project tests green |

## Exact Resume Instruction
Read `docs/project-control/PROJECT_STATE.md`, `docs/project-control/TASK_LEDGER.csv`, and this `HANDOFF.md`. Verify Git HEAD/status, then execute **ASM-003** (Homework linked to Lesson) + **ASM-004** (Exam configuration). Do not repeat any Task marked DONE.
