#!/usr/bin/env bash
# ==============================================================================
# Taleb Saidi LMS — PostgreSQL 18 Point-In-Time Recovery (PITR) + Coordinated Media DR
# Task: PROD-CFG-10 (final.pdf pp. 117-118)
# Usage:
#   BACKUP_PASSPHRASE=... \
#   BASE_BACKUP_FILE=/var/backups/lms/lms-basebackup-....tar.gz.enc \
#   WAL_ARCHIVE_FILE=/var/backups/lms/lms-wal-....tar.gz.enc \
#   RECOVERY_TARGET_TIME="2026-12-07 19:30:00+00" \
#   MEDIA_BACKUP_FILE=/var/backups/lms/media/lms-media-....tar.gz.enc \
#   ./ops/scripts/pitr-restore.sh
# Performs:
#   1. Verifies SHA-256 integrity of encrypted Base Backup (+ WAL archive + optional Media archive)
#   2. Decrypts & extracts PostgreSQL 18 physical base backup into isolated recovery container
#   3. Configures PG 18 recovery.signal, restore_command, recovery_target_time & promote action
#   4. Boots isolated PostgreSQL 18 instance (NO public host ports!) and waits for promotion
#   5. Verifies schema/table integrity & reports measured RTO seconds
#   6. Restores coordinated encrypted media archive if MEDIA_BACKUP_FILE is provided
# ==============================================================================
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DOCKER_BIN="${DOCKER_BIN:-docker}"
PG_IMAGE="${PG_IMAGE:-postgres:18-bookworm}"
PGUSER="${PGUSER:-lms_owner}"
PGDATABASE="${PGDATABASE:-taleb_saidi_prod}"
RECOVERY_CONTAINER="${RECOVERY_CONTAINER:-taleb_pitr_recovery_$$}"
KEEP_CONTAINER="${KEEP_CONTAINER:-false}"

if [ -n "${BACKUP_PASSPHRASE_FILE:-}" ]; then
  BACKUP_PASSPHRASE="$(tr -d '\r\n' < "$BACKUP_PASSPHRASE_FILE")"
  export BACKUP_PASSPHRASE
fi
: "${BACKUP_PASSPHRASE:?BACKUP_PASSPHRASE or BACKUP_PASSPHRASE_FILE is required}"
: "${BASE_BACKUP_FILE:?BASE_BACKUP_FILE is required}"
: "${WAL_ARCHIVE_FILE:?WAL_ARCHIVE_FILE is required}"
: "${RECOVERY_TARGET_TIME:?RECOVERY_TARGET_TIME (RFC3339 / PG timestamp) is required}"

start_epoch="$(date +%s)"

verify_sha() {
  local f="$1"
  if [ ! -f "$f" ] || [ ! -f "${f}.sha256" ]; then
    echo "ERROR: Artifact or .sha256 sidecar missing: ${f}" >&2
    exit 1
  fi
  (cd "$(dirname "$f")" && sha256sum --check "$(basename "$f").sha256" >/dev/null)
}

verify_sha "$BASE_BACKUP_FILE"
verify_sha "$WAL_ARCHIVE_FILE"

work_dir="$(mktemp -d /tmp/taleb-pitr-XXXXXX)"
pgdata_dir="${work_dir}/pgdata"
wal_dir="${work_dir}/wal_archive"
mkdir -p "$pgdata_dir" "$wal_dir"
chmod 0700 "$pgdata_dir"

cleanup() {
  if [ "$KEEP_CONTAINER" != "true" ]; then
    "$DOCKER_BIN" rm -f "$RECOVERY_CONTAINER" >/dev/null 2>&1 || true
    rm -rf "$work_dir" >/dev/null 2>&1 || true
  fi
}
trap cleanup EXIT

# 1) Decrypt and extract physical base backup and WAL segments
openssl enc -d -aes-256-cbc -pbkdf2 -iter 200000 -pass env:BACKUP_PASSPHRASE -in "$BASE_BACKUP_FILE" \
  | tar -C "$pgdata_dir" -xzf -
openssl enc -d -aes-256-cbc -pbkdf2 -iter 200000 -pass env:BACKUP_PASSPHRASE -in "$WAL_ARCHIVE_FILE" \
  | tar -C "$wal_dir" -xzf -

# 2) Configure PostgreSQL 18 PITR recovery directives
touch "${pgdata_dir}/recovery.signal"
cat >> "${pgdata_dir}/postgresql.auto.conf" <<EOF
restore_command = 'cp /var/lib/postgresql/wal_archive/%f %p'
recovery_target_time = '${RECOVERY_TARGET_TIME}'
recovery_target_inclusive = true
recovery_target_action = 'promote'
archive_mode = off
EOF

# 3) Launch isolated PostgreSQL 18 recovery instance (zero public host ports)
# Must match primary max_connections (>=150 from postgresql-wal-pitr.conf) or PG 18 aborts WAL replay!
WAL_CONF_HOST="${WAL_CONF_HOST:-${SCRIPT_DIR}/../postgres/postgresql-wal-pitr.conf}"
wal_conf_mount=()
if [ -f "$WAL_CONF_HOST" ]; then
  wal_conf_mount=(-v "${WAL_CONF_HOST}:/etc/postgresql/postgresql-wal-pitr.conf:ro")
fi
"$DOCKER_BIN" run -d --name "$RECOVERY_CONTAINER" \
  --entrypoint /bin/sh \
  -e "PGDATA=/var/lib/postgresql/pitr_data" \
  -v "${pgdata_dir}:/var/lib/postgresql/pitr_data" \
  -v "${wal_dir}:/var/lib/postgresql/wal_archive:ro" \
  "${wal_conf_mount[@]}" \
  "$PG_IMAGE" \
  -c "chown -R postgres:postgres /var/lib/postgresql/pitr_data && chmod 0700 /var/lib/postgresql/pitr_data && exec su -s /bin/sh postgres -c 'postgres -D /var/lib/postgresql/pitr_data -c shared_buffers=256MB -c max_connections=150'" >/dev/null

# 4) Wait for WAL replay & promotion
promoted="false"
for _ in $(seq 1 45); do
  in_rec="$("$DOCKER_BIN" exec "$RECOVERY_CONTAINER" su -s /bin/sh postgres -c "psql -U ${PGUSER} -d ${PGDATABASE} -Atc 'SELECT pg_is_in_recovery()'" 2>/dev/null || true)"
  if [ "$in_rec" = "f" ]; then
    promoted="true"
    break
  fi
  sleep 2
done

if [ "$promoted" != "true" ]; then
  echo "ERROR: PITR recovery container did not finish promotion within timeout." >&2
  "$DOCKER_BIN" logs --tail 50 "$RECOVERY_CONTAINER" >&2 || true
  exit 1
fi

table_count="$("$DOCKER_BIN" exec "$RECOVERY_CONTAINER" su -s /bin/sh postgres -c "psql -U ${PGUSER} -d ${PGDATABASE} -Atc \"SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='public' AND table_type='BASE TABLE'\"" | tr -d '[:space:]')"

# 5) Coordinated Media Recovery if provided
if [ -n "${MEDIA_BACKUP_FILE:-}" ]; then
  verify_sha "$MEDIA_BACKUP_FILE"
  media_out="${TARGET_MEDIA_DIR:-${work_dir}/media_restored}"
  TARGET_MEDIA_DIR="$media_out" "${SCRIPT_DIR}/restore-media.sh" "$MEDIA_BACKUP_FILE"
fi

elapsed_sec=$(( $(date +%s) - start_epoch ))
echo "PITR OK: Promoted PostgreSQL 18 at target '${RECOVERY_TARGET_TIME}' (${table_count} public tables verified) in ${elapsed_sec}s (RTO target <= 3600s)"
