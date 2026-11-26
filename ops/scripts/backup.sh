#!/usr/bin/env bash
# ==============================================================================
# Taleb Saidi LMS — Automated AES-256 Encrypted PostgreSQL Backup (OPS-009)
# Reference: final.pdf pp. 117-118
# Required env:
#   PGHOST, PGPORT, PGUSER, PGDATABASE, PGPASSWORD (or ~/.pgpass), BACKUP_PASSPHRASE
# Features:
#   1. Streams pg_dump -Fc directly through AES-256-CBC PBKDF2 (200k iterations) before touching disk
#   2. Enforces umask 077 and atomic non-empty file promotion (.partial -> .dump.enc)
#   3. Writes portable SHA-256 checksum sidecar (.sha256)
#   4. Uploads off-site via rclone when BACKUP_RCLONE_REMOTE is configured (3-2-1 rule)
#   5. Prunes local backups older than KEEP_DAYS and alerts webhook on failure
# ==============================================================================
set -euo pipefail

BACKUP_DIR="${BACKUP_DIR:-/var/backups/lms}"
KEEP_DAYS="${KEEP_DAYS:-14}"
PGHOST="${PGHOST:-localhost}"
PGPORT="${PGPORT:-5432}"
PGUSER="${PGUSER:-postgres}"
: "${PGDATABASE:?PGDATABASE is required}"
: "${BACKUP_PASSPHRASE:?BACKUP_PASSPHRASE is required}"

notify_failure() {
  local msg="$1"
  echo "ERROR: ${msg}" >&2
  if [ -n "${ALERT_WEBHOOK_URL:-}" ]; then
    curl -fsS --max-time 5 -X POST "${ALERT_WEBHOOK_URL}" \
      -H "Content-Type: application/json" \
      -d "{\"service\":\"taleb-saidi-backup\",\"severity\":\"P2\",\"message\":\"${msg}\"}" >/dev/null 2>&1 || true
  fi
}

mkdir -p "$BACKUP_DIR"
umask 077

stamp="$(date -u +%Y%m%dT%H%M%SZ)"
filename="lms-${stamp}.dump.enc"
out="${BACKUP_DIR}/${filename}"
tmp="${out}.partial"

trap 'if [ -f "$tmp" ]; then rm -f "$tmp"; notify_failure "Encrypted PostgreSQL backup failed for ${PGDATABASE}"; fi' EXIT

# 1) Stream custom-format dump directly into OpenSSL AES-256-CBC PBKDF2 encryption
pg_dump -h "$PGHOST" -p "$PGPORT" -U "$PGUSER" --format=custom --no-owner --no-privileges "$PGDATABASE" \
  | openssl enc -aes-256-cbc -pbkdf2 -iter 200000 -salt -pass env:BACKUP_PASSPHRASE -out "$tmp"

# 2) Verify non-empty ciphertext before atomic promotion
if [ ! -s "$tmp" ]; then
  notify_failure "Encrypted backup output is empty"
  rm -f "$tmp"
  exit 1
fi

mv "$tmp" "$out"

# 3) Write portable SHA-256 checksum in the backup directory
(
  cd "$BACKUP_DIR"
  sha256sum "$filename" > "${filename}.sha256"
)

# 4) Off-site upload when rclone remote is configured (3-2-1 backup rule)
if [ -n "${BACKUP_RCLONE_REMOTE:-}" ] && command -v rclone >/dev/null 2>&1; then
  rclone copy "$out" "$BACKUP_RCLONE_REMOTE"
  rclone copy "${out}.sha256" "$BACKUP_RCLONE_REMOTE"
fi

# 5) Local retention cleanup
find "$BACKUP_DIR" -name 'lms-*.dump.enc*' -mtime +"$KEEP_DAYS" -delete 2>/dev/null || true

size_bytes="$(wc -c < "$out" | tr -d '[:space:]')"
echo "OK ${out} (${size_bytes} bytes)"
