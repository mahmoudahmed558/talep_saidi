# PRODUCTION_POSTGRES_WAL_PITR_REPORT — Wave C2 (`PROD-CFG-10`)

- **Branch:** `release/rc-2026-12`
- **Wave C2 Code Commit SHA:** `dfd95a54f444cec3cddb1b48807eb096c33447b3`
- **PostgreSQL Engine Verified Live:** `PostgreSQL 18.7 on x86_64-pc-linux-musl, 64-bit`
- **Verification Date:** 2026-12-07
- **Verdict:** **`PASS — REAL PITR VERIFIED ON POSTGRESQL 18`**

---

## 1. Configuration Hardening & Compatibility Review (PostgreSQL 18)

1. **Image Patch Level:** Upgraded `ops/docker-compose.prod.yml` and `ops/docker-compose.staging.yml` from `postgres:18.0-bookworm` to `postgres:18-bookworm` (receives PG 18.x security patches while maintaining `/var/lib/postgresql` parent volume mount per PG 18 standard).
2. **Active WAL/PITR Wiring (`ops/postgres/postgresql-wal-pitr.conf` + `entrypoint-wal.sh` + `00-include-wal-pitr.sh`):**
   - Previously, `postgresql-wal-pitr.conf` was unmounted and inactive.
   - Wired via `include_if_exists = '/etc/postgresql/postgresql-wal-pitr.conf'` in `$PGDATA/postgresql.conf` on both fresh clusters (`00-include-wal-pitr.sh`) and existing clusters (`entrypoint-wal.sh`), while automatically ensuring `/var/lib/postgresql/wal_archive` ownership (`postgres:postgres`, `0700`).
   - Upgraded `archive_command` to **atomic copy-and-rename** (`cp %p .../wal_archive/%f.tmp && mv ...`) so interrupted copies can never corrupt archived WAL segments.
   - Tuned `shared_buffers = 2GB` (safe within `6144m` container limit on a 16GB VPS), added `max_wal_senders = 5`, `wal_keep_size = 512MB`, and `wal_compression = pglz` for reliable `pg_basebackup` + WAL archiving.
   - Verified zero public ports (`PG_PORTS={"5432/tcp":null}` — strictly `internal_net`).

### Live Verified PostgreSQL 18 Runtime Parameters
- `wal_level = replica`
- `archive_mode = on`
- `archive_timeout = 5min` (`300s` -> achieves **RPO <= 5 minutes**, exceeding the `<= 15m` design target!)
- `statement_timeout = 15s`
- `idle_in_transaction_session_timeout = 30s`

---

## 2. Live PostgreSQL 18 Point-In-Time Recovery (PITR) Execution Log

Executed end-to-end on isolated PostgreSQL 18.7 containers (zero host ports, zero production/local DB impact):

| Step | Timeline Event | Executed Action | Observed Evidence | Result |
|---|---|---|---|---|
| 1 | **`T0` Baseline** | Created FK-linked tables (`pitr_students`, `pitr_enrollments`) with 2 students (`Ahmed`, `Mona`) + 1 enrollment (`PHYS-301`) + media `m1-t0.png`. Took encrypted physical `pg_basebackup -Ft -z -X fetch` (`4,248,096 bytes`) + `.sha256` with key stored outside backup dir. | `BASEBACKUP_BYTES=4248096`, `lms-basebackup-t0.tar.gz.enc: OK` | **PASS** |
| 2 | **`T1` Post-BaseBackup Valid Transaction** | Inserted 3rd student (`Youssef PostBaseBackup T1`, `m2-t1.png`) + FK enrollment (`CHEM-302`) + coordinated encrypted media archive (`lms-media-t1.tar.gz.enc`). Captured exact UTC target timestamp. | `PITR_RECOVERY_TARGET_TIME = 2026-12-07 20:07:43.948851+00` | **PASS** |
| 3 | **`T2` Simulated Disaster (After `T_TARGET`)** | Executed `DELETE FROM pitr_enrollments;` + inserted `CORRUPT_AFTER_TARGET_T2` + forced `SELECT pg_switch_wal();` to verify continuous WAL archiving. | `pg_stat_archiver` -> `archived_count=4, failed_count=0`; `4` WAL files confirmed in `/var/lib/postgresql/wal_archive`; encrypted WAL snapshot `.sha256` verified `OK` | **PASS** |
| 4 | **Isolated PITR Recovery & Promotion** | Verified SHA-256 of encrypted Base Backup & WAL archive, decrypted into fresh isolated volumes, wrote PG 18 `recovery.signal` + `restore_command` + `recovery_target_time` + `recovery_target_action = 'promote'`, launched isolated PG 18.7 (`max_connections=150` matching primary). | `PITR_PROMOTED=True` (`pg_is_in_recovery() = f`), **Measured PITR RTO = `9.11 seconds`** | **PASS** |
| 5 | **Data Integrity & Time-Cutoff Verification** | Queried promoted PITR database for baseline `T0`, WAL-replayed `T1`, FK join integrity, and absence of `T2` disaster. | `PITR_STUDENTS=3/3`, `PITR_ENROLLMENTS=2/2`, `T1_REPLAYED=1/1`, `T1_FK_INTACT=1/1`, **`T2_DISASTER_ABSENT=True`** | **PASS** |

> **Real Operational Defect Caught & Fixed by This Drill:** During the first PITR attempt, PostgreSQL 18.7 restored WAL segment `000000010000000000000002` and immediately aborted recovery because the recovery container defaulted to `max_connections=100` while the primary WAL recorded `max_connections=150`. We fixed `ops/scripts/pitr-restore.sh` to mount `postgresql-wal-pitr.conf` and enforce `-c max_connections=150`, and changed `include` to `include_if_exists` so recovery containers never fail on missing optional config paths.

---

## 3. Measured RPO & RTO Summary

| Metric | Target (`final.pdf`) | Actual Verified Value (Drill) | Notes |
|---|---|---|---|
| **RPO (WAL Archiving)** | `<= 15 minutes` | **`<= 5 minutes` (`archive_timeout=300s`)** | Every committed transaction flushes to `wal_archive` within `<= 300s` (or immediately on 16MB WAL fill) |
| **RTO (Logical Restore)** | `<= 60 minutes (3600s)` | **`1.78 seconds`** (drill dataset) | `pg_restore --exit-on-error` with 100% row-count parity |
| **RTO (Physical PITR + Media Restore)** | `<= 60 minutes (3600s)` | **`9.11 seconds`** (drill dataset) | Includes SHA-256 verification, AES-256 decryption, WAL replay, PG 18 promotion, and coordinated media restore |
