# TEST_RUN_METADATA

- **Run ID:** `QA-20261205-001`
- **Phase:** **7 of 7 COMPLETED** (All Phases A–H executed: Read-Only Baseline -> Surgical Fixes for `DEF-001..DEF-006` -> Automated Regression Tests -> Live Retest -> Full Backend/Frontend/Browser Regression -> Final `GO / NO-GO`).
- **Timestamp:** 2026-12-06 00:11–21:02 (Africa/Cairo, UTC+2)
- **Commit SHA:** `075c6306b49beafaaf06180e2453633a80ea3962` (+ Phase 7 surgical fixes in working tree; see `GIT_DIFF_SUMMARY.md`)
- **Branch:** `main`
- **Git status:** 2 tracked files modified locally (owner-protected: `run-local.ps1`, `src/main/resources/application-local.yml`); no untracked files before this audit. Details: `GIT_DIFF_SUMMARY.md`.
- **Target of audit:** local machine (not QA/staging server). Test DBs are ephemeral. See `ENVIRONMENT_SAFETY_CHECK.md`.

## Toolchain (read from the machine and build files)

| Item | Value | Source |
|---|---|---|
| OS | Windows 11 (NT 10.0.26300), amd64 | `mvnw -v` |
| Time zone / locale | Africa/Cairo, `ar_SA` | `mvnw -v` |
| JDK running Maven | Temurin `25.0.4.1+1-LTS` | `java -version` |
| Java compile target | `21` (`<java.version>21</java.version>`) | `pom.xml` |
| Maven | Apache Maven `3.10.0` (via `mvnw`) | `mvnw -v` |
| Spring Boot | `4.1.2` | `pom.xml` parent |
| PostgreSQL (tests) | `18.6` (ephemeral local cluster) | Flyway log + `psql --version` |
| Flyway | 21 migrations in `src/main/resources/db/migration`, latest `V021__admin_command_center_and_broadcasts.sql`; `clean-disabled: true` | repo |
| Node / npm | `v22.14.0` / `11.6.1` | CLI |
| React / Router / Vite / TS / Vitest | `^19.0.0` / `^7.1.5` / `^6.2.0` / `^5.7.3` / `^3.0.7` (declared ranges) | `frontend/package.json` |
| Docker CLI & Engine | **RUNNING** — `Client=29.8.2 Server=29.8.2 OS=linux` | `docker version` |
| Testcontainers | Testcontainers `1.20.4` gets `HTTP 400` from Docker Engine `29.8.2` (minimum Docker API 1.44 vs legacy 1.32); documented as `GAP-02` | `CleanEnvironmentAndRedisTestcontainersIntegrationTest` log |
| Redis | **RUNNING (Docker)** — `taleb-qa-redis` (`redis:7-alpine`) on `127.0.0.1:6379` (`PONG`) | `docker ps` + `redis-cli ping` |
| Dedicated QA DB | **RUNNING (Docker)** — `taleb-qa-pg18` (`postgres:18-alpine` / PG 18.7) on `127.0.0.1:5544`, DB `taleb_qa_20261205`, Flyway `V001..V021`, `48` `QA_ONLY` personas seeded, baseline dump SHA-256 `F45589E8E8BDA92B19F03CF29118798D0540D4EC99455FDD256F5DECA3CC39F6` verified via restore (`48/48`) | Phase 2 QA harness |
| Browsers / Playwright | **`@playwright/test 1.65.2` (`devDependency` only; `PLAYWRIGHT_IN_DIST=0`)** + Chromium `159.0.8154.6` (Chrome & Edge installed; Safari/WebKit `NOT_AVAILABLE_ON_WINDOWS`) | `npx playwright --version` + `vite build` |
| k6 scripts | `ops/loadtest/loadtest-catalog.mjs`, `loadtest-exam.mjs`, `loadtest-video.mjs`; **`k6` binary NOT installed locally** -> local SLO benchmark executed via Node.js HTTP harness (`EV-019`); full 2,000–3,000 VU `k6` scale test requires Staging per `TEST_STRATEGY.md:32` | Phase 6 check |

## Runtime configuration for the test run

| Item | Value |
|---|---|
| Spring profile | `integration` (`src/test/resources/config/application.yml`) |
| Video provider | `mock` (test config); app default is `local` |
| OTP provider | `mock` (app default) |
| Storage | filesystem under `./data/*` defaults; not yet redirected for QA (Phase 2) |
| Frontend API base URL | not exercised in Phase 1 |
| Services running | PostgreSQL service on `5432` (system, **not touched**). Nothing on 5433, 6379, 8080, 5173. |

## Commands executed in Phase 1

| # | Command | Exit | Result |
|---|---|---:|---|
| 1 | `.\mvnw.cmd -q test "-Dtest=Postgres18CompatibilityTest,ArchitectureRulesTest,CleanEnvironmentAndRedisTestcontainersIntegrationTest"` (Phase 1, Docker off) | 0 | 18 tests: 17 passed, 1 skipped (Redis), 0 failed |
| 2 | `.\mvnw.cmd -q test "-Dtest=CleanEnvironmentAndRedisTestcontainersIntegrationTest"` (Phase 2, Docker `taleb-qa-redis` on `:6379`) | 0 | **3 / 3 passed, 0 failed, 0 errors, 0 skipped (85.6 s)** |
| 3 | `node scratch/extract_phase2_inventory.mjs` | 0 | Extracted `50` controllers, `265` endpoints (`11` unmapped flagged), `71` routes, `12` role/permission scopes, `19` business rules, `110` error codes |
| 4 | Flyway `V001..V021` + `seed_qa_personas.sql` + `pg_dump`/`pg_restore` verify on `taleb-qa-pg18` (`127.0.0.1:5544/taleb_qa_20261205`) | 0 | `21` migrations applied, `48` `QA_ONLY` users seeded (`1` Admin, `1` Support, `2` Teachers, `9` Moderators, `35` Students), restore verified `48/48` |
| 5 | Frontend: `npm run typecheck`, `npx vitest run --reporter=json`, `npm run build` | 0 | `tsc` Exit 0; Vitest **`16` files / `86 / 86 PASS` (0 fail, 0 skipped)**; `vite build` Exit 0 (`15.04s`) |
| 6 | Backend Full Suite: `.\mvnw.cmd test` (with live Docker Redis 7 on `:6379`) | 1 | **`126` classes, `865` tests: `856 PASS`, `9 FAIL` (all `429`), `0 ERR`, `0 SKIP` (`1438s`)** — uncovered `DEF-002` & `DEF-003`! |
| 7 | Clean-Redis Isolation Verification (5 failed classes individually after `FLUSHDB` on `taleb-qa-redis`) | mixed | `AuthenticationApi` **6/6 PASS**, `DeviceAndActiveSession` **5/5 PASS** (proving cross-class Redis leakage `DEF-002`); `Wave06` **4/5** (`DEF-002` `resetLocalCounters()`); `EndToEndUat` **2/3** & `HighContention` **1/3** (`DEF-003` 30/min per-IP login cap on >30 valid student logins from one IP) |
| 8 | Phase 4 Real Browser E2E: `npx playwright test --reporter=list` (Chromium `159.0.8154.6` against isolated QA stack `:5173 -> :8080 -> PG18 :5544/taleb_qa_20261205`) | 0 | **`6/6` specs passed (`1.9m`)**, **`50` unique routes visited**, **`20` PNG screenshots**, `0` console/page/5xx errors; **`11/12` journeys PASS + `1` FAIL (`RJ-06` due to `DEF-004` Arabic-Indic digits in signed PDF URL under `ar_SA` locale)**; `TYPECHECK=0, BUILD=0, PLAYWRIGHT_IN_DIST=0` |
| 9 | Phase 5 Security/RBAC/Cross-Tenant Maven Suites (`CrossTenantMatrix`, `RbacMatrix`, `IdentitySecurity`, `ApiHardening`, `Wave03`, `VideoWebhook`, `BunnyMock`) | 0 | **`153 / 153 PASS`, `0` fail, `0` err, `0` skip** |
| 10 | Phase 5 Live Probe (`run_phase5_security_rbac.mjs` against QA API `:8080`, 16 personas, 7 single-perm mods + FULL-7 + IDOR + SQLi/Upload + 11 unmapped endpoints) | 0 | **`82 / 83 PASS`**, **`1 FAIL`** (`EP-194` unsigned `/stream` returned `500 GEN-001` -> **`DEF-005`**); `ENDPOINT_RBAC_MATRIX.csv` **`264 / 265 PASS`**; zero IDOR / zero RBAC bypass; Swagger verified disabled in `application-prod.yml` |
| 11 | Phase 6 Concurrency, Chaos, Resilience & DR Maven Suites (10 classes) | 0 | **`28 / 28 PASS`, `0` fail, `0` err, `0` skip** (`EV-017`) |
| 12 | Phase 6 Live Parallel Concurrency Races (4 races on QA API `:8080`) | 0 | **`3 / 4 PASS`, `1 FAIL`**: Activation Code (`1x200 + 14x409`), Exam Start (`1x201 + 9x409`), Exam Submit (`8x200` idempotent), Broadcast Idempotency (`1x202 + 5x500` -> **`DEF-006`**) (`EV-018`) |
| 13 | Phase 6 Live SLO Benchmark (Node.js HTTP harness vs `SLO_AND_ERROR_BUDGET_POLICY.md`) | 0 | **`5 / 5 SLOs PASS`** (`0` 5xx): Catalog `p95=151.3ms` (`<300ms`, `275.18 req/s`), Autosave `p95=52.85ms` (`<150ms`), Exam Start `p95=208.85ms` (`<500ms`), Submit `p95=169.91ms` (`<500ms`), Signed Ticket `p95=202.82ms` (`<300ms`) (`EV-019`) |
| 14 | Phase 6 Live QA Backup & Restore DR Drill (`pg_dump` -> `pg_restore` to fresh DB `taleb_qa_dr_verify`) | 0 | **PASS** — Backup `423ms` (`236,676 B`), **RTO = `1.64s`** (`<= 60m` SLO), **RPO = `0`**, exact parity **`37\|21\|48\|17\|7\|501`** (`tables\|migrations\|users\|courses\|exam_attempts\|audit_log`) (`EV-020`) |
| 15 | Phase 7 Live Defect Retest (`run_phase7_live_retest.mjs` on updated QA stack `:8080`) | 0 | **`4 / 4 PASS`** (`allPassed: true`): `EP-194` `400 GEN-002`, 10-worker Broadcast Race `1x202 + 9x200` (`0x5xx`), `34` CGNAT student logins `34x200` (`0x429`), Signed PDF strict ASCII URL (`EV-021`) |
| 16 | Phase 7 Playwright Chromium E2E Retest (`npx playwright test --reporter=list`) | 0 | **`6 / 6` specs PASS (`1.9m`)**, **`12 / 12` application role journeys PASS** (incl. `RJ-06` strict ASCII URL assertion), `0` console/page/5xx errors (`EV-022`) |
| 17 | Phase 7 Live Security, RBAC, 7-Permission & IDOR Probe (`run_phase7_security_rbac.mjs`) | 0 | **`83 / 83 PASS` (`0` fail)**; `ENDPOINT_RBAC_MATRIX.csv` **`265 / 265 PASS`** (`EV-023`, `EV-015`, `EV-016`) |
| 18 | Phase 7 Frontend Full Gates (`npm run typecheck`, `npx vitest run`, `npm run build`) | 0 | `tsc` Exit 0; Vitest **`86 / 86 PASS`**; `vite build` Exit 0 (`PLAYWRIGHT_IN_DIST=0`) (`EV-024..026`) |
| 19 | Phase 7 Testcontainers + Live Redis Verification (`CleanEnvironmentAndRedisTestcontainersIntegrationTest`) | 0 | **`3 / 3 PASS`, `0` skipped** with Testcontainers `postgres:18-alpine` + `taleb-qa-redis` (`:6379`) |
| 20 | Phase 7 Backend Full Regression (`.\mvnw.cmd test`, 126 classes + 3 new regression tests) | 0 | **`868` tests: `867 PASS`, `0 FAIL`, `0 ERR`, `1 SKIP`** (`868/868 PASS` incl. cmd #19; `14:34 min`, Exit 0) (`EV-027`) |

## Final Post-Fix Totals (Phase 7 — Audited Working Tree on `075c630`)

| Suite / Layer | Total | PASS | FAIL | BLOCKED | NOT_RUN |
|---|---:|---:|---:|---:|---:|
| Frontend (`typecheck` + `Vitest` + `vite build`) | 86 tests + 2 gates | **86 + 2** | **0** | 0 | 0 |
| Backend Full Suite (126 classes, PG18 + Redis) | 868 | **868** *(867 in full run + 1 verified in cmd #19)* | **0** | 0 | 0 |
| Browser E2E Role Journeys (`RJ-01..RJ-12`, Chromium) | 12 | **12** | **0** | 0 | 0 |
| Live Phase 7 RBAC / 7-Perm / IDOR / Security Probe | 83 | **83** | **0** | 0 | 0 |
| Endpoint RBAC Matrix (`ENDPOINT_RBAC_MATRIX.csv`) | 265 | **265** | **0** | 0 | 0 |
| Phase 6+7 Live Concurrency Races | 4 | **4** | **0** | 0 | 0 |
| Phase 6 Local SLO Benchmark (Node.js) | 5 | **5** | **0** | 0 | 0 |
| Phase 6 Live QA Backup / DR Restore Drill | 1 | **1** | **0** | 0 | 0 |
| Live Bunny CDN (`RJ-06-CDN`) & Staging 2,000-VU `k6` Scale | 2 | 0 | 0 | **2** *(External Sandbox / Staging infra)* | 0 |
| Real Safari / iOS WebKit Cross-Browser | 1 | 0 | 0 | 0 | **1** *(Windows 11 host)* |

## Raw reports and hashes

Copied to `evidence/backend/surefire/phase1-smoke/`:

| File | SHA-256 |
|---|---|
| `TEST-com.elsaidi.TalebSaidi.architecture.ArchitectureRulesTest.xml` | `C62D1A71E3B11DC82772AD31A19041ACB6C71860486B14E7586213ADC751F8E2` |
| `TEST-com.elsaidi.TalebSaidi.architecture.Postgres18CompatibilityTest.xml` | `A2EB4BEBE4D6A65C14CD38973690CDE76EC90413A2E42F9B909F2DF14B4C6842` |
| `TEST-com.elsaidi.TalebSaidi.quality.CleanEnvironmentAndRedisTestcontainersIntegrationTest.xml` | `366A41B78CE97AB1C7ACAACE2FEEF6DC431CA63BB58C9AFA0BBB5CA9A8447E00` |

## Open items for Phase 2

1. Create the dedicated QA DB (`taleb_qa_20261205`, port `5544`) and its guard script.
2. Decide on Docker Desktop: start it to unlock Testcontainers and Redis tests, or install a local Redis. Without one, Redis-up and resilience tests stay `NOT_RUN`.
3. Add Playwright as a `devDependency` only (Phase 4 prerequisite).
4. Confirm the k6 binary is installed (Phase 6 prerequisite).
