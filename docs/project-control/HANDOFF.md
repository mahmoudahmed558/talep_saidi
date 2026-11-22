# HANDOFF — Taleb Saidi (منصة طالب صعيدي)

- **Handoff timestamp:** 2026-11-22 02:20 Cairo Time
- **Workspace path:** `D:\elsaidi_ya_3am`
- **App repository path:** `D:\elsaidi_ya_3am\TalebSaidi`
- **Canonical execution kit path:** `D:\elsaidi_ya_3am\TalebSaidi_SpringBoot_Mahmoud_Kit`
- **Antigravity Prompt Kit paths:**
  - `D:\elsaidi_ya_3am\TalebSaidi_Antigravity_Prompt_v2_Kit`
  - `D:\elsaidi_ya_3am\TalebSaidi_Antigravity_Prompt_Kit`
- **Branch:** `main`
- **Git status:** Phase 07 (MED-001..MED-008: 8/9 DONE, Phase 07 MVP 100% COMPLETE!) & Phase 08 (ENR-001..ENR-003 + LRN-001: 4/9 DONE) complete, 542 tests green, ready for commit.

## Exact Stopping Point
- **Last fully DONE Task IDs:**
  - `MED-006` (تنفيذ progress heartbeat واستئناف الدرس — `D-032`): نبضات المشاهدة كل ~30 ثانية مع تقييد `deltaSec <= 60s` لمنع الغش، وتحديث موضع الاستئناف `lastPositionSec` وحساب الثواني الصادقة، وفرض سقف المشاهدات `max_views` المعتمد في `BR-15` ومنع التجاوز بـ `403 Forbidden MED-007`.
  - `MED-007` (تطبيق watermark للمشاهدة — `D-032`): توليد علامة مائية ديناميكية ترتبط بهوية الطالب الحقيقية من الـ Profile دون تسريب الكيانات (الاسم الكامل ورقم الهاتف مقنعاً جزئياً `010****5678`)، وتحريكها كل 20–30 ثانية وتوقيعها بـ `HMAC-SHA256` لضمان تكامل المشغل، وتوثيق صريح بأنها ردع بصري وليست DRM عتادي مشفر للذاكرة، وتضمينها في ترخيص التشغيل `LessonPlaybackView` وبنقطة استعلام مخصصة.
  - `MED-008` (حماية مرفقات PDF بروابط مؤقتة — `D-032`): تخزين خاص للمرفقات الدراسية (`PrivateAttachmentStorage`)، وفحص البايتات السحرية (`AttachmentMagicValidator`) لكشف التزييف MIME Spoofing، وإصدار تذاكر تحميل موقّعة بـ `HMAC-SHA256` صالحة لـ 5 دقائق فقط عبر `POST .../ticket` مع ترويسات أمان مشددة (`Content-Disposition`, `nosniff`, `no-store`) وحظر الروابط المنتهية والمتلاعب بها، وتسجيل حدث التدقيق `MEDIA_EVENT=LESSON_ATTACHMENT_DOWNLOADED`.
- **Phase 06_CATALOG_CONTENT Status:** **7 / 8 COMPLETED** (`CAT-001..CAT-007` DONE).
- **Phase 07_MEDIA_VIDEO Status:** **8 / 9 COMPLETED (Phase 07 MVP 100% COMPLETE)** (`MED-001..MED-008` DONE, only MED-009 M2 remaining).
- **Phase 08_ENROLLMENT_LEARNING Status:** **4 / 9 COMPLETED** (`ENR-001..ENR-003, LRN-001` DONE).
- **Next Task IDs:** `ENR-004` (تصدير الأكواد للطباعة CSV/PDF), `ENR-005` (إدارة دورة حياة اشتراكات الطلاب), `LRN-004` (منع مشاركة الوصول بعد إلغاء الاشتراك).
- **Next exact action:** Read `TalebSaidi_Antigravity_Prompt_v2_Kit/08_ENROLLMENT_LEARNING/ENR-004__EXECUTE.md`.

## Work Performed Up to This Checkpoint
| Epic | Completed Tasks | Key Deliverables | Test Evidence |
|---|---|---|---|
| **01_PRODUCT_DISCOVERY** | PRD-001 .. PRD-008 | Requirements, Personas, Scope freeze, Decisions log | [PRODUCT_DISCOVERY_DECISIONS.md](../PRODUCT_DISCOVERY_DECISIONS.md), [DECISION_LOG.md](../DECISION_LOG.md) |
| **02_FOUNDATION_ARCHITECTURE** | ARC-001 .. ARC-011 | Modular Monolith layout, Common layer, Redis configuration, ArchUnit rules, CI workflow | 5 ArchUnit tests, ApiConventionsTest, RedisConfigTest, ci.yml |
| **03_DATABASE** | DB-001 .. DB-012 | 30 tables, Flyway V001..V012, UUIDv7, Concurrency tests, PG18 audit, Backup/Restore test | 48 database tests across 8 test suites (PG18 + Backup/Restore updated to V012) |
| **04_IDENTITY_SECURITY** | ID-001 .. ID-014 | User, PhoneNormalizer, OtpChallenge, SmsProvider, StudentRegistration, PasswordHash, Auth, JWT, RefreshRotation, DeviceManagement (D-021), RBAC, RateLimiting & OTP Abuse Controls, PasswordRecovery + Notification Event, Comprehensive Security Audit & Hardening | 127 identity/security tests passing + [SECURITY_AUDIT_PHASE04.md](../SECURITY_AUDIT_PHASE04.md) |
| **05_TEACHER_SPACE** | TEN-001 .. TEN-007 | TeacherProfile, TeacherStaff + race test, 7-key StaffPermission catalog & bundles, TeacherScope (`@scope`) + Cross-Tenant Matrix, Teacher team onboarding + `audit` module (`audit_log`), Quotas (`V007` + `TeacherQuotaGuard`), Bounded `SUPPORT` scope | 66/66 CrossTenantMatrix endpoints + 86 teacherspace tests passing |
| **06_CATALOG_CONTENT** | CAT-001 .. CAT-007 | Course, CourseSection (`V008`), Lesson & LessonAttachment (`V011`, `VideoAssetCatalogGateway`, media READY gate, soft delete), LearningPath (`V009`), Public Catalog search/filter, Strict `ContentPublishingStateMachine` (approve != publish, `content_reviews` + `audit_log`), Fail-Closed Anti-Tampering Content Access (`CAT-007`) | 46 StateMachine unit tests + 17 Lesson domain tests + 3 E2E Lesson/Workflow suites + 18/18 StudentContentAccessApiIntegrationTest + 66/66 CrossTenantMatrix |
| **07_MEDIA_VIDEO** | MED-001 .. MED-008 (8 tasks — MVP Complete) | Bunny Stream PoC (`D-027`), `VideoProvider` SPI, Direct Upload (`MED-003`), Webhooks (`MED-004`), Signed Playback (`MED-005`), Progress Heartbeat & Resume (`MED-006`), Dynamic Signed Watermark (`MED-007`), Protected PDF Temporary Signed URLs (`MED-008`) | `MediaVideoPhaseSevenIntegrationTest` (9/9), `LessonProgressHeartbeatTest` (5/5), `VideoWatermarkServiceTest` (4/4), `AttachmentMagicValidatorTest` (5/5), `SignedAttachmentServiceTest` (3/3), `SignedPlaybackAuthorizationApiIntegrationTest` (11/11) |
| **08_ENROLLMENT_LEARNING** | ENR-001 .. ENR-003, LRN-001 | Enrollment & `EnrollmentAccessPolicy` (`V012`), Activation Code Batches (`ENR-002`), Atomic Single-Use Code Redemption (`ENR-003`), Lesson Progress (`LRN-001`, 60% completion rule, resume position, single source of truth) | 10-thread concurrency redemption test + 5-thread concurrent progress upsert test + 32 unit/integration tests (542 total project tests green) |

## Exact Resume Instruction
Read `AGENTS.md`, `docs/project-control/PROJECT_STATE.md`, `docs/project-control/TASK_LEDGER.csv`, and this `HANDOFF.md`. Verify Git HEAD/status, then execute **ENR-004** (تصدير الأكواد للطباعة والتوزيع) or **ENR-005** / **LRN-004**. Do not repeat any Task marked DONE.
