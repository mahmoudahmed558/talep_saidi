# PRODUCTION_CONFIGURATION_AUDIT_REPORT — Phase 2 (Read-Only)

- **Release Candidate Audited:** `release/rc-2026-12` @ `02c4e9a4980109206de055e7cec16eb9ab84ef75`
- **Audit Mode:** **STRICTLY READ-ONLY** (Zero source, config, Docker, Nginx, or workflow files modified)
- **Audited Artifacts:**
  - `src/main/resources/application.yml`, `application-prod.yml`, `application-staging.yml`, `logback-spring.xml`
  - `ops/docker-compose.prod.yml`, `ops/docker-compose.staging.yml`
  - `Dockerfile`, `frontend/Dockerfile`, `.env.example`
  - `ops/nginx/nginx.conf`, `ops/nginx/proxy_common.conf`
  - `ops/sql/init-least-privilege-roles.sql`, `ops/postgres/postgresql-wal-pitr.conf`
  - `ops/scripts/deploy.sh`, `backup.sh`, `restore-test.sh`, `harden-ubuntu-host.sh`, `check-cohort-gate.sh`
  - `ops/observability/prometheus.yml`, `alertmanager.yml`, `ops/systemd/taleb-saidi-backup.{service,timer}`
  - `.github/workflows/cd.yml`, `docs/release/GO_LIVE_READINESS_CHECKLIST_AND_GONOGO.md`
  - Java enforcement classes: `SecurityConfig.java`, `JwtTokenService.java`, `SmsProviderConfig.java`, `VideoProviderConfig.java`, `AuthRateLimitFilter.java`, `WebConfig.java`
- **Phase 2 Configuration Readiness Verdict:** **`FAIL — 6 P0 BLOCKERS & 6 P1 HIGH FINDINGS MUST BE REMEDIATED BEFORE STAGING/PRODUCTION DEPLOYMENT`**

---

## 1. Requirement-by-Requirement Verification Matrix

| # | Phase 2 Verification Item | Status | Evidence / Exact Findings |
|---|---|---|---|
| 1 | **Java 21** | **PASS** | `Dockerfile:8,20` (`eclipse-temurin:21.0.5_11-jdk-jammy` -> `jre-jammy`), `pom.xml:30` (`<java.version>21</java.version>`), `USER 10001:10001` non-root verified. |
| 2 | **Spring Boot 4.1.2** | **PASS** | `pom.xml:8` (`4.1.2`), virtual threads enabled (`application.yml:10`), `ddl-auto: validate`, `clean-disabled: true`, `open-in-view: false`. |
| 3 | **PostgreSQL 18** | **PARTIAL (`P1`)** | Parent mount `/var/lib/postgresql` is correct for PG 18 (`docker-compose.prod.yml:73`), **BUT** image is pinned to `postgres:18.0-bookworm` (misses `18.1–18.6+` patches) AND `postgresql-wal-pitr.conf` is NOT mounted/activated (`PROD-CFG-10`). |
| 4 | **Redis 7** | **PASS** | `redis:7.4-alpine` with `--appendonly yes`, `--maxmemory 512mb`, `--requirepass`, isolated on `internal_net` with zero host ports (`docker-compose.prod.yml:88-114`). |
| 5 | **No Mock Providers in Production** | **FAIL (`P0`)** | `SmsProviderConfig.java:22-26` silently falls back to `MockLoggingSmsProvider` unless `OTP_PROVIDER=http`; `VideoProviderConfig.java:29-48` allows `local` or `mock` under `prod` profile (`PROD-CFG-06`). |
| 6 | **`REFRESH_COOKIE_SECURE=true`** | **PARTIAL (`P1`)** | Defaults to `true` in `application.yml:109` and `.env.example:36`, but no boot-time validator prevents accidentally setting `REFRESH_COOKIE_SECURE=false` in `prod` (`PROD-CFG-06`). |
| 7 | **HTTPS & TLS** | **PARTIAL (`P1`)** | `nginx.conf:84,97-102` enforces HTTP->HTTPS `301`, `TLSv1.2/TLSv1.3`, `server_tokens off`, `HSTS`; **HOWEVER** `add_header Cache-Control` inside `location /`, `/assets/`, `= /sw.js` **silently wipes out HSTS, CSP, X-Frame-Options & nosniff** on all frontend responses (`PROD-CFG-07`), and CSP blocks Cloudflare Turnstile (`PROD-CFG-08`). |
| 8 | **Trusted Proxy & Rate Limiting** | **FAIL (`P0`)** | `proxy_common.conf:9` uses `$proxy_add_x_forwarded_for` while `AuthRateLimitFilter.java:115` reads leftmost IP -> **complete rate-limit bypass via spoofed `X-Forwarded-For`** (`PROD-CFG-01`). Also `nginx.conf:29,146` caps ALL `/api/v1/auth/` at `10r/m` -> **breaks Egypt CGNAT & `/auth/me`** (`PROD-CFG-03`). |
| 9 | **Actuator & Swagger Exposure** | **PASS** *(with Prometheus fix `P1`)* | `application-prod.yml:18-22` disables `springdoc`; `nginx.conf:116-127` returns `404` on `/actuator/`, `/swagger-ui`, `/v3/api-docs`; `SecurityConfig.java:96` locks `/actuator/**` to `SUPER_ADMIN`; **BUT** Prometheus scraper lacks mounted token & Spring bearer-token support (`PROD-CFG-09`). |
| 10 | **Database Least-Privilege Roles** | **FAIL (`P0`)** | `ops/sql/init-least-privilege-roles.sql` is well-written (`lms_app` DML-only, append-only `audit_log`, `15s` timeout), **BUT** `application.yml:28` runs Flyway at app startup using `DB_USER` (`lms_app`), which has NO DDL or `flyway_schema_history` privileges -> **crashes startup** (`PROD-CFG-05`). |
| 11 | **Secrets Management & Boot Validation** | **FAIL (`P0`)** | Only `JwtTokenService.java:75-78` rejects dev defaults in `prod`. Seven other HMAC/AES/pepper secrets silently inherit hardcoded dev defaults from `application.yml`, `MEDIA_HMAC_SECRET` is missing from `.env.example`, and `GO_LIVE_READINESS_CHECKLIST_AND_GONOGO.md:58` lists 3 mismatched env var names (`PROD-CFG-06`, `PROD-CFG-13`). |
| 12 | **Uploads, Volumes, Logging & Backups** | **FAIL (`P0`)** | `nginx.conf:105,137` blocks Wave 04/06 uploads > `1 MB` with `413` (`PROD-CFG-02`); `docker-compose.prod.yml` omits `/app/data/media` volume (`PROD-CFG-04`); `app-1` & `app-2` write the same log file (`PROD-CFG-12`); host `backup.sh` cannot reach containerized Postgres on `internal_net` (`PROD-CFG-10`). |

---

## 2. Detailed Findings Register (`P0` Blockers & `P1` High Findings)

### P0 — Deployment Blockers (Must Fix Before Staging/Production Provisioning)

#### `PROD-CFG-01` (`P0`, Security) — `X-Forwarded-For` Spoofing Bypasses All Spring Rate Limits
- **Locations:** `ops/nginx/proxy_common.conf:8-9`, `src/main/java/com/elsaidi/TalebSaidi/common/security/AuthRateLimitFilter.java:111-122`
- **Root Cause:** Nginx sets `proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;` (which preserves any client-sent `X-Forwarded-For` on the left) while `AuthRateLimitFilter.resolveClientIp()` extracts the **first (leftmost)** comma-separated value. Any caller can send a random `X-Forwarded-For` header on every request to bypass login, OTP, registration, and password-recovery rate limits.
- **Required Fix:** Change `proxy_common.conf:9` to `proxy_set_header X-Forwarded-For $remote_addr;` (Nginx already resolved the true client IP into `$remote_addr` via `real_ip_header CF-Connecting-IP` + trusted Cloudflare CIDRs in `nginx.conf:34-56`), and verify `X-Real-IP` / Tomcat trusted proxy handling (`server.forward-headers-strategy: native` + `internal-proxies`) in Spring Boot.

#### `PROD-CFG-02` (`P0`, Availability / Broken Core Features) — Nginx `client_max_body_size 1m` Rejects Wave 04 & Wave 06 Uploads (`HTTP 413`)
- **Locations:** `ops/nginx/nginx.conf:105,137-142`
- **Root Cause:** Global limit is `1m`, and line 137 only matches `^/api/v1/teacher/courses/[^/]+/lessons/[^/]+/attachments$`. It misses:
  1. `POST /api/v1/teacher/courses/{c}/lessons/{l}/attachments/upload` (`50 MB` multipart PDF upload)
  2. `POST /api/v1/teacher/media/images/**` and `POST /api/v1/users/me/avatar` (`5 MB` avatars, covers, question images)
  3. `POST /api/v1/teacher/questions/extract` (`15 MB` Wave 06 smart question import)
- **Required Fix:** Update regex to `.../attachments(/upload)?$` (`52m`) and add explicit upload blocks for `/media/images` + `/avatar` (`6m`) and `/questions/extract` (`16m`).

#### `PROD-CFG-03` (`P0`, Availability / Egypt CGNAT Outage) — Nginx `zone=auth 10r/m` Blocks Shared CGNAT Students & `/api/v1/auth/me`
- **Locations:** `ops/nginx/nginx.conf:29,145-149`
- **Root Cause:** `limit_req zone=auth burst=10 nodelay;` (`10r/m`) applies to the entire `/api/v1/auth/` prefix, including `/api/v1/auth/me`, `/api/v1/auth/refresh`, and `/api/v1/auth/login`. Under Egypt 4G CGNAT or study-center Wi-Fi (11+ students sharing 1 IPv4), Nginx returns `429` before Spring Boot's CGNAT-safe `DEF-003` logic is ever reached.
- **Required Fix:** Route `/api/v1/auth/me`, `/api/v1/auth/refresh`, and `/api/v1/auth/logout` under `zone=api`; give `/api/v1/auth/login` a CGNAT-compatible edge burst (e.g., `60r/m burst=60` while Spring Boot enforces failed-login throttling + 5-attempt lockout); keep strict `10r/m` on `/register`, `/resend-otp`, `/password/forgot`, `/password/reset`.

#### `PROD-CFG-04` (`P0`, Data Loss & Multi-Replica `404`) — Missing Persistent Shared Volume for `/app/data/media`
- **Locations:** `Dockerfile:28-30`, `ops/docker-compose.prod.yml:43-46,163-171`, `ops/docker-compose.staging.yml:44-46`, `.env.example`
- **Root Cause:** Wave 04 stores avatars, teacher/course covers, and restricted exam question images in `${MEDIA_STORAGE_PATH:./data/media}` (`/app/data/media`). Neither `Dockerfile` creates `/app/data/media` nor do `docker-compose.prod.yml` / `staging.yml` mount a shared volume for it. Images disappear on redeploy and fail `404` across `app-1` vs `app-2`.
- **Required Fix:** Create `/app/data/media` (`0750`, UID `10001`) in `Dockerfile`, mount shared `prod_media:/app/data/media` (and `staging_media`) on both replicas, and document `MEDIA_STORAGE_PATH` & `MEDIA_HMAC_SECRET` in `.env.example`.

#### `PROD-CFG-05` (`P0`, Startup Crash) — Least-Privilege `lms_app` Conflicts With Runtime `spring.flyway.enabled=true`
- **Locations:** `ops/sql/init-least-privilege-roles.sql:18,32`, `src/main/resources/application.yml:28-35`, `src/main/resources/application-prod.yml:1-5`, `ops/scripts/deploy.sh`
- **Root Cause:** `init-least-privilege-roles.sql` revokes `CREATE` on `public` and write privileges on `flyway_schema_history` from `lms_app`, yet `application-prod.yml` runs Flyway at app boot using `DB_USER` (`lms_app`) and `deploy.sh` has no separate `lms_owner` migration step.
- **Required Fix:** Run Flyway migrations as an explicit pre-rollout step in `deploy.sh` using `lms_owner` (or configure `spring.flyway.user` / `spring.flyway.password` separately during migration jobs and set `SPRING_FLYWAY_ENABLED=false` on runtime `lms_app` replicas after validating schema version).

#### `PROD-CFG-06` (`P0`, Security) — Missing `prod` Boot-Time Rejection for 7 Default Secrets & Mock/Local Providers
- **Locations:** `SmsProviderConfig.java:22-26`, `VideoProviderConfig.java:29-48`, `application.yml:102-182`, `application-prod.yml`
- **Root Cause:** Only `JwtTokenService.java:75-78` fails fast on default dev secrets under `prod`. Seven other secrets (`OTP_HMAC_SECRET`, `VIDEO_WATERMARK_HMAC_SECRET`, `MEDIA_HMAC_SECRET`, `ACTIVATION_CODE_HMAC_SECRET`, `ACTIVATION_CODE_EXPORT_ENCRYPTION_SECRET`, `ATTACHMENT_HMAC_SECRET`, `DEVICE_FINGERPRINT_PEPPER`) silently inherit dev defaults in `application.yml`. Furthermore, `SmsProviderConfig` silently falls back to `MockLoggingSmsProvider` and `VideoProviderConfig` allows `local`/`mock` in `prod`.
- **Required Fix:** Add a `@Profile("prod")` boot-time configuration validator that fails startup if any dev default secret is active, if `OTP_PROVIDER != http`, if `VIDEO_PROVIDER != bunny` (unless explicitly overridden by an emergency flag), or if `REFRESH_COOKIE_SECURE != true`.

---

### P1 — High-Priority Production Hardening Findings

#### `PROD-CFG-07` (`P1`, Security Headers) — Nginx `add_header` Inheritance Drops Security Headers on Frontend Routes
- **Location:** `ops/nginx/nginx.conf:108-113,162-178`
- **Impact:** `location /`, `location /assets/`, and `location = /sw.js` each declare `add_header Cache-Control ...`, which in Nginx overrides and **drops** all 6 server-block security headers (`HSTS`, `CSP`, `X-Frame-Options`, `nosniff`, `Referrer-Policy`, `Permissions-Policy`) from `index.html` and JS bundles.
- **Required Fix:** Extract the 6 security headers into `ops/nginx/security_headers.conf` and `include` it in every `location` containing `add_header`.

#### `PROD-CFG-08` (`P1`, Functional / Security) — CSP Blocks Cloudflare Turnstile When `CAPTCHA_ENABLED=true`
- **Location:** `ops/nginx/nginx.conf:113` vs `.env.example:46-47`
- **Impact:** `script-src 'self'` lacks `https://challenges.cloudflare.com` and `frame-src https://challenges.cloudflare.com`, breaking student registration and password reset when Turnstile is enabled.

#### `PROD-CFG-09` (`P1`, Observability Broken) — Prometheus Token Missing + Spring `/actuator/prometheus` Auth Mismatch + Alertmanager Env Syntax
- **Locations:** `ops/observability/prometheus.yml:23-25`, `ops/docker-compose.prod.yml:125-143`, `SecurityConfig.java:96`, `ops/observability/alertmanager.yml:24,28`
- **Impact:** (a) `/etc/prometheus/scraper_token` is never mounted -> Prometheus crashes on start; (b) `SecurityConfig.java:96` demands a `SUPER_ADMIN` JWT on `/actuator/prometheus` and does NOT recognize `PROMETHEUS_SCRAPE_TOKEN` -> `401` on every scrape; (c) Alertmanager YAML does not expand `${ALERT_WEBHOOK_URL:-...}` -> fails config validation.

#### `PROD-CFG-10` (`P1`, Backup/DR & PG Patch Level) — PITR WAL Config Not Mounted, Host `backup.sh` Cannot Reach Internal Postgres, and PG `18.0` Pin
- **Locations:** `ops/docker-compose.prod.yml:64-75`, `ops/postgres/postgresql-wal-pitr.conf`, `ops/scripts/backup.sh:45`, `ops/systemd/taleb-saidi-backup.service`
- **Impact:** (a) `postgresql-wal-pitr.conf` is never mounted/loaded into `postgres`, so continuous WAL archiving (`RPO <= 15m`) is OFF; (b) `backup.sh` connects to `PGHOST=localhost:5432` from host systemd, but `postgres` publishes NO host ports (`internal_net` only) -> backups fail unless invoked via `docker exec taleb_prod_postgres pg_dump ...`; (c) `postgres:18.0-bookworm` should be bumped to tested `postgres:18.6-bookworm` (or latest `18.x`).

#### `PROD-CFG-11` (`P1`, Security) — Production CORS Inherits `http://localhost:5173` & `http://localhost:3000`
- **Locations:** `src/main/resources/application.yml:88-92`, `src/main/resources/application-prod.yml`, `WebConfig.java:18`
- **Impact:** `allowCredentials(true)` combined with hardcoded `localhost` origins stays active in `prod`. Must parameterize `app.cors.allowed-origins` via `${CORS_ALLOWED_ORIGINS}` and restrict `prod` strictly to the production HTTPS origin(s).

#### `PROD-CFG-12` (`P1`, Multi-Replica Operations & Pipeline Gaps)
- **Locations:** `ops/docker-compose.prod.yml:46`, `logback-spring.xml:38`, `ops/docker-compose.staging.yml:52-53`, `.github/workflows/cd.yml:108,139`, `frontend/Dockerfile:13-18`
- **Findings:**
  1. `app-1` & `app-2` write concurrently to the same file `/app/logs/taleb-saidi.json.log` on shared volume `prod_applogs` -> rollover race/corruption (use `${HOSTNAME}` per replica or stdout-only Docker JSON logs).
  2. `docker-compose.staging.yml` attaches `app-1`/`app-2` only to `internal_net` (`internal: true`, no internet egress), preventing Phase 3 Staging tests against live Bunny Stream & SMS gateways until `egress_net` is added.
  3. `.github/workflows/cd.yml` lines `108` and `139` are placeholder `echo` statements (no real SSH deploy invocation yet), and `cd.yml` never builds/publishes the frontend `dist/` artifacts mounted by `docker-compose.prod.yml:21`.
  4. `frontend/Dockerfile` lacks an SPA `try_files $uri /index.html` config if ever deployed as a standalone container.

---

### P2 — Documentation Drift

#### `PROD-CFG-13` (`P2`, Ops Docs) — Secret Variable Naming Mismatch in `GO_LIVE_READINESS_CHECKLIST_AND_GONOGO.md:58`
- `GO_LIVE_READINESS_CHECKLIST_AND_GONOGO.md:58` names `JWT_SECRET_BASE64`, `SMS_PROVIDER_API_KEY`, and `BACKUP_ENCRYPTION_PASSPHRASE`, while the real Spring/script variable names are `JWT_SECRET`, `SMS_API_KEY`, and `BACKUP_PASSPHRASE`. Operators MUST follow `PRODUCTION_SECRETS_CHECKLIST.md` and `.env.example` strictly.
