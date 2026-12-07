#!/usr/bin/env bash
# ==============================================================================
# Taleb Saidi LMS — Automated AES-256 Encrypted Media Storage Backup (PROD-CFG-04)
# Supports either:
#   1. Host/mounted media directory: MEDIA_DIR=/app/data/media ./ops/scripts/backup-media.sh
#   2. Docker named volume:          MEDIA_DOCKER_VOLUME=ops_prod_media ./ops/scripts/backup-media.sh
# Required env:
#   BACKUP_PASSPHRASE
# Features:
#   - Preserves UID/GID (10001:10001) and directory structure via numeric tar archive
#   - Streams tar.gz directly through AES-256-CBC PBKDF2 (200k iterations)
#   - Enforces umask 077, atomic .partial promotion, and SHA-256 checksum sidecar
#   - Optional off-site rclone upload and local retention pruning
# ==============================================================================
set -euo pipefail

BACKUP_DIR="${BACKUP_DIR:-/var/backups/lms/media}"
KEEP_DAYS="${KEEP_DAYS:-14}"
MEDIA_DIR="${MEDIA_DIR:-}"
MEDIA_DOCKER_VOLUME="${MEDIA_DOCKER_VOLUME:-}"
DOCKER_BIN="${DOCKER_BIN:-docker}"
DOCKER_HELPER_IMAGE="${DOCKER_HELPER_IMAGE:-alpine:3.21}"
: "${BACKUP_PASSPHRASE:?BACKUP_PASSPHRASE is required}"

if [ -z "$MEDIA_DIR" ] && [ -z "$MEDIA_DOCKER_VOLUME" ]; then
  echo "ERROR: Either MEDIA_DIR or MEDIA_DOCKER_VOLUME must be set" >&2
  exit 1
fi

mkdir -p "$BACKUP_DIR"
umask 077

stamp="$(date -u +%Y%m%dT%H%M%SZ)"
filename="lms-media-${stamp}.tar.gz.enc"
out="${BACKUP_DIR}/${filename}"
tmp="${out}.partial"

trap 'if [ -f "$tmp" ]; then rm -f "$tmp"; echo "ERROR: Encrypted media backup failed" >&2; fi' EXIT

if [ -n "$MEDIA_DOCKER_VOLUME" ]; then
  "$DOCKER_BIN" run --rm \
    -v "${MEDIA_DOCKER_VOLUME}:/source:ro" \
    "$DOCKER_HELPER_IMAGE" \
    sh -c 'tar -C /source -czf - .' \
    | openssl enc -aes-256-cbc -pbkdf2 -iter 200000 -salt -pass env:BACKUP_PASSPHRASE -out "$tmp"
else
  if [ ! -d "$MEDIA_DIR" ]; then
    echo "ERROR: MEDIA_DIR does not exist: ${MEDIA_DIR}" >&2
    exit 1
  fi
  tar -C "$MEDIA_DIR" --numeric-owner -czf - . \
    | openssl enc -aes-256-cbc -pbkdf2 -iter 200000 -salt -pass env:BACKUP_PASSPHRASE -out "$tmp"
fi

if [ ! -s "$tmp" ]; then
  echo "ERROR: Encrypted media backup output is empty" >&2
  rm -f "$tmp"
  exit 1
fi

mv "$tmp" "$out"

(
  cd "$BACKUP_DIR"
  sha256sum "$filename" > "${filename}.sha256"
)

if [ -n "${BACKUP_RCLONE_REMOTE:-}" ] && command -v rclone >/dev/null 2>&1; then
  rclone copy "$out" "$BACKUP_RCLONE_REMOTE"
  rclone copy "${out}.sha256" "$BACKUP_RCLONE_REMOTE"
fi

find "$BACKUP_DIR" -name 'lms-media-*.tar.gz.enc*' -mtime +"$KEEP_DAYS" -delete 2>/dev/null || true

size_bytes="$(wc -c < "$out" | tr -d '[:space:]')"
echo "OK ${out} (${size_bytes} bytes)"
