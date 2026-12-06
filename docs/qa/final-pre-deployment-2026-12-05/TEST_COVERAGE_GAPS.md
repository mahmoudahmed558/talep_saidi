# TEST_COVERAGE_GAPS — Phase 2 (Wave B)

- **Run ID:** `QA-20261205-001`
- **Commit audited:** `075c6306b49beafaaf06180e2453633a80ea3962` (`main`)
- **Generated:** 2026-12-06 (Africa/Cairo)

---

## 1. Extracted Codebase Inventory Summary

| Artifact | Extracted Count | Output File |
|---|---:|---|
| Spring `@RestController` classes | **50** | `ENDPOINT_INVENTORY.csv` |
| REST API Endpoints (`@Get/@Post/@Put/@Patch/@Delete`) | **265** (254 test-referenced, **11** flagged `GAP_NEEDS_DIRECT_TEST`) | `ENDPOINT_INVENTORY.csv` |
| React Router Routes (`frontend/src/App.tsx`) | **71** (incl. 1 catch-all `*`) | `ROUTE_INVENTORY.csv` |
| Roles & Moderator Permission Scopes | **12** (5 Roles + 7 `StaffPermission` + Owner-Only Boundary) | `ROLE_PERMISSION_INVENTORY.csv` |
| Business Rules & Key Decisions (`BR-01..15`, `D-005/012/017/018`) | **19** | `BUSINESS_RULE_TRACEABILITY.csv` |
| `ErrorCode.java` Enum Entries | **110** | Verified by `wave2` & `wave8` parity tests |
| Flyway Migrations (`V001..V021`) | **21** (`V001__identity.sql` → `V021__admin_command_center_and_broadcasts.sql`) | Verified by `Postgres18CompatibilityTest` & `Wave08(J12)` |
| Existing Backend Test Classes (`src/test/java`) | **125** (run in CI via `./mvnw -B verify` on `push`/`PR`) | Phase 3 full re-run |
| Existing Frontend Test Files (`frontend/src/test`) | **16** (run in CI via `npm test`) | Phase 3 full re-run |
| Existing Real-Browser E2E Specs (Playwright) | **0** | **GAP-01 (Closed in Phase 4)** |

---

## 2. State Machines Inventory (All 7 Core State Machines)

| # | State Machine | States in Code / DB | Allowed Transitions | Forbidden / Guarded Transitions to Verify |
|---|---|---|---|---|
| **SM-1** | Content Review & Publishing (Course / Lesson / LearningPath) | `DRAFT`, `PENDING_REVIEW`, `APPROVED`, `REJECTED`, `PUBLISHED`, `ARCHIVED` (+ `courses.admin_suspended_at`) | `DRAFT → PENDING_REVIEW` (Teacher/Mod `CONTENT_WRITE`), `PENDING_REVIEW → APPROVED / REJECTED(reason)` (Teacher owner), `APPROVED → PUBLISHED` (Teacher owner), `DRAFT → PUBLISHED` (`direct-publish` Teacher owner ONLY), `PUBLISHED → ARCHIVED` (Teacher owner), Emergency suspend/unsuspend (Super Admin) | Moderator NEVER approves/publishes/direct-publishes/archives (`403`, `BR-02`); `VIDEO` lesson without `READY` video cannot publish (`409 CAT-012`); `READING` without content/attachment cannot publish; Teacher cannot unsuspend admin-suspended course (`403 ADM-007`) |
| **SM-2** | Enrollment & Activation Codes | Code: `ACTIVE`, `REDEEMED`, `EXPIRED`, `REVOKED`; Enrollment: `ACTIVE`, `EXPIRED`, `REVOKED`, `SUSPENDED` | Code `ACTIVE → REDEEMED` (atomic once, `BR-05`), `ACTIVE → REVOKED`; Enrollment `ACTIVE → REVOKED/EXPIRED` | Second redemption → `409 BIZ-002`; revoked/expired enrollment immediately loses playback/PDF/exam access (`LRN-004`) |
| **SM-3** | Video Asset Lifecycle | `UPLOADING`, `PROCESSING`, `READY`, `FAILED`, `CANCELED`, `ARCHIVED` (`V018`) | `UPLOADING → PROCESSING → READY / FAILED`; `UPLOADING/FAILED → UPLOADING` (retry); `UPLOADING/PROCESSING → CANCELED`; `READY → ARCHIVED` | Playback blocked before `READY`; spoofed container rejected; duplicate/out-of-order webhook idempotent; cross-tenant link blocked (`404/403`) |
| **SM-4** | Exam / Homework Lifecycle | `DRAFT`, `PUBLISHED`, `CLOSED`, `ARCHIVED` | `DRAFT → PUBLISHED` (freezes snapshot `BR-07`), `PUBLISHED → CLOSED`, `CLOSED/PUBLISHED → ARCHIVED`; Teacher owner `release-results` (`MANUAL` policy) | Editing frozen snapshot blocked by API + DB trigger `trg_exam_questions_frozen`; Moderator `EXAM_DRAFT` cannot publish/close/archive/release (`403`) |
| **SM-5** | Exam Attempt Lifecycle | `IN_PROGRESS`, `SUBMITTED`, `AUTO_SUBMITTED`, `PENDING_MANUAL`, `GRADED` | `start → IN_PROGRESS` (idempotent), `IN_PROGRESS → SUBMITTED / AUTO_SUBMITTED` → `PENDING_MANUAL` (if essay) or `GRADED` | 2nd concurrent `IN_PROGRESS` (`409 ASM-008`); >`maxAttempts` (`403 ASM-009`); late autosave >`deadline+5s` (`400 BIZ-007`); stale `clientSeq` ignored; reopening submitted attempt blocked |
| **SM-6** | Grading & Result Disclosure | Auto (`MCQ`/`TF`) + Essay (`PENDING_MANUAL → GRADED`) + Owner `adjust-score`; Policies: `IMMEDIATE / AFTER_CLOSE / MANUAL`, `AnswerRevealPolicy`, `ScoreAggregationPolicy (FIRST/HIGHEST/LATEST)` | `PENDING_MANUAL → GRADED` (Teacher or Mod `ESSAY_GRADE`), `GRADED → GRADED` (`adjust-score` Teacher owner ONLY + mandatory reason + optimistic version) | Zero `isCorrect`/`explanation`/`awardedScore` in JSON before policy (`BR-11`); Moderator blocked from `adjust-score` (`403`, `BR-12`); `PENDING_MANUAL` never counted as fail; multi-attempt student deduplicated to 1 official row (`BR-14`) |
| **SM-7** | Account, Device & Session Lifecycle | User: `PENDING_OTP`, `ACTIVE`, `SUSPENDED`, `LOCKED`, `DELETED/ANONYMIZED`; Refresh token rotation + Single Active Session (`D-013/D-021`) | `REGISTER → PENDING_OTP → ACTIVE`; login evicts old student session; refresh rotates token (reuse revokes chain); suspend/self-delete (`D-012`) revokes all tokens immediately | Reusing rotated refresh token fails (`401`); suspended teacher's old JWT immediately gets `401`; deleted student cannot re-login or refresh; last `SUPER_ADMIN` cannot be suspended/deleted (`409 ADM-005`) |

---

## 3. Mapping Wave 08 Journeys (12) ↔ Pre-Deployment Pack Journeys (`RJ-01..RJ-12`)

| Pack Journey | Wave 08 Backend Equivalent | Existing Coverage | Remaining Gap for Phases 4–6 |
|---|---|---|---|
| `RJ-01` (Super Admin Teacher Setup) | Wave08 Journey 1 + Wave07 | Backend API + Vitest | Real browser E2E (`SUPER_ADMIN_A` → `TEACHER_OWNER_A`/`B` + suspension session eviction) |
| `RJ-02` (Teacher Content Prep) | Wave08 Journeys 2, 3, 7 | Backend API + Vitest | Real browser E2E (`VIDEO` + `READING` + `MIXED` + PDF + thumbnail + validation) |
| `RJ-03` (Moderator Review & 7 Perms) | Wave08 Journeys 4, 5, 6 + Wave03 | Backend API + Vitest | Real browser E2E across separate contexts + live permission revocation via `focus`/`visibilitychange` |
| `RJ-04` (Owner Direct Publish) | Wave08 Journey 2 + Wave04 | Backend API + Vitest | Real browser E2E + Moderator `403` check |
| `RJ-05` (Activation Codes & Enrollment) | Wave08 Journey 3 + Concurrency | Backend API + Vitest | Real browser E2E + concurrent race re-verification |
| `RJ-06` (Student Learning & Revocation) | Wave08 Journeys 2, 3, 8 + Wave04 | Backend API + Vitest | Real browser E2E (Storefront → Video/Heartbeat/Resume → Reading → Signed PDF → Offline → Revocation) |
| `RJ-07` (Exam Wizard & Freeze) | Wave08 Journey 7 + Wave05 | Backend API + Vitest | Real browser E2E (3-step Wizard, Question Group, Freeze, Question Bank post-publish mutation check) |
| `RJ-08` (Student Exam + Offline + Ordering) | Wave08 Journey 11 + ExamRunner | Backend API + Vitest | Real browser E2E (Reload, 2nd Tab duplicate start, Offline queue replay, reverse `clientSeq`, double submit) |
| `RJ-09` (Essay Grading & Disclosure) | Wave01 + Wave05 + ManualGrading | Backend API + Vitest | Real browser E2E (Mod `ESSAY_GRADE` grades, Mod w/o perm blocked, Teacher adjusts score w/ reason, Student views) |
| `RJ-10` (Reports & Official Scores) | Wave08 Journey 9 + Wave01/05 | Backend API + Vitest | Real browser E2E (`FIRST`/`HIGHEST`/`LATEST`, deduplicated student row, `PENDING_MANUAL` not fail) |
| `RJ-11` (Support Portal & PII Masking) | AdminAndSupport + CrossTenant | Backend API + Vitest | Real browser E2E (Support searches masked student, blocked on Teacher, mandatory reason + Audit check by Admin) |
| `RJ-12` (Admin Governance & D-012 Delete) | Wave08 Journey 1 + Wave07 + Law151 | Backend API + Vitest | Real browser E2E (Quota under-usage block, Lookup in-use delete block, Emergency suspend, Broadcast, `D-012` self-delete) |

---

## 4. Explicit Coverage & Environment Gaps Identified in Phase 2

| Gap ID | Severity | Description | Planned Resolution |
|---|---|---|---|
| **GAP-01** | **High (Gate Blocker)** | **Zero Real-Browser E2E tests** (`Playwright` not installed; all 71 routes only tested via mocked Vitest or MockMvc). | Phase 4: Install `@playwright/test` in `frontend/package.json` `devDependencies` ONLY, run real Chromium browser E2E for `RJ-01..RJ-12` + responsive `1440/1280/768/390/360` + RTL + Modal/Drawer + zero console errors. |
| **GAP-02** | **Medium (Infra Compatibility)** | **Testcontainers `1.20.4` vs Docker Engine `29.8.2` API mismatch (`HTTP 400`):** Docker Engine 29+ dropped legacy Docker API `<1.44` used by Testcontainers `1.20.4`'s docker-java client, so `Postgres18TestServer.isDockerAvailable()` returned `false` even with Docker Desktop running. | Document in `DEFECTS_REGISTER.csv` (Infra/Test-tooling finding) + verify `DOCKER_API_VERSION=1.44` / run dedicated isolated Docker containers `taleb-qa-pg18` (`:5544`) and `taleb-qa-redis` (`:6379`) so real PostgreSQL 18 + Redis 7 run cleanly! |
| **GAP-03** | **Medium (Endpoint Coverage)** | **11 of 265 REST endpoints** had no direct literal URL match in backend tests (`CatalogSectionController` `/hide` & `/move`, `AdminBroadcastController` `/retry`, `PublicMediaController` `/videos/{id}/stream` literal string, and legacy `/api/v1/courses/{id}/lessons/...` non-`/student` aliases on `StudentCourseController`). | Phase 5: Add explicit positive + negative RBAC/IDOR checks covering these endpoints in `ENDPOINT_RBAC_MATRIX.csv`. |
| **GAP-04** | **External Dependency (Decision C)** | **Bunny Stream Live CDN Sandbox expired (14-day trial ended):** Live TUS upload, real CDN HLS token auth, real Bunny webhook delivery, and Egypt 4G playback cannot run without Sandbox keys. | Recorded honestly as **`BLOCKED - EXTERNAL PROVIDER SANDBOX REQUIRED`** per Master Prompt §4.3 & §11. Bunny adapter contract (`BunnyStreamVideoProviderHttpMockTest`) and local/mock video pipelines are fully tested; final Go/No-Go separates Application Readiness from Live CDN Cutover. |
| **GAP-05** | **Medium (Performance / Load)** | **k6 load tests (`loadtest-catalog.mjs`, `loadtest-exam.mjs`, `loadtest-video.mjs`)** not yet executed against current `075c630` build on isolated QA stack. | Phase 6: Check k6 availability and execute controlled smoke + moderate load against QA stack, reporting p50/p95/p99 vs `SLO_AND_ERROR_BUDGET_POLICY.md`. |
| **GAP-06** | **Low (Cross-Browser)** | Only Chromium/Edge is guaranteed on Windows; WebKit/Safari real-device testing cannot be claimed from Chromium UA emulation. | Phase 4: Run Chromium (+ Firefox if installed by Playwright); mark real Safari/iOS WebKit honestly as `NOT_RUN / NOT_AVAILABLE_ON_WINDOWS`. |
