#!/usr/bin/env bash
# ==============================================================================
# Taleb Saidi LMS — Automated Encrypted Backup Restore & Row-Count Verification (OPS-009, QA-014)
# Reference: final.pdf pp. 117-118
# Usage:
#   PGDATABASE=taleb_saidi BACKUP_PASSPHRASE=... ./ops/scripts/restore-test.sh /path/to/lms-....dump.enc
# Verifies:
#   1. SHA-256 checksum integrity before decryption
#   2. Clean decryption + pg_restore --exit-on-error into an isolated temporary DB
#   3. Exact row-count parity across all public BASE TABLEs between source and restored DB
#   4. Automatic cleanup of the temporary restore database on EXIT
# ==============================================================================
set -euo pipefail

file="${1:?usage: restore-test.sh <encrypted-backup-file>}"
: "${BACKUP_PASSPHRASE:?BACKUP_PASSPHRASE is required}"
src_db="${PGDATABASE:?PGDATABASE (source) is required}"

PGHOST="${PGHOST:-localhost}"
PGPORT="${PGPORT:-5432}"
PGUSER="${PGUSER:-postgres}"
MAINT_DB="${MAINT_DB:-postgres}"

start_epoch="$(date +%s)"

if [ ! -f "$file" ] || [ ! -f "${file}.sha256" ]; then
  echo "ERROR: Backup file or .sha256 sidecar missing: ${file}" >&2
  exit 1
fi

backup_dir="$(dirname "$file")"
backup_base="$(basename "$file")"

# 1) Verify SHA-256 integrity
(
  cd "$backup_dir"
  sha256sum --check "${backup_base}.sha256" >/dev/null
)

# 2) Create ephemeral restore database with guaranteed cleanup
tmp_db="restore_test_$(date +%s)_$$"
psql -h "$PGHOST" -p "$PGPORT" -U "$PGUSER" -d "$MAINT_DB" -v ON_ERROR_STOP=1 \
  -c "CREATE DATABASE \"${tmp_db}\" WITH ENCODING 'UTF8';" >/dev/null

cleanup() {
  psql -h "$PGHOST" -p "$PGPORT" -U "$PGUSER" -d "$MAINT_DB" \
    -c "DROP DATABASE IF EXISTS \"${tmp_db}\" WITH (FORCE);" >/dev/null 2>&1 || true
}
trap cleanup EXIT

# 3) Decrypt and restore into clean database
openssl enc -d -aes-256-cbc -pbkdf2 -iter 200000 -pass env:BACKUP_PASSPHRASE -in "$file" \
  | pg_restore -h "$PGHOST" -p "$PGPORT" -U "$PGUSER" --no-owner --no-privileges --exit-on-error -d "$tmp_db"

# 4) Compare exact per-table row counts across every BASE TABLE in public schema
count_sql="SELECT table_name||':'||(xpath('/row/c/text()', query_to_xml(format('SELECT count(*) AS c FROM %I', table_name), false, true, '')))[1]::text
           FROM information_schema.tables
           WHERE table_schema='public' AND table_type='BASE TABLE'
           ORDER BY 1"

src_counts="$(psql -h "$PGHOST" -p "$PGPORT" -U "$PGUSER" -d "$src_db" -Atc "$count_sql")"
dst_counts="$(psql -h "$PGHOST" -p "$PGPORT" -U "$PGUSER" -d "$tmp_db" -Atc "$count_sql")"

if [ "$src_counts" != "$dst_counts" ]; then
  echo "RESTORE MISMATCH: source and restored table counts differ!" >&2
  diff -u <(printf '%s\n' "$src_counts") <(printf '%s\n' "$dst_counts") >&2 || true
  exit 2
fi

table_total="$(printf '%s\n' "$dst_counts" | grep -c ':' || true)"
elapsed_sec=$(( $(date +%s) - start_epoch ))
echo "RESTORE OK: ${table_total} tables verified with 100% row-count parity in ${elapsed_sec}s (RTO target <= 3600s)"
