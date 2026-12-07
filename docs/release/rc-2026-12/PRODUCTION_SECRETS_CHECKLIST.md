# PRODUCTION_SECRETS_CHECKLIST — Taleb Saidi LMS

- **Release Candidate:** `release/rc-2026-12` @ `02c4e9a4980109206de055e7cec16eb9ab84ef75`
- **Security Rules:**
  - **ZERO real or invented production values appear in this document or in Git.**
  - Staging (`.env.staging`) and Production (`.env`) MUST use **100% distinct** cryptographic keys, DB/Redis passwords, Bunny Stream libraries, and SMS credentials.
  - File permissions on server: `chown root:root /opt/taleb-saidi/.env && chmod 0600 /opt/taleb-saidi/.env`.
  - Generate every cryptographic secret independently with: `openssl rand -base64 48`.
  - **Do NOT use** the legacy mismatched names from `GO_LIVE_READINESS_CHECKLIST_AND_GONOGO.md:58` (`JWT_SECRET_BASE64`, `SMS_PROVIDER_API_KEY`, `BACKUP_ENCRYPTION_PASSPHRASE`) — use the exact code-verified names below!

---

## 1. Release, Runtime & Edge Network

| Variable Name | Required In | Source in Code | Requirement / Generation Rule | Status in `.env.example` |
|---|---|---|---|---|
| `APP_IMAGE` | Staging / Prod | `docker-compose.*.yml` | `ghcr.io/mahmoudahmed558/talep_saidi/backend` | Present |
| `APP_VERSION` | Staging / Prod | `docker-compose.*.yml` | Immutable 12-char Git SHA tag (`02c4e9a49801` for this RC) | Present |
| `SPRING_PROFILES_ACTIVE` | Staging / Prod | `application.yml:5` | `staging` (Staging) / `prod` (Production) | Present |
| `PORT` | Staging / Prod | `application.yml:38` | `8080` (internal container port only) | Present |
| `CORS_ALLOWED_ORIGINS` | Staging / Prod | *(Gap `PROD-CFG-11`)* | Production HTTPS origin(s) ONLY (remove `localhost` in prod!) | **MISSING — add in hardening PR** |
| `TLS_CERTS_DIR` | Staging / Prod | `docker-compose.prod.yml:20` | Host path containing `fullchain.pem` & `privkey.pem` (mode `0600`) | Missing (has default `/etc/ssl/taleb-saidi`) |
| `FRONTEND_DIST_DIR` | Staging / Prod | `docker-compose.prod.yml:21` | Host path to built `frontend/dist` bundle | Missing (has default `/var/www/taleb-saidi/dist`) |

---

## 2. PostgreSQL 18 & Redis 7 (Separated Owner vs Least-Privilege App Role)

| Variable Name | Required In | Source in Code | Requirement / Generation Rule | Status in `.env.example` |
|---|---|---|---|---|
| `DB_HOST` | Staging / Prod | `application-prod.yml:3` | `postgres` (Docker internal network) | Present |
| `DB_PORT` | Staging / Prod | `application-prod.yml:3` | `5432` (never published externally) | Present |
| `DB_NAME` | Staging / Prod | `application-prod.yml:3` | `taleb_saidi_staging` / `taleb_saidi_prod` | Present |
| `POSTGRES_OWNER_USER` | Staging / Prod | `docker-compose.prod.yml:69` | `lms_owner` (DDL & Flyway migrations ONLY) | Present |
| `POSTGRES_PASSWORD` | Staging / Prod | `docker-compose.prod.yml:70` | `openssl rand -base64 36` (owner password) | Present |
| `DB_USER` | Staging / Prod | `application-prod.yml:4` | `lms_app` (least-privilege DML-only runtime role; see `PROD-CFG-05`) | Present |
| `DB_PASSWORD` | Staging / Prod | `application-prod.yml:5` | `openssl rand -base64 36` (distinct from `POSTGRES_PASSWORD`) | Present |
| `REDIS_HOST` | Staging / Prod | `application-prod.yml:8` | `redis` (Docker internal network) | Present |
| `REDIS_PORT` | Staging / Prod | `application-prod.yml:9` | `6379` (never published externally) | Present |
| `REDIS_PASSWORD` | Staging / Prod | `application-prod.yml:10`, `docker-compose.prod.yml:100` | `openssl rand -base64 36` (URL/CLI-safe characters) | Present |

---

## 3. Identity, JWT, Cookies & Cryptographic HMAC/AES Secrets

| Variable Name | Required In | Source in Code | Requirement / Generation Rule | Status in `.env.example` |
|---|---|---|---|---|
| `JWT_SECRET` | Staging / Prod | `application.yml:102`, `JwtTokenService.java:62` | Base64-encoded >= 32 bytes (`openssl rand -base64 48`); dev default rejected in `prod` | Present |
| `REFRESH_COOKIE_SECURE` | Staging / Prod | `application.yml:109` | **MUST be `true`** in Production (HTTPS only) | Present |
| `MAX_STUDENT_DEVICES` | Staging / Prod | `application.yml:120` | `1` (per `D-021`) | Present |
| `DEVICE_FINGERPRINT_PEPPER` | Staging / Prod | `application.yml:123` | `openssl rand -base64 48` (distinct secret) | Present |
| `OTP_HMAC_SECRET` | Staging / Prod | `application.yml:130` | `openssl rand -base64 48` (distinct secret) | Present |
| `VIDEO_WATERMARK_HMAC_SECRET` | Staging / Prod | `application.yml:147` | `openssl rand -base64 48` (distinct secret) | Present |
| `MEDIA_HMAC_SECRET` | Staging / Prod | `application.yml:171` | `openssl rand -base64 48` (signs restricted exam question images!) | **MISSING in `.env.example` (`PROD-CFG-04`)** |
| `MEDIA_STORAGE_PATH` | Staging / Prod | `application.yml:167` | `/app/data/media` (mounted to shared persistent volume `prod_media`) | **MISSING in `.env.example` (`PROD-CFG-04`)** |
| `ACTIVATION_CODE_HMAC_SECRET` | Staging / Prod | `application.yml:173` | `openssl rand -base64 48` (NEVER rotate without migration — hashes stored codes!) | Present |
| `ACTIVATION_CODE_EXPORT_ENCRYPTION_SECRET` | Staging / Prod | `application.yml:175` | `openssl rand -base64 48` (32-byte AES key for temp code exports) | Present |
| `ATTACHMENT_HMAC_SECRET` | Staging / Prod | `application.yml:181` | `openssl rand -base64 48` (signs 5-min PDF download URLs) | Present |

---

## 4. External Provider #1 — Bunny Stream Video CDN (Phase 3 Acceptance Gate)

| Variable Name | Required In | Source in Code | Purpose & Verification Requirement | Status in `.env.example` |
|---|---|---|---|---|
| `VIDEO_PROVIDER` | Staging / Prod | `application.yml:140`, `VideoProviderConfig.java:29` | **MUST be `bunny`** in Production (never `local` or `mock`) | Present |
| `VIDEO_ALLOWED_COUNTRIES` | Staging / Prod | `application.yml:145` | `EG` (geo-restriction) | Present |
| `BUNNY_STREAM_LIBRARY_ID` | Staging / Prod | `application.yml:157`, `VideoProviderConfig.java:70` | Numeric Bunny Stream Video Library ID (separate library for Staging vs Prod) | Present |
| `BUNNY_STREAM_CDN_HOST` | Staging / Prod | `application.yml:156`, `VideoProviderConfig.java:79` | Pull Zone hostname (`vz-xxxxxxxx-xxx.b-cdn.net` or custom domain) | Present |
| `BUNNY_STREAM_API_KEY` | Staging / Prod | `application.yml:158`, `VideoProviderConfig.java:73` | Library API Key (`AccessKey` header for create/TUS/delete/status) | Present |
| `BUNNY_STREAM_READ_ONLY_KEY` | Optional / Prod | `application.yml:159` | Read-only library API key (if separated) | Present |
| `BUNNY_STREAM_TOKEN_KEY` | Staging / Prod | `application.yml:160`, `VideoProviderConfig.java:76` | Bunny Stream CDN Token Authentication Key (signs HLS manifest + segments + webhook verification) | Present |
| `BUNNY_STREAM_ARCHIVE_COLLECTION_ID` | Optional | `application.yml:161` | Optional Bunny collection ID for archived videos | Optional (not in `.env.example`) |

---

## 5. External Provider #2 — Egyptian SMS OTP Gateway & Turnstile CAPTCHA (Phase 3 Acceptance Gate)

| Variable Name | Required In | Source in Code | Purpose & Verification Requirement | Status in `.env.example` |
|---|---|---|---|---|
| `OTP_PROVIDER` | Prod (Staging test) | `application.yml:125`, `SmsProviderConfig.java:22` | **MUST be `http`** in Production (never `mock`) | Present |
| `SMS_ENDPOINT_URL` | Prod (Staging test) | `application.yml:132`, `HttpSmsProvider.java:73` | HTTPS REST endpoint of the contracted Egyptian SMS gateway | Present |
| `SMS_API_KEY` | Prod (Staging test) | `application.yml:133`, `HttpSmsProvider.java:74` | Bearer API key issued by the Egyptian SMS provider | Present |
| `SMS_SENDER_ID` | Prod (Staging test) | `application.yml:134`, `HttpSmsProvider.java:75` | NTRA-registered alphanumeric sender ID (e.g. `TalebSaidi`) | Present |
| `CAPTCHA_ENABLED` | Prod | `application.yml:191` | `true` in Production (requires CSP update `PROD-CFG-08`) | Present |
| `TURNSTILE_SECRET` | Prod | `application.yml:192` | Cloudflare Turnstile server-side verification secret | Present |

---

## 6. Optional AI Question Import, Observability & Encrypted Backups

| Variable Name | Required In | Source in Code | Purpose & Notes | Status in `.env.example` |
|---|---|---|---|---|
| `QUESTION_IMPORT_PROVIDER` | Staging / Prod | `application.yml:204` | `local` (zero external AI calls) or `vision` (requires `QUESTION_IMPORT_VISION_API_KEY`) | **MISSING in `.env.example`** |
| `QUESTION_IMPORT_VISION_API_KEY` | Only if `vision` | `application.yml:206` | Empty when `local`; API key only if AI vision import is enabled | Optional |
| `PROMETHEUS_SCRAPE_TOKEN` | Staging / Prod | `.env.example:66` | Requires implementing Spring scraper auth + mounting token file (`PROD-CFG-09`) | Present (unwired in Java) |
| `GRAFANA_ADMIN_USER` / `GRAFANA_ADMIN_PASSWORD` | Staging / Prod | `docker-compose.prod.yml:151-152` | Strong unique Grafana admin credentials (`127.0.0.1:3001` SSH tunnel only) | Present |
| `ALERT_WEBHOOK_URL` | Prod | `alertmanager.yml:24,28` | Incident channel webhook (requires `envsubst` rendering — `PROD-CFG-09`) | Present |
| `BACKUP_PASSPHRASE` | Prod | `ops/scripts/backup.sh:22` | Stored ALSO in owner's off-site password vault (losing it makes `.dump.enc` unrecoverable!) | Present |
| `BACKUP_RCLONE_REMOTE` | Prod | `ops/scripts/backup.sh:64` | Off-site 3-2-1 encrypted backup target (e.g., Cloudflare R2 / S3 / Backblaze B2) | Present |
