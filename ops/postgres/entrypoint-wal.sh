#!/bin/sh
# ==============================================================================
# Taleb Saidi LMS — PostgreSQL 18 WAL/PITR Entrypoint Wrapper (PROD-CFG-10)
# Ensures:
#   1. /var/lib/postgresql/wal_archive is owned by postgres:postgres (0700)
#      even on a brand-new Docker named volume.
#   2. Existing PGDATA clusters include /etc/postgresql/postgresql-wal-pitr.conf
#      (fresh clusters also wire it via /docker-entrypoint-initdb.d/00-include-wal-pitr.sh).
#   3. Delegates cleanly to official PostgreSQL docker-entrypoint.sh.
# ==============================================================================
set -eu

WAL_DIR="/var/lib/postgresql/wal_archive"
WAL_CONF="/etc/postgresql/postgresql-wal-pitr.conf"
INCLUDE_LINE="include_if_exists = '${WAL_CONF}'"

if [ "$(id -u)" = "0" ]; then
  mkdir -p "$WAL_DIR"
  chown -R postgres:postgres "$WAL_DIR"
  chmod 0700 "$WAL_DIR"
fi

if [ -n "${PGDATA:-}" ] && [ -f "${PGDATA}/postgresql.conf" ] && [ -f "$WAL_CONF" ]; then
  if ! grep -Fq "$WAL_CONF" "${PGDATA}/postgresql.conf"; then
    printf '\n# Taleb Saidi LMS WAL/PITR config (PROD-CFG-10)\n%s\n' "$INCLUDE_LINE" >> "${PGDATA}/postgresql.conf"
  fi
fi

exec /usr/local/bin/docker-entrypoint.sh "$@"
