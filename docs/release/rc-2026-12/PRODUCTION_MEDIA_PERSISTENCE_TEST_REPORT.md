# PRODUCTION_MEDIA_PERSISTENCE_TEST_REPORT — Wave B (`PROD-CFG-04`)

- **Program:** Taleb Saidi LMS — Production Config Hardening (Wave B)
- **Finding ID:** `PROD-CFG-04` (`P0`, Persistence & Multi-Replica Consistency)
- **Branch:** `release/rc-2026-12` (Wave B Commit: `20c872a06db0baa03b63d64683bf1f90dccec16d`, Parent Wave A: `e9f15fa2dee9765b6ee6c624e21b784fa77eb0bc`)
- **Verification Date:** 2026-12-07
- **Verdict:** **`PASS — FIXED_VERIFIED`**

---

## 1. Root Cause & Architecture Fix

Wave 04 stores user avatars, course covers, lesson thumbnails, and HMAC-restricted exam question images under `${MEDIA_STORAGE_PATH:./data/media}` (`/app/data/media`). Previously:
1. `Dockerfile` created `/app/data/attachments`, `/app/data/temp-code-exports`, and `/app/logs`, omitting `/app/data/media`.
2. `ops/docker-compose.prod.yml` and `ops/docker-compose.staging.yml` did not mount a shared persistent volume for `/app/data/media`, causing uploaded media to disappear on container recreation and return `HTTP 404` when requests landed on the sibling replica (`app-2` vs `app-1`).
3. `.env.example` lacked `MEDIA_STORAGE_PATH` and `MEDIA_HMAC_SECRET`, and no automated encrypted media backup/restore scripts existed.

### Implemented Changes
- **`Dockerfile`:** Created `/app/data/media` with ownership `10001:10001` (`appuser:appgroup`) and mode `0750`.
- **`ops/docker-compose.prod.yml`:** Declared named volume `prod_media`, mounted `prod_media:/app/data/media` on both `app-1` and `app-2`, and explicitly set `MEDIA_STORAGE_PATH=/app/data/media`, `ATTACHMENT_STORAGE_PATH=/app/data/attachments`, and `ACTIVATION_CODE_EXPORT_TEMP_STORAGE_PATH=/app/data/temp-code-exports`.
- **`ops/docker-compose.staging.yml`:** Declared named volume `staging_media`, mounted `staging_media:/app/data/media` on both `app-1` and `app-2`, and set matching explicit storage paths.
- **`.env.example`:** Added `MEDIA_STORAGE_PATH=/app/data/media` and `MEDIA_HMAC_SECRET=<CHANGE_ME_SEPARATE_MEDIA_HMAC_SECRET>` alongside explicit attachment and export paths.
- **`ops/scripts/backup-media.sh` & `ops/scripts/restore-media.sh`:** Added AES-256-CBC PBKDF2 (`200,000` iterations) encrypted `tar.gz` backup and verified restore scripts with `.sha256` sidecar checksum validation, `umask 077`, atomic `.partial` promotion, and `10001:10001` / `0750` ownership preservation.

---

## 2. Live Practical Verification Evidence (Real Docker Compose Stack)

Executed against a real container image built from the updated `Dockerfile` (`taleb-saidi-backend:wave-b-test`, Temurin JRE 21, non-root `USER 10001:10001`) running with `ops/docker-compose.prod.yml` (`app-1` + `app-2` sharing named volume `waveb_e2e_prod_media`, PostgreSQL 18, Redis 7, `SPRING_PROFILES_ACTIVE=prod`).

| # | Test Scenario | Executed Action | Observed Result | Verdict |
|---|---|---|---|---|
| 1 | **Image UID/GID & Directory Mode** | `docker run --rm --entrypoint sh ... stat -c %u:%g:%a:%n /app/data/media` | `uid=10001(appuser) gid=10001(appgroup)`, `/app/data/media` = `10001:10001:750` | **PASS** |
| 2 | **Compose Validation** | `docker compose -f ops/docker-compose.prod.yml --profile migrate config --quiet` & staging equivalent | Exit `0` on both; `prod_media` mounted to both `app-1` & `app-2`; `MEDIA_STORAGE_PATH=/app/data/media` | **PASS** |
| 3 | **Live Upload via `app-1`** | `POST http://127.0.0.1:18081/api/v1/account/avatar` (authenticated `STUDENT`, genuine 16x16 PNG multipart) | `HTTP 200`, `avatarKey=public/avatars/11111111-1111-4111-8111-111111111111/b2bd3236-fbf7-477e-b5da-d059b624aaf4.png` | **PASS** |
| 4 | **Stored File Ownership & Mode** | `docker exec app-1 find /app/data/media -type f -exec stat ...` | `10001:10001:644:86` bytes inside `/app/data/media` (`10001:10001:750`) | **PASS** |
| 5 | **Cross-Replica Read (`app-1` & `app-2`)** | `GET /api/v1/public/media/images/avatars/.../b2bd3236-...png` against `app-1` (`:18081`) and `app-2` (`:18082`) | Both returned `HTTP 200`; `SHA-256` identical: `21939183B2D76D5EEA251AA16B87AA80386A0A113E3C8F3266B2EC077BE00214` | **PASS** |
| 6 | **Container Force-Recreate** | `docker compose up -d --force-recreate --no-deps app-1 app-2` | Both CIDs replaced (`6f419612...` -> `f654e26d...`, `ef33cdee...` -> `400324b6...`); both reached `/actuator/health/readiness` = `UP` | **PASS** |
| 7 | **Post-Recreate Persistence (`app-1` & `app-2`)** | Re-fetched exact same avatar URL from both recreated containers | Both returned `HTTP 200`; `SHA-256` identical (`21939183B2D76D5EEA251AA16B87AA80386A0A113E3C8F3266B2EC077BE00214`) | **PASS** |
| 8 | **Encrypted Media Backup & Restore Drill** | Encrypted `tar.gz` via AES-256-CBC PBKDF2 (`200k`) + `.sha256` verification -> restored into fresh empty volume `waveb_e2e_prod_media_restored` | `lms-media-20261207T181909Z.tar.gz.enc: OK` (`352 bytes`), restored root `10001:10001:750`, restored file `10001:10001:644:86`, `SHA-256` 100% match (`Exit 0`) | **PASS** |
| 9 | **Backup/Restore Script Syntax** | `bash -n ops/scripts/backup-media.sh` & `bash -n ops/scripts/restore-media.sh` | Both Exit `0` | **PASS** |

---

## 3. Production Topology Boundaries & Multi-Host Scale-Out Limits

> [!IMPORTANT]
> **Local Docker Named Volume Scope Limit:**
> A local Docker named volume (`prod_media`) provides durable, POSIX-consistent shared read/write storage across `app-1` and `app-2` **strictly on a single-host Docker Compose deployment** (the approved single-VPS production topology in `ops/docker-compose.prod.yml` / `final.pdf`).
>
> **It does NOT replicate across multiple physical servers or Kubernetes nodes.** If Taleb Saidi LMS later scales horizontally across 2+ application hosts, operators MUST either:
> 1. Replace the local Docker volume driver with a network-attached ReadWriteMany POSIX mount (e.g., NFSv4 / AWS EFS / CephFS / CSI RWX) preserving `10001:10001`, **OR**
> 2. Implement an S3-compatible `MediaImageStorageService` adapter (e.g., Cloudflare R2 / AWS S3 / MinIO) behind the existing `MediaImageStorageService` SPI (zero controller/domain refactoring required).
