#!/usr/bin/env bash
# ==============================================================================
# Taleb Saidi LMS — Encrypted PostgreSQL 18 (Logical + PITR Base/WAL) & Media Backup
# Tasks: OPS-009, PROD-CFG-10 (final.pdf pp. 117-118)
# Modes:
#   - BACKUP_MODE=docker (default when PG_CONTAINER is running): runs pg_dump /
#     pg_basebackup strictly via `docker exec` over internal container network
#     WITHOUT ever publishing PostgreSQL port 5432 to the host or internet.
#   - BACKUP_MODE=direct: connects via PGHOST:PGPORT for non-containerized tests.
# Encryption Key Separation:
#   - Passphrase supplied via BACKUP_PASSPHRASE_FILE (outside BACKUP_DIR) or env
#     BACKUP_PASSPHRASE; script refuses to run if key file resides inside BACKUP_DIR.
# Produces (per run timestamp, umask 077, atomic .partial -> final + .sha256):
#   1. lms-<ts>.dump.enc           (AES-256-CBC PBKDF2 200k logical pg_dump -Fc)
#   2. lms-basebackup-<ts>.tar.gz.enc (optional physical pg_basebackup for PITR)
#   3. lms-wal-<ts>.tar.gz.enc     (optional archived WAL segments snapshot)
#   4. Coordinated media backup via backup-media.sh when INCLUDE_MEDIA_BACKUP=true
# ==============================================================================
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BACKUP_DIR="${BACKUP_DIR:-/var/backups/lms}"
KEEP_DAYS="${KEEP_DAYS:-14}"
BACKUP_MODE="${BACKUP_MODE:-auto}"
DOCKER_BIN="${DOCKER_BIN:-docker}"
PG_CONTAINER="${PG_CONTAINER:-taleb_prod_postgres}"
PGHOST="${PGHOST:-localhost}"
PGPORT="${PGPORT:-5432}"
PGUSER="${PGUSER:-${POSTGRES_OWNER_USER:-lms_owner}}"
PGDATABASE="${PGDATABASE:-${DB_NAME:-taleb_saidi_prod}}"
PGPASSWORD="${PGPASSWORD:-${POSTGRES_PASSWORD:-}}"
INCLUDE_BASEBACKUP="${INCLUDE_BASEBACKUP:-true}"
INCLUDE_WAL_SNAPSHOT="${INCLUDE_WAL_SNAPSHOT:-true}"
INCLUDE_MEDIA_BACKUP="${INCLUDE_MEDIA_BACKUP:-false}"
WAL_ARCHIVE_CONTAINER_DIR="${WAL_ARCHIVE_CONTAINER_DIR:-/var/lib/postgresql/wal_archive}"

mkdir -p "$BACKUP_DIR"
umask 077

# Resolve encryption passphrase and enforce key/backup separation
if [ -n "${BACKUP_PASSPHRASE_FILE:-}" ]; then
  if [ ! -r "$BACKUP_PASSPHRASE_FILE" ]; then
    echo "ERROR: BACKUP_PASSPHRASE_FILE is not readable." >&2
    exit 1
  fi
  real_key_dir="$(cd "$(dirname "$BACKUP_PASSPHRASE_FILE")" && pwd)"
  real_bak_dir="$(cd "$BACKUP_DIR" && pwd)"
  case "$real_key_dir" in
    "$real_bak_dir"|"$real_bak_dir"/*)
      echo "ERROR: Security violation — encryption key file MUST NOT reside inside BACKUP_DIR." >&2
      exit 1
      ;;
  esac
  BACKUP_PASSPHRASE="$(tr -d '\r\n' < "$BACKUP_PASSPHRASE_FILE")"
  export BACKUP_PASSPHRASE
fi
: "${BACKUP_PASSPHRASE:?BACKUP_PASSPHRASE or BACKUP_PASSPHRASE_FILE is required}"
: "${PGDATABASE:?PGDATABASE is required}"

notify_failure() {
  local msg="$1"
  echo "ERROR: ${msg}" >&2
  if [ -n "${ALERT_WEBHOOK_URL:-}" ]; then
    curl -fsS --max-time 5 -X POST "${ALERT_WEBHOOK_URL}" \
      -H "Content-Type: application/json" \
      -d "{\"service\":\"taleb-saidi-backup\",\"severity\":\"P2\",\"message\":\"${msg}\"}" >/dev/null 2>&1 || true
  fi
}

use_docker="false"
if [ "$BACKUP_MODE" = "docker" ]; then
  use_docker="true"
elif [ "$BACKUP_MODE" = "auto" ]; then
  if command -v "$DOCKER_BIN" >/dev/null 2>&1 && "$DOCKER_BIN" inspect -f '{{.State.Running}}' "$PG_CONTAINER" 2>/dev/null | grep -qx "true"; then
    use_docker="true"
  fi
fi

stamp="$(date -u +%Y%m%dT%H%M%SZ)"
active_tmp=""
cleanup_partial() {
  if [ -n "$active_tmp" ] && [ -f "$active_tmp" ]; then
    rm -f "$active_tmp"
    notify_failure "Encrypted PostgreSQL backup failed for ${PGDATABASE}"
  fi
}
trap cleanup_partial EXIT

finalize_encrypted_artifact() {
  local tmp_file="$1"
  local final_file="$2"
  local base_name
  base_name="$(basename "$final_file")"
  if [ ! -s "$tmp_file" ]; then
    notify_failure "Encrypted backup output is empty: ${base_name}"
    rm -f "$tmp_file"
    exit 1
  fi
  mv "$tmp_file" "$final_file"
  active_tmp=""
  (
    cd "$BACKUP_DIR"
    sha256sum "$base_name" > "${base_name}.sha256"
  )
  if [ -n "${BACKUP_RCLONE_REMOTE:-}" ] && command -v rclone >/dev/null 2>&1; then
    rclone copy "$final_file" "$BACKUP_RCLONE_REMOTE"
    rclone copy "${final_file}.sha256" "$BACKUP_RCLONE_REMOTE"
  fi
}

# 1) Logical pg_dump -Fc -> AES-256-CBC PBKDF2 (200k iterations)
dump_name="lms-${stamp}.dump.enc"
dump_out="${BACKUP_DIR}/${dump_name}"
active_tmp="${dump_out}.partial"

if [ "$use_docker" = "true" ]; then
  "$DOCKER_BIN" exec -e "PGPASSWORD=${PGPASSWORD}" "$PG_CONTAINER" \
    pg_dump -U "$PGUSER" --format=custom --no-owner --no-privileges "$PGDATABASE" \
    | openssl enc -aes-256-cbc -pbkdf2 -iter 200000 -salt -pass env:BACKUP_PASSPHRASE -out "$active_tmp"
else
  PGPASSWORD="$PGPASSWORD" pg_dump -h "$PGHOST" -p "$PGPORT" -U "$PGUSER" --format=custom --no-owner --no-privileges "$PGDATABASE" \
    | openssl enc -aes-256-cbc -pbkdf2 -iter 200000 -salt -pass env:BACKUP_PASSPHRASE -out "$active_tmp"
fi
finalize_encrypted_artifact "$active_tmp" "$dump_out"

# 2) Physical PITR Base Backup (pg_basebackup -Ft -z -X fetch) -> AES-256-CBC PBKDF2
if [ "$INCLUDE_BASEBACKUP" = "true" ]; then
  base_name="lms-basebackup-${stamp}.tar.gz.enc"
  base_out="${BACKUP_DIR}/${base_name}"
  active_tmp="${base_out}.partial"
  if [ "$use_docker" = "true" ]; then
    "$DOCKER_BIN" exec -e "PGPASSWORD=${PGPASSWORD}" "$PG_CONTAINER" \
      pg_basebackup -U "$PGUSER" -D - -Ft -z -X fetch --checkpoint=fast \
      | openssl enc -aes-256-cbc -pbkdf2 -iter 200000 -salt -pass env:BACKUP_PASSPHRASE -out "$active_tmp"
  else
    PGPASSWORD="$PGPASSWORD" pg_basebackup -h "$PGHOST" -p "$PGPORT" -U "$PGUSER" -D - -Ft -z -X fetch --checkpoint=fast \
      | openssl enc -aes-256-cbc -pbkdf2 -iter 200000 -salt -pass env:BACKUP_PASSPHRASE -out "$active_tmp"
  fi
  finalize_encrypted_artifact "$active_tmp" "$base_out"
fi

# 3) Encrypted WAL Archive Snapshot (when WAL archive directory is present inside container)
if [ "$INCLUDE_WAL_SNAPSHOT" = "true" ] && [ "$use_docker" = "true" ]; then
  if "$DOCKER_BIN" exec "$PG_CONTAINER" sh -c "[ -d '${WAL_ARCHIVE_CONTAINER_DIR}' ] && [ -n \"\$(ls -A '${WAL_ARCHIVE_CONTAINER_DIR}' 2>/dev/null)\" ]"; then
    wal_name="lms-wal-${stamp}.tar.gz.enc"
    wal_out="${BACKUP_DIR}/${wal_name}"
    active_tmp="${wal_out}.partial"
    "$DOCKER_BIN" exec "$PG_CONTAINER" tar -C "$WAL_ARCHIVE_CONTAINER_DIR" -czf - . \
      | openssl enc -aes-256-cbc -pbkdf2 -iter 200000 -salt -pass env:BACKUP_PASSPHRASE -out "$active_tmp"
    finalize_encrypted_artifact "$active_tmp" "$wal_out"
  fi
fi

# 4) Coordinated Media Storage Backup (aligns DB snapshot & /app/data/media recovery window)
if [ "$INCLUDE_MEDIA_BACKUP" = "true" ] && [ -x "${SCRIPT_DIR}/backup-media.sh" ]; then
  if [ -n "${MEDIA_DOCKER_VOLUME:-}" ] || [ -n "${MEDIA_DIR:-}" ]; then
    BACKUP_DIR="${BACKUP_DIR}/media" "${SCRIPT_DIR}/backup-media.sh"
  fi
fi

# 5) Retention pruning
find "$BACKUP_DIR" -maxdepth 1 \( -name 'lms-*.dump.enc*' -o -name 'lms-basebackup-*.tar.gz.enc*' -o -name 'lms-wal-*.tar.gz.enc*' \) -mtime +"$KEEP_DAYS" -delete 2>/dev/null || true

size_bytes="$(wc -c < "$dump_out" | tr -d '[:space:]')"
echo "OK ${dump_out} (${size_bytes} bytes, mode=$([ "$use_docker" = "true" ] && echo docker || echo direct))"
