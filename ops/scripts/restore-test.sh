#!/usr/bin/env bash
# ==============================================================================
# Taleb Saidi LMS — Automated Encrypted Backup Restore & Row-Count Verification
# Tasks: OPS-009, QA-014, PROD-CFG-10 (final.pdf pp. 117-118)
# Supports both:
#   - Internal container execution via PG_CONTAINER (zero public PostgreSQL port!)
#   - Direct TCP execution via PGHOST:PGPORT
# Verifies:
#   1. SHA-256 checksum integrity before decryption
#   2. Clean decryption + pg_restore --exit-on-error into an isolated temporary DB
#   3. Exact row-count parity across all public BASE TABLEs between source & restored DB
#   4. Automatic cleanup of the temporary restore database on EXIT
# ==============================================================================
set -euo pipefail

file="${1:?usage: restore-test.sh <encrypted-backup-file>}"
BACKUP_MODE="${BACKUP_MODE:-auto}"
DOCKER_BIN="${DOCKER_BIN:-docker}"
PG_CONTAINER="${PG_CONTAINER:-taleb_prod_postgres}"
PGHOST="${PGHOST:-localhost}"
PGPORT="${PGPORT:-5432}"
PGUSER="${PGUSER:-${POSTGRES_OWNER_USER:-lms_owner}}"
PGPASSWORD="${PGPASSWORD:-${POSTGRES_PASSWORD:-}}"
MAINT_DB="${MAINT_DB:-postgres}"
src_db="${PGDATABASE:-${DB_NAME:?PGDATABASE (source) is required}}"

if [ -n "${BACKUP_PASSPHRASE_FILE:-}" ]; then
  BACKUP_PASSPHRASE="$(tr -d '\r\n' < "$BACKUP_PASSPHRASE_FILE")"
  export BACKUP_PASSPHRASE
fi
: "${BACKUP_PASSPHRASE:?BACKUP_PASSPHRASE or BACKUP_PASSPHRASE_FILE is required}"

start_epoch="$(date +%s)"

if [ ! -f "$file" ] || [ ! -f "${file}.sha256" ]; then
  echo "ERROR: Backup file or .sha256 sidecar missing: ${file}" >&2
  exit 1
fi

use_docker="false"
if [ "$BACKUP_MODE" = "docker" ]; then
  use_docker="true"
elif [ "$BACKUP_MODE" = "auto" ]; then
  if command -v "$DOCKER_BIN" >/dev/null 2>&1 && "$DOCKER_BIN" inspect -f '{{.State.Running}}' "$PG_CONTAINER" 2>/dev/null | grep -qx "true"; then
    use_docker="true"
  fi
fi

run_psql() {
  local db="$1"
  shift
  if [ "$use_docker" = "true" ]; then
    "$DOCKER_BIN" exec -e "PGPASSWORD=${PGPASSWORD}" "$PG_CONTAINER" psql -U "$PGUSER" -d "$db" "$@"
  else
    PGPASSWORD="$PGPASSWORD" psql -h "$PGHOST" -p "$PGPORT" -U "$PGUSER" -d "$db" "$@"
  fi
}

backup_dir="$(dirname "$file")"
backup_base="$(basename "$file")"

# 1) Verify SHA-256 integrity
(
  cd "$backup_dir"
  sha256sum --check "${backup_base}.sha256" >/dev/null
)

# 2) Create ephemeral restore database with guaranteed cleanup
tmp_db="restore_test_$(date +%s)_$$"
run_psql "$MAINT_DB" -v ON_ERROR_STOP=1 -c "CREATE DATABASE \"${tmp_db}\" WITH ENCODING 'UTF8';" >/dev/null

cleanup() {
  run_psql "$MAINT_DB" -c "DROP DATABASE IF EXISTS \"${tmp_db}\" WITH (FORCE);" >/dev/null 2>&1 || true
}
trap cleanup EXIT

# 3) Decrypt and restore into isolated database
if [ "$use_docker" = "true" ]; then
  openssl enc -d -aes-256-cbc -pbkdf2 -iter 200000 -pass env:BACKUP_PASSPHRASE -in "$file" \
    | "$DOCKER_BIN" exec -i -e "PGPASSWORD=${PGPASSWORD}" "$PG_CONTAINER" \
      pg_restore -U "$PGUSER" --no-owner --no-privileges --exit-on-error -d "$tmp_db"
else
  openssl enc -d -aes-256-cbc -pbkdf2 -iter 200000 -pass env:BACKUP_PASSPHRASE -in "$file" \
    | PGPASSWORD="$PGPASSWORD" pg_restore -h "$PGHOST" -p "$PGPORT" -U "$PGUSER" --no-owner --no-privileges --exit-on-error -d "$tmp_db"
fi

# 4) Compare exact per-table row counts across every BASE TABLE in public schema
count_sql="SELECT table_name||':'||(xpath('/row/c/text()', query_to_xml(format('SELECT count(*) AS c FROM %I', table_name), false, true, '')))[1]::text
           FROM information_schema.tables
           WHERE table_schema='public' AND table_type='BASE TABLE'
           ORDER BY 1"

src_counts="$(run_psql "$src_db" -Atc "$count_sql")"
dst_counts="$(run_psql "$tmp_db" -Atc "$count_sql")"

if [ "$src_counts" != "$dst_counts" ]; then
  echo "RESTORE MISMATCH: source and restored table counts differ!" >&2
  diff -u <(printf '%s\n' "$src_counts") <(printf '%s\n' "$dst_counts") >&2 || true
  exit 2
fi

table_total="$(printf '%s\n' "$dst_counts" | grep -c ':' || true)"
elapsed_sec=$(( $(date +%s) - start_epoch ))
echo "RESTORE OK: ${table_total} tables verified with 100% row-count parity in ${elapsed_sec}s (mode=$([ "$use_docker" = "true" ] && echo docker || echo direct), RTO target <= 3600s)"
