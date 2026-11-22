# HANDOFF — Taleb Saidi (منصة طالب صعيدي)

- **Handoff timestamp:** 2026-11-22 13:50 Cairo Time
- **Workspace path:** `D:\elsaidi_ya_3am`
- **App repository path:** `D:\elsaidi_ya_3am\TalebSaidi`
- **Canonical execution kit path:** `D:\elsaidi_ya_3am\TalebSaidi_SpringBoot_Mahmoud_Kit`
- **Antigravity Prompt Kit paths:**
  - `D:\elsaidi_ya_3am\TalebSaidi_Antigravity_Prompt_v2_Kit`
  - `D:\elsaidi_ya_3am\TalebSaidi_Antigravity_Prompt_Kit`
- **Branch:** `main`
- **Git status:** Phase 07 MVP (8/9 DONE) & Phase 08 Backend Enrollment Management (ENR-001..ENR-005 + LRN-001: 6/9 DONE) complete, 561 tests green (V001..V013, 71/71 CrossTenantMatrix, 5/5 ArchUnit), ready for commit.

## Exact Stopping Point
- **Last fully DONE Task IDs:**
  - `ENR-004` (تصدير الأكواد للطباعة CSV/PDF — `D-033`): مخزن مؤقت مشفر بـ `AES-256-GCM` مع `AAD = batchId:teacherId` وحرق فوري بعد التصدير (`EncryptedFileSystemExportStore`) + مولد طباعة نقي `ActivationCodeSheetRenderer` (CSV بـ UTF-8 BOM وحماية `CWE-1236` + PDF 1.4 شبكة 12 كارت/صفحة A4) + نقاط `POST /api/v1/teacher/activation-batches/{batchId}/export` و`POST .../export` للمدرس المالك فقط + `410 GONE ENR-001` عند إعادة التصدير + تدقيق `ACTIVATION_BATCH_EXPORTED` دون تسريب أي أكواد.
  - `ENR-005` (إدارة اشتراكات الطلاب — `D-033`, `V013`): ترحيل `V013__enrollment_management_and_revocation.sql` (حالة `REVOKED` + `status_reason`/`status_changed_by`/`status_changed_at`) + بحث معزول بمساحة المدرس `GET /api/v1/teacher/enrollments` + سبب إلزامي على كل عمليات المنح/التعليق/إعادة التفعيل/السحب/تمديد الصلاحية + حظر فوري للوصول (`403 BIZ-004`) وحظر التحايل بكود جديد بعد `revoke` + سجل `audit_log` + إشعار عربي فوري للطالب عبر `EnrollmentStatusChangedEvent` وموديول `notification`.
- **Phase 07_MEDIA_VIDEO Status:** **8 / 9 COMPLETED (Phase 07 MVP 100% COMPLETE)**.
- **Phase 08_ENROLLMENT_LEARNING Status:** **6 / 9 COMPLETED** (`ENR-001..ENR-005, LRN-001` DONE; `LRN-004` ready to complete Phase 08 backend; `LRN-002` depends on `FE-001`, `LRN-003` depends on `ASM-001`).
- **Next Task IDs:** `LRN-004` (منع مشاركة الوصول بعد إلغاء الاشتراك)، ثم الدخول إلى `Phase 09_ASSESSMENT_EXAMS` (`ASM-001`, `ASM-002`).
- **Next exact action:** Read `TalebSaidi_Antigravity_Prompt_v2_Kit/08_ENROLLMENT_LEARNING/LRN-004__EXECUTE.md`.

## Work Performed Up to This Checkpoint
| Epic | Completed Tasks | Key Deliverables | Test Evidence |
|---|---|---|---|
| **01_PRODUCT_DISCOVERY** | PRD-001 .. PRD-008 | Requirements, Personas, Scope freeze, Decisions log | [PRODUCT_DISCOVERY_DECISIONS.md](../PRODUCT_DISCOVERY_DECISIONS.md), [DECISION_LOG.md](../DECISION_LOG.md) |
| **02_FOUNDATION_ARCHITECTURE** | ARC-001 .. ARC-011 | Modular Monolith layout, Common layer, Redis configuration, ArchUnit rules, CI workflow | 5 ArchUnit tests, ApiConventionsTest, RedisConfigTest, ci.yml |
| **03_DATABASE** | DB-001 .. DB-012 | 30 tables, Flyway V001..V013, UUIDv7, Concurrency tests, PG18 audit, Backup/Restore test | 48 database tests across 8 test suites (PG18 + Backup/Restore updated to V013) |
| **04_IDENTITY_SECURITY** | ID-001 .. ID-014 | User, PhoneNormalizer, OtpChallenge, SmsProvider, StudentRegistration, PasswordHash, Auth, JWT, RefreshRotation, DeviceManagement (D-021), RBAC, RateLimiting & OTP Abuse Controls, PasswordRecovery + Notification Event, Comprehensive Security Audit & Hardening | 127 identity/security tests passing + [SECURITY_AUDIT_PHASE04.md](../SECURITY_AUDIT_PHASE04.md) |
| **05_TEACHER_SPACE** | TEN-001 .. TEN-007 | TeacherProfile, TeacherStaff + race test, 7-key StaffPermission catalog & bundles, TeacherScope (`@scope`) + Cross-Tenant Matrix, Teacher team admin + `audit` module (`audit_log`), Quotas (`V007` + `TeacherQuotaGuard`), Bounded `SUPPORT` scope | 71/71 CrossTenantMatrix endpoints + 86 teacherspace tests passing |
| **06_CATALOG_CONTENT** | CAT-001 .. CAT-007 | Course, CourseSection (`V008`), Lesson & LessonAttachment (`V011`, `VideoAssetCatalogGateway`, media READY gate, soft delete), LearningPath (`V009`), Public Catalog search/filter, Strict `ContentPublishingStateMachine`, Fail-Closed Anti-Tampering Content Access (`CAT-007`) | 45 StateMachine unit tests + 16 Lesson domain tests + 3 E2E Lesson/Workflow suites + 18/18 StudentContentAccessApiIntegrationTest |
| **07_MEDIA_VIDEO** | MED-001 .. MED-008 (MVP Complete) | Bunny Stream PoC (`D-027`), `VideoProvider` SPI, Direct Upload (`MED-003`), Webhooks (`MED-004`), Signed Playback (`MED-005`), Progress Heartbeat & Resume (`MED-006`), Dynamic Signed Watermark (`MED-007`), Protected PDF Temporary Signed URLs (`MED-008`) | `MediaVideoPhaseSevenIntegrationTest` (9/9), `LessonProgressHeartbeatTest` (5/5), `VideoWatermarkServiceTest` (4/4), `AttachmentMagicValidatorTest` (5/5), `SignedAttachmentServiceTest` (3/3), `SignedPlaybackAuthorizationApiIntegrationTest` (11/11) |
| **08_ENROLLMENT_LEARNING** | ENR-001 .. ENR-005, LRN-001 | Enrollment & `EnrollmentAccessPolicy` (`V012`), Activation Code Batches (`ENR-002`), Atomic Single-Use Code Redemption (`ENR-003`), Printable Encrypted Burn-After-Export CSV/PDF (`ENR-004`), Student Subscription Management + Scoped Search + Revocation + Audit + Notifications (`ENR-005`, `V013`), Lesson Progress (`LRN-001`) | `ActivationCodeExportApiIntegrationTest` (3/3), `ActivationCodeSheetRendererTest` (3/3), `EncryptedFileSystemExportStoreTest` (3/3), `TeacherEnrollmentManagementApiIntegrationTest` (3/3), 561 total project tests green |

## Exact Resume Instruction
Read `docs/project-control/PROJECT_STATE.md`, `docs/project-control/TASK_LEDGER.csv`, and this `HANDOFF.md`. Verify Git HEAD/status, then execute **LRN-004** (تطبيق منع مشاركة الوصول بعد إلغاء الاشتراك) or begin Phase 09 (`ASM-001`). Do not repeat any Task marked DONE.
