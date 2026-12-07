# PRODUCTION_BACKUP_RESTORE_DR_REPORT — Wave C2 (`PROD-CFG-10`)

- **Branch:** `release/rc-2026-12`
- **Wave C2 Code Commit SHA:** `dfd95a54f444cec3cddb1b48807eb096c33447b3`
- **Verification Date:** 2026-12-07
- **Verdict:** **`PASS — FULL DB + MEDIA DR VERIFIED`**

---

## 1. Unified Backup, Encryption & Disaster Recovery Architecture

### Internal Container Execution (Zero Public PostgreSQL Port)
- Updated `ops/scripts/backup.sh` and `ops/scripts/restore-test.sh` to default to internal container execution (`BACKUP_MODE=auto` -> `docker exec` into `PG_CONTAINER=taleb_prod_postgres`) without publishing PostgreSQL port `5432` to the host or public internet (`PG_PORTS={"5432/tcp":null}`).
- Updated `ops/systemd/taleb-saidi-backup.service` to run with `BACKUP_MODE=docker`, `PG_CONTAINER=taleb_prod_postgres`, `INCLUDE_BASEBACKUP=true`, and `INCLUDE_MEDIA_BACKUP=true`.

### Encryption & Key Separation
- All backup artifacts (logical dump, physical base backup, WAL archive snapshot, and media archive) are encrypted in-stream using **OpenSSL AES-256-CBC with PBKDF2 (`200,000` iterations, salted)** under `umask 077` with atomic `.partial` promotion and `.sha256` integrity sidecars.
- `backup.sh` supports `BACKUP_PASSPHRASE_FILE` stored separately from `BACKUP_DIR` and **actively aborts (`Exit 1`) if the encryption key file resides inside `BACKUP_DIR`**.

### Coordinated Database + Media Recovery Strategy
Restoring PostgreSQL alone without `/app/data/media` would leave broken avatars, course covers, and restricted exam question images (`HTTP 404`). Therefore:
1. `ops/scripts/backup.sh` invokes `ops/scripts/backup-media.sh` in the same backup window (`INCLUDE_MEDIA_BACKUP=true`).
2. `ops/scripts/pitr-restore.sh` supports coordinated `MEDIA_BACKUP_FILE` restoration via `ops/scripts/restore-media.sh` preserving `10001:10001` ownership and `0750` root directory permissions.

---

## 2. End-to-End DR Verification Results

| # | DR Verification Check | Evidence & Measurements | Verdict |
|---|---|---|---|
| 1 | **Encrypted Logical Backup (`pg_dump -Fc`)** | Streamed via `docker exec` (zero public PG port), key file outside `BACKUP_DIR`, `3,568 bytes`, `.sha256` verified `OK` | **PASS** |
| 2 | **Isolated Logical Restore & Row Parity** | Decrypted & restored via `pg_restore --exit-on-error` into ephemeral DB in **`1.78s`**, `COUNTS=2:1==2:1` (`100%` parity) | **PASS** |
| 3 | **Encrypted Physical Base Backup + WAL Snapshot** | `pg_basebackup -Ft -z -X fetch` (`4,248,096 bytes`) + `4` archived WAL segments (`failed_count=0`), both `.sha256` verified `OK` | **PASS** |
| 4 | **Real Point-In-Time Recovery (PITR)** | Promoted isolated PG 18.7 container to exact target `2026-12-07 20:07:43.948851+00` in **`9.11s`**; T1 replayed & FK intact; T2 disaster absent | **PASS** |
| 5 | **Coordinated DB + Media Consistency** | Every `avatar_media_key` in the PITR-recovered DB matched its restored file on disk (`10001:10001:750`) with identical `SHA-256`: `m1-t0.png` (`eb708da8...`) & `m2-t1.png` (`295c5e8d...`), `ALL_DB_MEDIA_CONSISTENT=True` | **PASS** |
| 6 | **Shell Script Syntax Validation** | `bash -n` on `backup.sh`, `restore-test.sh`, `pitr-restore.sh`, `entrypoint-wal.sh`, `00-include-wal-pitr.sh` — all `Exit 0` | **PASS** |
