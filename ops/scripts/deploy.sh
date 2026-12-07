#!/usr/bin/env bash
# ==============================================================================
# Taleb Saidi LMS — Zero-Downtime Rolling Deployment & Auto-Rollback (OPS-005)
# Reference: final.pdf pp. 113-114
# Usage:
#   APP_VERSION=1.4.2 ./ops/scripts/deploy.sh
# Optional overrides (for Staging or automated rollback testing):
#   COMPOSE_FILE=ops/docker-compose.staging.yml
#   DOCKER_BIN=docker
#   SMOKE_URL=http://127.0.0.1/nginx-health
# ==============================================================================
set -euo pipefail

: "${APP_VERSION:?APP_VERSION is required (e.g. 1.0.0 or git SHA)}"

DOCKER_BIN="${DOCKER_BIN:-docker}"
COMPOSE_FILE="${COMPOSE_FILE:-ops/docker-compose.prod.yml}"
SERVICES=(app-1 app-2)
WAIT_SECONDS="${WAIT_SECONDS:-120}"
POLL_INTERVAL="${POLL_INTERVAL:-3}"
PREV_FILE="${PREV_FILE:-.last_good_version}"
BACKUP_SCRIPT="${BACKUP_SCRIPT:-./ops/scripts/backup.sh}"
SMOKE_URL="${SMOKE_URL:-}"

if [ "${EXAM_CODE_FREEZE:-false}" = "true" ] && [ "${EMERGENCY_HOTFIX_APPROVED:-false}" != "true" ]; then
  echo "BLOCKED: EXAM_CODE_FREEZE is active (OPS-012). Set EMERGENCY_HOTFIX_APPROVED=true only for approved Sev-1 fixes." >&2
  exit 2
fi

PREV_VERSION=""
if [ -f "$PREV_FILE" ]; then
  PREV_VERSION="$(tr -d '\r\n' < "$PREV_FILE" || true)"
fi

compose_cmd() {
  "$DOCKER_BIN" compose -f "$COMPOSE_FILE" "$@"
}

wait_healthy() {
  local svc="$1" cid="" status="" deadline=$((SECONDS + WAIT_SECONDS))
  cid="$(compose_cmd ps -q "$svc")"
  [ -n "$cid" ] || return 1
  while [ $SECONDS -lt $deadline ]; do
    status="$("$DOCKER_BIN" inspect --format '{{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}' "$cid")"
    if [ "$status" = "healthy" ]; then
      return 0
    fi
    if [ "$status" = "unhealthy" ]; then
      return 1
    fi
    sleep "$POLL_INTERVAL"
  done
  return 1
}

rollback() {
  echo "!! DEPLOY FAILED for version ${APP_VERSION}. Rolling back to: ${PREV_VERSION:-<none>}" >&2
  if [ -n "$PREV_VERSION" ]; then
    export APP_VERSION="$PREV_VERSION"
    compose_cmd up -d --no-deps "${SERVICES[@]}" || true
  fi
  exit 1
}

echo "== 1) Pre-deployment backup check"
if [ "${SKIP_PRE_DEPLOY_BACKUP:-false}" != "true" ] && [ -x "$BACKUP_SCRIPT" ] && [ -n "${BACKUP_PASSPHRASE:-}" ]; then
  "$BACKUP_SCRIPT"
else
  echo "   (Pre-deploy backup skipped or delegated to managed scheduled backup)"
fi

echo "== 2) Pulling release image version ${APP_VERSION}"
compose_cmd pull "${SERVICES[@]}"

echo "== 3) Running isolated Flyway migrations as lms_owner (db-migrate job)"
if ! compose_cmd --profile migrate run --rm db-migrate; then
  echo "!! MIGRATION FAILED for version ${APP_VERSION}. Aborting rollout before touching ${SERVICES[*]}." >&2
  exit 1
fi

echo "== 4) Rolling update one replica at a time (zero student downtime; runtime runs as lms_app in validate-only mode)"
for svc in "${SERVICES[@]}"; do
  echo "   -> Updating ${svc} to ${APP_VERSION}"
  compose_cmd up -d --no-deps "$svc"
  wait_healthy "$svc" || rollback
done

if [ -n "$SMOKE_URL" ]; then
  echo "== 5) Running post-deploy smoke test: ${SMOKE_URL}"
  curl -fsS --max-time 10 "$SMOKE_URL" >/dev/null || rollback
fi

printf '%s\n' "$APP_VERSION" > "$PREV_FILE"
echo "OK: Version ${APP_VERSION} is healthy across all replicas (${SERVICES[*]})"
