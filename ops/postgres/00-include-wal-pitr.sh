#!/bin/sh
# Wired during fresh initdb to activate /etc/postgresql/postgresql-wal-pitr.conf (PROD-CFG-10)
set -eu
WAL_CONF="/etc/postgresql/postgresql-wal-pitr.conf"
if [ -n "${PGDATA:-}" ] && [ -f "${PGDATA}/postgresql.conf" ] && [ -f "$WAL_CONF" ]; then
  if ! grep -Fq "$WAL_CONF" "${PGDATA}/postgresql.conf"; then
    printf '\n# Taleb Saidi LMS WAL/PITR config (PROD-CFG-10)\ninclude_if_exists = '\''%s'\''\n' "$WAL_CONF" >> "${PGDATA}/postgresql.conf"
  fi
fi
