# PRODUCTION_PROMETHEUS_AUTH_TEST_REPORT — Wave C2 (`PROD-CFG-09`)

- **Branch:** `release/rc-2026-12`
- **Wave C2 Code Commit SHA:** `dfd95a54f444cec3cddb1b48807eb096c33447b3`
- **Verification Date:** 2026-12-07
- **Verdict:** **`PASS — FIXED_VERIFIED`**

---

## 1. Architecture & Least-Privilege Service Identity Design

Previously, `ops/observability/prometheus.yml` referenced `/etc/prometheus/scraper_token` which was never mounted, while `SecurityConfig.java` required a `SUPER_ADMIN` JWT on `/actuator/prometheus`.

### Implemented Remediation
1. **Dedicated Metrics-Only Service Identity:** Added `PlatformRoles.METRICS_SCRAPER` (`ROLE_METRICS_SCRAPER`) and `PrometheusScrapeAuthenticationFilter` (`src/main/java/com/elsaidi/TalebSaidi/common/security/PrometheusScrapeAuthenticationFilter.java`), strictly scoped to `GET/HEAD /actuator/prometheus` ONLY (`shouldNotFilter` bypasses every other URI).
2. **Strict Role Separation in `SecurityConfig.java`:** Locked `/actuator/prometheus` exclusively to `hasRole(PlatformRoles.METRICS_SCRAPER)` BEFORE `/actuator/** -> SUPER_ADMIN`. Neither `SUPER_ADMIN` nor any human user JWT can scrape metrics, and the Prometheus service token cannot access `/actuator/metrics`, `/actuator/info`, `/api/v1/admin/**`, or `/api/v1/auth/me`.
3. **Read-Only Docker Secrets & Zero-Downtime Rotation:**
   - `ops/docker-compose.prod.yml` and `ops/docker-compose.staging.yml` mount Docker Secret `prometheus_scrape_token` read-only at `/etc/prometheus/scraper_token` (in `prometheus`) and `/run/secrets/prometheus_scrape_token` (in `app-1` & `app-2`).
   - `PROMETHEUS_SCRAPE_TOKEN` is scrubbed (`""`) from runtime container env vars; `app-1`/`app-2` read `PROMETHEUS_SCRAPE_TOKEN_FILE` and automatically reload when the secret file mtime changes (zero-downtime rotation).
   - Constant-time comparison (`MessageDigest.isEqual`), redacted `AppProperties.ObservabilityProperties.toString()`, and `ProdSecurityBootValidator` enforcement (`>=256-bit`, non-default, non-reused).
4. **Network Isolation:** Public Nginx continues returning `404` on `/actuator/`; Prometheus binds strictly to `127.0.0.1:9090` on `internal_net`.

---

## 2. Verification Results

### A. Spring Security & Actuator Integration Suite (`PrometheusScrapeAuthIntegrationTest` — 6/6 PASS)

| # | Test Case | Result |
|---|---|---|
| 1 | `dedicatedServiceToken_scrapesPrometheusMetricsSuccessfully` — valid token loaded from mounted secret file returns `200 OK` with `jvm_memory_used_bytes` | **PASS** |
| 2 | `secretFileRotation_switchesActiveScraperTokenWithoutRestart` — updating secret file immediately rejects old token (`401`) and accepts new token (`200`) with zero restart | **PASS** |
| 3 | `unauthenticatedOrWrongToken_rejectedWith401` — missing header and invalid bearer token return `401 Unauthorized` | **PASS** |
| 4 | `humanRoleJwtsIncludingSuperAdmin_rejectedOnPrometheusEndpointWith403` — real authenticated active sessions (`STUDENT`, `TEACHER`, `SUPPORT`, and `SUPER_ADMIN` verified `200` on `/api/v1/auth/me`) all receive `403 Forbidden` on `/actuator/prometheus` | **PASS** |
| 5 | `scraperToken_cannotAccessAnyNonPrometheusEndpoint` — scraper token rejected (`401`) on `/actuator/metrics`, `/actuator/info`, `/api/v1/admin/health/dashboard`, and `/api/v1/auth/me` | **PASS** |
| 6 | `scraperToken_redactedInToStringAndLogMasker` — zero token exposure in `ObservabilityProperties.toString()` or `SensitiveLogMasker` | **PASS** |

### B. Live Prometheus Container Drill (`prom/prometheus:v2.55.1`)

| # | Live Container Check | Observed Output | Result |
|---|---|---|---|
| 1 | `promtool check config /etc/prometheus/prometheus.yml` | `SUCCESS: 1 rule files found`, `SUCCESS: /etc/prometheus/prometheus.yml is valid prometheus config file syntax`, `SUCCESS: 8 rules found` (`Exit 0`) | **PASS** |
| 2 | Live authenticated scrape of `app-1:8080` & `app-2:8080` using read-only `/etc/prometheus/scraper_token` | `GET /api/v1/targets` -> BOTH `app-1:8080` & `app-2:8080` status **`up`** (`PROM_TARGETS_BOTH_UP=True`) | **PASS** |
| 3 | Zero token leakage in container logs & process arguments | `PROM_LOG_LEAK=False`, `PROM_ARGS_LEAK=False` | **PASS** |
| 4 | `ProdSecurityBootValidatorTest` (`PROD-CFG-09` boot gates) | Missing token, unreadable file, weak token, and reused token rejected in `prod` without leaking secret; valid secret file passes (`11/11 PASS`) | **PASS** |
