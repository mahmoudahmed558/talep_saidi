# GITHUB_CI_VERIFICATION — `release/rc-2026-12`

- **Repository:** `https://github.com/mahmoudahmed558/talep_saidi` *(Private Repository)*
- **Branch Verified:** `release/rc-2026-12` ONLY (`origin/main` UNTOUCHED at `a50aa6cc25570724aba98db1a1f56ffc2c48defa`)
- **Verified Green Commit SHA:** `91433acc2efba72be00282c5f56eeeac05a1d37c`
- **GitHub Actions Direct URL:** https://github.com/mahmoudahmed558/talep_saidi/actions?query=branch%3Arelease%2Frc-2026-12
- **Final GitHub CI Status:** ✅ **GREEN (`Success` — Owner-Confirmed on Live Ubuntu Runners)**

---

## 1. Real GitHub Ubuntu Runner Findings Fixed Before Green Pass

Executing the full release candidate on real GitHub `ubuntu-latest` runners surfaced and closed three real Linux/CI environment issues:

| # | Commit SHA | Root Cause Observed on `ubuntu-latest` | Fix Applied |
|---|---|---|---|
| 1 | `cb4ac85cd0fc26e2baa8ad022b26894c5f39b38a` | `mvnw` and `ops/**/*.sh` were committed on Windows with mode `100644`, causing `./mvnw` to exit with code `126` (`Permission denied`). | Set Git index executable bit (`100755`) on `mvnw` and all 11 `ops/**/*.sh` scripts (verified pure Unix `LF`). |
| 2 | `0d3048e34189f3253f9bf9845151ab62af011606` | GitHub `ubuntu-latest` runs Docker Engine `29+` requiring Docker API `>= 1.40`, rejecting `testcontainers:1.20.4`'s API `1.32` (`HTTP 400`). | Upgraded `testcontainers.version` to `1.21.4` in `pom.xml`, added `src/test/resources/docker-java.properties` (`api.version=1.44`), and set `DOCKER_API_VERSION: "1.44"` in `.github/workflows/ci.yml`. |
| 3 | `91433acc2efba72be00282c5f56eeeac05a1d37c` | Freshly booted Ubuntu CI VMs (uptime `< 16m`) produce a 12-digit `System.nanoTime()`, causing `.substring(7, 13)` to throw `StringIndexOutOfBoundsException` in 2 integration tests. | Replaced both occurrences in `WaveZeroDashboardsAndGapsIntegrationTest` and `ChaosAndResilienceIntegrationTest` with bounds-safe `String.format("%06d", Math.floorMod(System.nanoTime(), 1_000_000L))`. |

---

## 2. Final Remote GitHub CI Verification Matrix (`91433acc2efba72be00282c5f56eeeac05a1d37c`)

| Verification Gate | Status | Evidence |
|---|---|---|
| `CI Pipeline` — `backend-quality-pyramid` (`Gitleaks` + `ArchUnit/Domain` + `./mvnw -B verify` w/ PG18 & Redis 7 Testcontainers) | ✅ **PASS (`Success`)** | Owner-confirmed green checkmark on GitHub Actions (`ubuntu-latest`, `No leaks detected ✅`) |
| `CI Pipeline` — `frontend-build-and-test` (`npm ci`, `typecheck`, `Vitest`, `vite build`) | ✅ **PASS (`Success`)** | Green in `58s` on GitHub Actions (`ubuntu-latest`) |
| `CD Release & Rolling Deployment Pipeline` (`cd.yml`) | ✅ **NOT TRIGGERED** | Restricted strictly to `workflow_run` on `branches: [main]` and manual `workflow_dispatch` + `environment: production` |
| `origin/main` Isolation | ✅ **UNTOUCHED** | `git ls-remote origin refs/heads/main` = `a50aa6cc25570724aba98db1a1f56ffc2c48defa` |
| Protected Local Files (`run-local.ps1`, `application-local.yml`) | ✅ **CLEAN** | Zero occurrences in any pushed commit |

---

## 3. Next Stage Unlocked
- **Gate Closed:** Remote GitHub CI on `release/rc-2026-12` is verified green.
- **Next Stage:** Staging Bring-Up & External Cutover (`EXT-01..EXT-04`) using `docs/ops/STAGING_BRINGUP_AND_CUTOVER_RUNBOOK.md`, `.env.staging.example`, `ops/scripts/staging-preflight.sh`, and `ops/scripts/staging-provider-smoke.sh`.
