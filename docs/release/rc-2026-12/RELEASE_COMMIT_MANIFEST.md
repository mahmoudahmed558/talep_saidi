# RELEASE_COMMIT_MANIFEST — `release/rc-2026-12`

- **Branch:** `release/rc-2026-12`
- **Base (`origin/main`):** `a50aa6cc25570724aba98db1a1f56ffc2c48defa`
- **Final RC HEAD SHA:** `02c4e9a4980109206de055e7cec16eb9ab84ef75`
- **Total Commits Pushed on `release/rc-2026-12` ahead of `origin/main`:** `19` (`16` prior unpushed Wave 01–08 commits + `3` new RC commits)
- **Owner-Protected Local Files Excluded From All Commits:**
  - `run-local.ps1` (untouched, remains local modified only)
  - `src/main/resources/application-local.yml` (untouched, remains local modified only)

---

## 1. The 16 Prior Unpushed Commits Preserved (`a50aa6cc..075c6306`)

| # | Commit SHA | Date | Subject |
|---:|---|---|---|
| 1 | `bd6d444c89190872002ca48ec211ec83952d253a` | 2026-11-27 | `fix(security,integrity): complete Repair Wave 01 answer-leak guard, moderator scope contract, V017 staff permissions, and report deduplication` |
| 2 | `a61a20d3171e2ce869111a3f2b4e5f679d3c075a` | 2026-11-27 | `docs(repair): add Wave 00 baseline and Wave 01 security handoff & traceability` |
| 3 | `3009695d30fe19da03333f3b64a69e2c7a06c441` | 2026-11-27 | `fix(core,ui): complete Repair Wave 02 auto-slug, 85 Arabic error codes, Modal/Drawer focus lifecycle, ExamResultPolicy contract, and contact info` |
| 4 | `bc48d0eac3e030147ea68401f9e40f43210c3981` | 2026-11-27 | `docs(repair): add Wave 02 core blockers handoff and update traceability` |
| 5 | `ee8f4ca34923395069c62f38b76e9d50d51e9397` | 2026-11-28 | `feat(wave-03): complete 7-permission Moderator workspace, live scope refresh, and RBAC matrix tests (ISS-09B)` |
| 6 | `20cf4bb0d4a006f1e4d73cea6c9c7ea6be1646a4` | 2026-11-28 | `docs(wave-03): add Wave 03 Moderator handoff report and mark ISS-09B VERIFIED` |
| 7 | `33ae629fb818c23546d803b47a29e629193c4f83` | 2026-12-01 | `feat(wave-04): real local video upload/HTTP 206 Range streaming, multipart PDF, avatars/covers/restricted images, reading lessons & owner direct publish (ISS-05B, ISS-08, ISS-11.2, ISS-11.3)` |
| 8 | `8c478e24fc5726815ea21fbf0e5c8ea708691244` | 2026-12-01 | `docs(wave-04): add Wave 04 media/uploads/images handoff report and mark ISS-05B, ISS-08, ISS-11.2, ISS-11.3 VERIFIED` |
| 9 | `d1b06cc0b322d607a2373431d69892bc337491d3` | 2026-12-01 | `feat(wave-05): separated assessment policies, 3-step wizard, lesson homework linking, canonical official scoring & grouped results (ISS-07A-2)` |
| 10 | `ff0d99fa2809f05eaa1a82cd2340ab05acf58442` | 2026-12-01 | `docs(wave-05): add Wave 05 assessments handoff report and mark ISS-07A-2 VERIFIED` |
| 11 | `fc35ad922392441d7248e1e0e77138a5a8f66550` | 2026-12-01 | `feat(wave-06): question groups, atomic idempotent batch create & smart question extraction with staging review (ISS-06)` |
| 12 | `51b5e4dfacf590c22f833edea0096f1992a9ee39` | 2026-12-01 | `docs(wave-06): add Wave 06 question import handoff report and mark ISS-06 VERIFIED` |
| 13 | `6d1d04d4b89bc0ee1de6cce909c90f2068215c0d` | 2026-12-02 | `feat(wave-07): complete 9-module Super Admin Command Center, broadcasts, emergency course oversight & masked audit CSV (ISS-01)` |
| 14 | `d0449b1d0a7c398433bf2b115d89db5faa8d5368` | 2026-12-02 | `docs(wave-07): add Wave 07 Super Admin Command Center handoff and mark ISS-01 VERIFIED` |
| 15 | `73667ec5ee20fe40d738020054f1cdf03a447994` | 2026-12-02 | `test(wave-08): add 12-journey E2E release gate & align full 865-test backend/frontend regression suite (ISS-REL)` |
| 16 | `075c6306b49beafaaf06180e2453633a80ea3962` | 2026-12-02 | `docs(wave-08): publish final repair verification report and close 18/18 VERIFIED` |

---

## 2. The 3 New Release Candidate Commits (`075c6306..02c4e9a4`)

### Commit 1 (`fix`) — `515d0f44fe6915951be3c717b02feb686f232dec`
**Message:** `fix(qa): resolve Phase 7 pre-deployment audit defects (DEF-001..DEF-006)` (`17` files, `+320 / -47`)
- `src/main/java/com/elsaidi/TalebSaidi/catalog/application/SignedAttachmentService.java`
- `src/main/java/com/elsaidi/TalebSaidi/common/exception/GlobalExceptionHandler.java`
- `src/main/java/com/elsaidi/TalebSaidi/common/observability/MaskedJsonLogLayout.java`
- `src/main/java/com/elsaidi/TalebSaidi/common/security/AuthRateLimitFilter.java`
- `src/main/java/com/elsaidi/TalebSaidi/common/security/RateLimitStore.java`
- `src/main/java/com/elsaidi/TalebSaidi/identity/infrastructure/sms/HttpSmsProvider.java`
- `src/main/java/com/elsaidi/TalebSaidi/platform/application/AdminBroadcastService.java`
- `src/test/java/com/elsaidi/TalebSaidi/catalog/application/SignedAttachmentServiceTest.java`
- `src/test/java/com/elsaidi/TalebSaidi/common/testsupport/RedisTestServer.java`
- `src/test/java/com/elsaidi/TalebSaidi/identity/api/AuthenticationApiIntegrationTest.java`
- `src/test/java/com/elsaidi/TalebSaidi/identity/api/DeviceAndActiveSessionIntegrationTest.java`
- `src/test/java/com/elsaidi/TalebSaidi/identity/api/RateLimitingAndOtpAbuseIntegrationTest.java`
- `src/test/java/com/elsaidi/TalebSaidi/quality/ApiContractAndSecurityHardeningIntegrationTest.java`
- `src/test/java/com/elsaidi/TalebSaidi/quality/Wave07SuperAdminCommandCenterIntegrationTest.java`
- `src/test/resources/config/application.yml`
- `.gitleaksignore` *(2 exact verified false-positive fingerprints from commit `33ae629`)*
- `.github/workflows/ci.yml` *(adds `'release/**'` to `on.push.branches` ONLY; `cd.yml` untouched)*

### Commit 2 (`test`) — `bded538735cd7c2ce1320f2e0249ae01e58d03c4`
**Message:** `test(e2e): add Playwright Chromium role-journey suite with env-driven QA_TEST_PASSWORD` (`6` files, `+1001`)
- `frontend/package.json` (`@playwright/test` in `devDependencies` ONLY)
- `frontend/package-lock.json`
- `frontend/playwright.config.ts`
- `frontend/e2e/role-journeys.pw.ts` (strictly requires `process.env.QA_TEST_PASSWORD`, fails fast if missing)
- `.env.qa.example` (placeholder-only QA env template)
- `.gitignore` (explicit `.env.qa`, `!.env.qa.example`, and raw QA artifact exclusions)

### Commit 3 (`docs(qa)`) — `02c4e9a4980109206de055e7cec16eb9ab84ef75`
**Message:** `docs(qa): add Final Pre-Deployment Audit reports, RBAC matrices, and QA harness` (`28` files, `+2135`)
- 13 Mandatory Audit Deliverables + 3 Supporting Inventories under `docs/qa/final-pre-deployment-2026-12-05/`:
  - `FINAL_PRE_DEPLOYMENT_AUDIT_REPORT.md`, `GO_NO_GO_DECISION.md`, `EVIDENCE_INDEX.md`, `TEST_RUN_METADATA.md`, `REPRODUCTION_STEPS.md`, `GIT_DIFF_SUMMARY.md`, `TEST_COVERAGE_GAPS.md`, `ENVIRONMENT_SAFETY_CHECK.md`
  - `ROLE_JOURNEY_RESULTS.csv`, `ROLE_PERMISSION_MATRIX.csv`, `ENDPOINT_RBAC_MATRIX.csv`, `ROUTE_INVENTORY.csv`, `BUSINESS_RULE_TRACEABILITY.csv`, `DEFECTS_REGISTER.csv`, `ENDPOINT_INVENTORY.csv`, `ROLE_PERMISSION_INVENTORY.csv`
- `docs/qa/final-pre-deployment-2026-12-05/qa-harness/QA_PERSONAS_FIXTURES.md` & `seed_qa_personas.sql` (sanitized; zero hardcoded passwords)
- 10 lightweight sanitized JSON summary artifacts (`phase5-live-probe.json`, `phase6-dr-drill.json`, `phase6-live-concurrency-races.json`, `phase6-slo-benchmark.json`, `phase7-live-defect-retest.json`, `phase7-security-probe.json`, `vitest-report.json`, `frontend-vitest.json`, `journey-metrics.json`, `playwright-report.json`).

---

## 3. Excluded Raw Artifacts (Preserved Locally / External QA Archive — NOT Deleted)

| Artifact Category | Pattern Excluded in `.gitignore` | Retained On Disk? | SHA-256 Registry |
|---|---|---|---|
| Raw Surefire XML reports (`256` files, `13.4 MB`) | `docs/qa/**/evidence/backend/surefire/`, `docs/qa/**/evidence/**/TEST-*.xml` | **YES** | `docs/qa/final-pre-deployment-2026-12-05/EVIDENCE_INDEX.md` |
| PostgreSQL QA Backup Dumps (`2` files, `366 KB`) | `docs/qa/**/*.dump` | **YES** | `EV-004`, `EV-020` in `EVIDENCE_INDEX.md` |
| Playwright Browser Screenshots (`20` PNGs, `2.16 MB`) & Traces | `docs/qa/**/evidence/frontend/browser/screenshots/`, `traces/` | **YES** | `EV-012` in `EVIDENCE_INDEX.md` |
| Raw Console Logs (`12` `.log` files, `448 KB`) | `*.log` | **YES** | `EV-005..EV-027` in `EVIDENCE_INDEX.md` |
| Local QA Env Secrets File (if created locally) | `.env.qa` | Local only | Never committed |
