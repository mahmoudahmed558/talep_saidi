# HANDOFF — Taleb Saidi (منصة طالب صعيدي)

- **Handoff timestamp:** 2026-11-21 22:50 Cairo Time
- **Workspace path:** `D:\elsaidi_ya_3am`
- **App repository path:** `D:\elsaidi_ya_3am\TalebSaidi`
- **Canonical execution kit path:** `D:\elsaidi_ya_3am\TalebSaidi_SpringBoot_Mahmoud_Kit`
- **Antigravity Prompt Kit paths:**
  - `D:\elsaidi_ya_3am\TalebSaidi_Antigravity_Prompt_v2_Kit`
  - `D:\elsaidi_ya_3am\TalebSaidi_Antigravity_Prompt_Kit`
- **Branch:** `main`
- **Git status:** Phase 07 (MED-001..MED-005: 5/9 DONE) & Phase 08 (ENR-001..ENR-002: 2/9 DONE) complete, 510 tests green, ready for commit.

## Exact Stopping Point
- **Last fully DONE Task IDs:**
  - `MED-005` (تنفيذ signed playback authorization — `D-030`): إصدار روابط تشغيل HLS موقعة قصيرة العمر فقط للمخولين بعد فحص النشر (`BR-01`) والاشتراك أو المعاينة المجانية (`ENR-001`) والجلسة النشطة (`BR-04/D-013`) والجهاز المقيد (`D-021`) وجاهزية الفيديو (`READY`) مع `Cache-Control: no-store` وحجب كامل للتوكن من السجلات وإثبات انتهاء الصلاحية والتلاعب.
  - `ENR-002` (توليد دفعات أكواد التفعيل — `D-030`): توليد دفعات أكواد بـ 80-bit CSPRNG entropy (`XXXX-XXXX-XXXX-XXXX`) مع تخزين `HMAC-SHA256` فقط (`CHAR(64)`)، وعرض الأكواد مرة واحدة فقط عند الإنشاء وعدم إعادتها مطلقاً في أي استعلام GET أو سجل أو تدقيق، مع حصر الصلاحية في المالك `TEACHER` فقط (`BR-02`).
- **Phase 06_CATALOG_CONTENT Status:** **7 / 8 COMPLETED** (`CAT-001..CAT-007` DONE).
- **Phase 07_MEDIA_VIDEO Status:** **5 / 9 COMPLETED** (`MED-001..MED-005` DONE).
- **Phase 08_ENROLLMENT_LEARNING Status:** **2 / 9 COMPLETED** (`ENR-001..ENR-002` DONE).
- **Next Task IDs:** `ENR-003` (تفعيل كود ذريًا مرة واحدة تحت التزامن) يليه `ENR-004` (تصدير الأكواد للطباعة) أو `MED-008` (حماية مرفقات PDF بروابط مؤقتة) و`LRN-001` (Lesson Progress).
- **Next exact action:** Read `TalebSaidi_Antigravity_Prompt_v2_Kit/08_ENROLLMENT_LEARNING/ENR-003__EXECUTE.md`.

## Work Performed Up to This Checkpoint
| Epic | Completed Tasks | Key Deliverables | Test Evidence |
|---|---|---|---|
| **01_PRODUCT_DISCOVERY** | PRD-001 .. PRD-008 | Requirements, Personas, Scope freeze, Decisions log | [PRODUCT_DISCOVERY_DECISIONS.md](../PRODUCT_DISCOVERY_DECISIONS.md), [DECISION_LOG.md](../DECISION_LOG.md) |
| **02_FOUNDATION_ARCHITECTURE** | ARC-001 .. ARC-011 | Modular Monolith layout, Common layer, Redis configuration, ArchUnit rules, CI workflow | 5 ArchUnit tests, ApiConventionsTest, RedisConfigTest, ci.yml |
| **03_DATABASE** | DB-001 .. DB-012 | 30 tables, Flyway V001..V012, UUIDv7, Concurrency tests, PG18 audit, Backup/Restore test | 48 database tests across 8 test suites (PG18 + Backup/Restore updated to V012) |
| **04_IDENTITY_SECURITY** | ID-001 .. ID-014 | User, PhoneNormalizer, OtpChallenge, SmsProvider, StudentRegistration, PasswordHash, Auth, JWT, RefreshRotation, DeviceManagement (D-021), RBAC, RateLimiting & OTP Abuse Controls, PasswordRecovery + Notification Event, Comprehensive Security Audit & Hardening | 127 identity/security tests passing + [SECURITY_AUDIT_PHASE04.md](../SECURITY_AUDIT_PHASE04.md) |
| **05_TEACHER_SPACE** | TEN-001 .. TEN-007 | TeacherProfile, TeacherStaff + race test, 7-key StaffPermission catalog & bundles, TeacherScope (`@scope`) + Cross-Tenant Matrix, Teacher team onboarding + `audit` module (`audit_log`), Quotas (`V007` + `TeacherQuotaGuard`), Bounded `SUPPORT` scope | 66/66 CrossTenantMatrix endpoints + 86 teacherspace tests passing |
| **06_CATALOG_CONTENT** | CAT-001 .. CAT-007 | Course, CourseSection (`V008`), Lesson & LessonAttachment (`V011`, `VideoAssetCatalogGateway`, media READY gate, soft delete), LearningPath (`V009`), Public Catalog search/filter, Strict `ContentPublishingStateMachine` (approve != publish, `content_reviews` + `audit_log`), Fail-Closed Anti-Tampering Content Access (`CAT-007`) | 46 StateMachine unit tests + 17 Lesson domain tests + 3 E2E Lesson/Workflow suites + 18/18 StudentContentAccessApiIntegrationTest + 66/66 CrossTenantMatrix |
| **07_MEDIA_VIDEO** | MED-001 .. MED-005 | Live Bunny Stream PoC + ADR-006 (`D-027`), Vendor-agnostic `VideoProvider` SPI, `BunnyStreamVideoProvider` & `MockVideoProvider`, ArchUnit isolation, Direct Upload API (`MED-003`), Webhook processing & HMAC-SHA256 safety net (`MED-004`), Signed Playback Authorization (`MED-005`) | 5 SignedPlaybackTokenAndServiceTest + 11 SignedPlaybackAuthorizationApiIntegrationTest + 62 prior Media/Webhook tests PASS |
| **08_ENROLLMENT_LEARNING** | ENR-001 .. ENR-002 | Enrollment aggregate, lifecycle, optimistic locking (`V012`), Fail-Closed `EnrollmentAccessPolicy`, Student & Teacher enrollment APIs, Cryptographic Activation Code Batches (`ENR-002`, 80-bit entropy, HMAC-SHA256 only, one-time display) | 10 EnrollmentDomainTest + 10 EnrollmentAccessPolicyTest + 6/6 StudentAndTeacherEnrollmentApiIntegrationTest + 5 ActivationCodeBatchDomainTest + 1 ActivationCodeBatchApiIntegrationTest (510 total project tests green) |

## Exact Resume Instruction
Read `AGENTS.md`, `docs/project-control/PROJECT_STATE.md`, `docs/project-control/TASK_LEDGER.csv`, and this `HANDOFF.md`. Verify Git HEAD/status, then execute **ENR-003** (تفعيل كود ذريًا مرة واحدة تحت التزامن), followed by **ENR-004** (تصدير الأكواد للطباعة) / **LRN-001** (Lesson Progress) / **MED-008** (حماية مرفقات PDF بروابط مؤقتة). Do not repeat any Task marked DONE.
