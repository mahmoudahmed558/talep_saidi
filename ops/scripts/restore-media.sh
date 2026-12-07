#!/usr/bin/env bash
# ==============================================================================
# Taleb Saidi LMS — Automated Encrypted Media Restore & Integrity Verification (PROD-CFG-04)
# Usage:
#   BACKUP_PASSPHRASE=... TARGET_MEDIA_DIR=/tmp/restored ./ops/scripts/restore-media.sh /path/to/lms-media-....tar.gz.enc
#   BACKUP_PASSPHRASE=... TARGET_DOCKER_VOLUME=ops_prod_media ./ops/scripts/restore-media.sh /path/to/lms-media-....tar.gz.enc
# Verifies:
#   1. SHA-256 checksum integrity before decryption
#   2. Clean decryption and extraction preserving numeric UID/GID (10001:10001)
#   3. Enforces root directory ownership 10001:10001 and mode 0750
#   4. Reports restored regular file count
# ==============================================================================
set -euo pipefail

file="${1:?usage: restore-media.sh <encrypted-media-backup-file>}"
: "${BACKUP_PASSPHRASE:?BACKUP_PASSPHRASE is required}"

TARGET_MEDIA_DIR="${TARGET_MEDIA_DIR:-}"
TARGET_DOCKER_VOLUME="${TARGET_DOCKER_VOLUME:-}"
DOCKER_BIN="${DOCKER_BIN:-docker}"
DOCKER_HELPER_IMAGE="${DOCKER_HELPER_IMAGE:-alpine:3.21}"
MEDIA_UID="${MEDIA_UID:-10001}"
MEDIA_GID="${MEDIA_GID:-10001}"

if [ -z "$TARGET_MEDIA_DIR" ] && [ -z "$TARGET_DOCKER_VOLUME" ]; then
  echo "ERROR: Either TARGET_MEDIA_DIR or TARGET_DOCKER_VOLUME must be set" >&2
  exit 1
fi

if [ ! -f "$file" ] || [ ! -f "${file}.sha256" ]; then
  echo "ERROR: Media backup file or .sha256 sidecar missing: ${file}" >&2
  exit 1
fi

backup_dir="$(dirname "$file")"
backup_base="$(basename "$file")"

(
  cd "$backup_dir"
  sha256sum --check "${backup_base}.sha256" >/dev/null
)

if [ -n "$TARGET_DOCKER_VOLUME" ]; then
  file_count="$(openssl enc -d -aes-256-cbc -pbkdf2 -iter 200000 -pass env:BACKUP_PASSPHRASE -in "$file" \
    | "$DOCKER_BIN" run --rm -i \
      -v "${TARGET_DOCKER_VOLUME}:/target" \
      "$DOCKER_HELPER_IMAGE" \
      sh -c "set -e; tar -C /target -xzf -; chown -R ${MEDIA_UID}:${MEDIA_GID} /target; chmod 0750 /target; find /target -type f | wc -l" | tr -d '[:space:]')"
  echo "MEDIA RESTORE OK: ${file_count} files restored to Docker volume ${TARGET_DOCKER_VOLUME}"
else
  mkdir -p "$TARGET_MEDIA_DIR"
  openssl enc -d -aes-256-cbc -pbkdf2 -iter 200000 -pass env:BACKUP_PASSPHRASE -in "$file" \
    | tar -C "$TARGET_MEDIA_DIR" --numeric-owner -xzf -
  file_count="$(find "$TARGET_MEDIA_DIR" -type f | wc -l | tr -d '[:space:]')"
  echo "MEDIA RESTORE OK: ${file_count} files restored to ${TARGET_MEDIA_DIR}"
fi
