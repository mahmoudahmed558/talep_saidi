#!/usr/bin/env bash
# ==============================================================================
# Taleb Saidi LMS — Staging Pre-Flight Gate (EXT-01..EXT-03)
# Read-only validator executed on the Staging VPS BEFORE `docker compose up`.
# Rules:
#   - NEVER prints secret values to stdout or stderr.
#   - Verifies `.env.staging`, 8 distinct >=32-byte crypto secrets, CORS HTTPS,
#     separate DB owner/app passwords, Docker Secret file, TLS cert expiry,
#     frontend/dist presence, and Staging Docker Compose config validity.
# Usage:
#   ./ops/scripts/staging-preflight.sh [.env.staging]
# Optional flags via env:
#   SKIP_TLS_CHECK=true       (for offline local dry-run before Let's Encrypt)
#   SKIP_DOCKER_CONFIG=true   (for environments without Docker daemon)
# ==============================================================================
set -euo pipefail

ENV_FILE="${1:-.env.staging}"
COMPOSE_FILE="${COMPOSE_FILE:-ops/docker-compose.staging.yml}"
FAILURES=0

pass() { printf '[PASS] %s\n' "$1"; }
warn() { printf '[WARN] %s\n' "$1"; }
fail() { printf '[FAIL] %s\n' "$1" >&2; FAILURES=$((FAILURES + 1)); }

echo "=== Taleb Saidi LMS — Staging Pre-Flight Verification ==="

if [ ! -f "$ENV_FILE" ]; then
  fail "Env file not found: $ENV_FILE (copy .env.staging.example -> .env.staging and chmod 600)"
  exit 1
fi
pass "Env file exists: $ENV_FILE"

# Check file permissions on Linux/Unix (warn on Windows/MSYS where stat perms differ)
if [ "$(uname -s)" = "Linux" ]; then
  PERM="$(stat -c '%a' "$ENV_FILE")"
  if [ "$PERM" = "600" ] || [ "$PERM" = "400" ]; then
    pass "Env file permissions are restricted ($PERM)"
  else
    fail "Env file $ENV_FILE has overly permissive mode $PERM (run: chmod 600 $ENV_FILE)"
  fi
fi

# Safely parse KEY=VALUE without executing arbitrary shell expressions
declare -A CFG=()
while IFS= read -r raw_line || [ -n "$raw_line" ]; do
  line="${raw_line%$'\r'}"
  case "$line" in
    ''|'#'*) continue ;;
  esac
  if [[ "$line" =~ ^([A-Z0-9_]+)=(.*)$ ]]; then
    key="${BASH_REMATCH[1]}"
    val="${BASH_REMATCH[2]}"
    # Strip matching surrounding single or double quotes
    if [[ "$val" =~ ^\"(.*)\"$ ]]; then val="${BASH_REMATCH[1]}"; fi
    if [[ "$val" =~ ^\'(.*)\'$ ]]; then val="${BASH_REMATCH[1]}"; fi
    CFG["$key"]="$val"
  fi
done < "$ENV_FILE"

is_placeholder() {
  local lower
  lower="$(printf '%s' "$1" | tr '[:upper:]' '[:lower:]')"
  case "$lower" in
    ''|*change_me*|*\<your_*|*\<set_*|*replace_*|*placeholder*|*example.eg*|*example.com*|*taleb_saidi_dev_secret*)
      return 0 ;;
    *)
      return 1 ;;
  esac
}

# 1. Core non-empty non-placeholder variables
REQUIRED_NON_EMPTY=(
  APP_VERSION
  DB_NAME
  POSTGRES_OWNER_USER
  POSTGRES_PASSWORD
  DB_MIGRATOR_USER
  DB_MIGRATOR_PASSWORD
  DB_USER
  DB_PASSWORD
  REDIS_PASSWORD
  CORS_ALLOWED_ORIGINS
  GRAFANA_ADMIN_PASSWORD
)

for k in "${REQUIRED_NON_EMPTY[@]}"; do
  v="${CFG[$k]:-}"
  if [ -z "$v" ] || is_placeholder "$v"; then
    fail "Variable $k is missing or still contains a placeholder"
  fi
done

if [ "${CFG[POSTGRES_PASSWORD]:-}" != "" ] && [ "${CFG[POSTGRES_PASSWORD]:-}" = "${CFG[DB_PASSWORD]:-}" ]; then
  fail "POSTGRES_PASSWORD (lms_owner) and DB_PASSWORD (lms_app) MUST be distinct (PROD-CFG-05)"
else
  pass "Database owner and least-privilege app passwords are distinct"
fi

if [ "${CFG[DB_USER]:-}" = "${CFG[POSTGRES_OWNER_USER]:-}" ]; then
  fail "DB_USER must be least-privilege lms_app, not ${CFG[POSTGRES_OWNER_USER]:-lms_owner}"
else
  pass "Runtime DB_USER is separated from owner role"
fi

# 2. CORS origins strict HTTPS & no localhost/wildcard check
CORS_VAL="${CFG[CORS_ALLOWED_ORIGINS]:-}"
if [ -n "$CORS_VAL" ]; then
  IFS=',' read -r -a ORIGINS <<< "$CORS_VAL"
  cors_ok=true
  for o in "${ORIGINS[@]}"; do
    o_trim="$(printf '%s' "$o" | xargs)"
    if [[ ! "$o_trim" =~ ^https://[^/*]+$ ]] || [[ "$o_trim" =~ localhost|127\.0\.0\.1|0\.0\.0\.0 ]]; then
      fail "Invalid Staging CORS origin in CORS_ALLOWED_ORIGINS (must be https:// without localhost/wildcard/trailing slash)"
      cors_ok=false
    fi
  done
  if [ "$cors_ok" = true ]; then
    pass "CORS_ALLOWED_ORIGINS strictly uses valid HTTPS origin(s)"
  fi
fi

# 3. 8 distinct >=32-byte cryptographic secrets
CRYPTO_KEYS=(
  JWT_SECRET
  DEVICE_FINGERPRINT_PEPPER
  OTP_HMAC_SECRET
  VIDEO_WATERMARK_HMAC_SECRET
  MEDIA_HMAC_SECRET
  ACTIVATION_CODE_HMAC_SECRET
  ACTIVATION_CODE_EXPORT_ENCRYPTION_SECRET
  ATTACHMENT_HMAC_SECRET
)
declare -A SECRET_HASHES=()
crypto_ok=true
for k in "${CRYPTO_KEYS[@]}"; do
  v="${CFG[$k]:-}"
  if [ -z "$v" ] || is_placeholder "$v"; then
    fail "Cryptographic secret $k is missing or contains a placeholder"
    crypto_ok=false
    continue
  fi
  if [ "${#v}" -lt 32 ]; then
    fail "Cryptographic secret $k is shorter than 32 bytes"
    crypto_ok=false
    continue
  fi
  h="$(printf '%s' "$v" | openssl dgst -sha256 | awk '{print $NF}')"
  if [ -n "${SECRET_HASHES[$h]:-}" ]; then
    fail "Secret reuse detected between $k and ${SECRET_HASHES[$h]} (each crypto secret must be unique)"
    crypto_ok=false
  else
    SECRET_HASHES["$h"]="$k"
  fi
done
if [ "$crypto_ok" = true ]; then
  pass "All 8 cryptographic secrets are present, >=32 bytes, and pairwise distinct"
fi

# 4. External provider conditional checks (EXT-02)
if [ "${CFG[VIDEO_PROVIDER]:-mock}" = "bunny" ]; then
  for k in BUNNY_STREAM_CDN_HOST BUNNY_STREAM_LIBRARY_ID BUNNY_STREAM_API_KEY BUNNY_STREAM_TOKEN_KEY; do
    if is_placeholder "${CFG[$k]:-}"; then
      fail "VIDEO_PROVIDER=bunny requires non-placeholder $k"
    fi
  done
  if [ -n "${CFG[BUNNY_STREAM_API_KEY]:-}" ] && [ "${CFG[BUNNY_STREAM_API_KEY]:-}" = "${CFG[BUNNY_STREAM_TOKEN_KEY]:-}" ]; then
    fail "BUNNY_STREAM_API_KEY and BUNNY_STREAM_TOKEN_KEY must be distinct"
  fi
  pass "Bunny Stream Staging configuration fields validated"
else
  warn "VIDEO_PROVIDER=${CFG[VIDEO_PROVIDER]:-mock} (switch to bunny for EXT-02 live video test)"
fi

if [ "${CFG[OTP_PROVIDER]:-mock}" = "http" ]; then
  for k in SMS_ENDPOINT_URL SMS_API_KEY SMS_SENDER_ID; do
    if is_placeholder "${CFG[$k]:-}"; then
      fail "OTP_PROVIDER=http requires non-placeholder $k"
    fi
  done
  if [[ ! "${CFG[SMS_ENDPOINT_URL]:-}" =~ ^https:// ]]; then
    fail "SMS_ENDPOINT_URL must use https://"
  fi
  pass "HTTP SMS provider Staging configuration validated"
else
  warn "OTP_PROVIDER=${CFG[OTP_PROVIDER]:-mock} (switch to http for EXT-02 live SMS test)"
fi

if [ "${CFG[CAPTCHA_ENABLED]:-false}" = "true" ]; then
  if is_placeholder "${CFG[TURNSTILE_SECRET]:-}"; then
    fail "CAPTCHA_ENABLED=true requires non-placeholder TURNSTILE_SECRET"
  else
    pass "Cloudflare Turnstile secret present for CAPTCHA_ENABLED=true"
  fi
else
  warn "CAPTCHA_ENABLED=${CFG[CAPTCHA_ENABLED]:-false} (enable true for EXT-02 Turnstile verification)"
fi

# 5. Prometheus scraper Docker Secret file (PROD-CFG-09)
PROM_SECRET_REL="${CFG[PROMETHEUS_SCRAPE_TOKEN_FILE_HOST]:-./secrets/prometheus_scrape_token}"
PROM_SECRET_PATH="$PROM_SECRET_REL"
if [[ "$PROM_SECRET_REL" == ./* ]] && [ ! -f "$PROM_SECRET_REL" ] && [ -f "ops/${PROM_SECRET_REL#./}" ]; then
  PROM_SECRET_PATH="ops/${PROM_SECRET_REL#./}"
fi
if [ -r "$PROM_SECRET_PATH" ]; then
  PROM_VAL="$(tr -d '\r\n' < "$PROM_SECRET_PATH")"
  if [ "${#PROM_VAL}" -lt 32 ] || is_placeholder "$PROM_VAL"; then
    fail "Prometheus scraper secret at $PROM_SECRET_PATH must be >=32 chars and non-placeholder"
  else
    PROM_HASH="$(printf '%s' "$PROM_VAL" | openssl dgst -sha256 | awk '{print $NF}')"
    if [ -n "${SECRET_HASHES[$PROM_HASH]:-}" ]; then
      fail "Prometheus scraper token reuses ${SECRET_HASHES[$PROM_HASH]}"
    else
      pass "Prometheus scraper Docker Secret verified ($PROM_SECRET_PATH)"
    fi
  fi
else
  fail "Prometheus scraper Docker Secret file not found/readable: $PROM_SECRET_PATH"
fi

# 6. TLS certificates (EXT-01)
if [ "${SKIP_TLS_CHECK:-false}" != "true" ]; then
  CERT_DIR="${CFG[TLS_CERTS_DIR]:-ops/nginx/certs}"
  if [ -r "${CERT_DIR}/fullchain.pem" ] && [ -r "${CERT_DIR}/privkey.pem" ]; then
    if openssl x509 -in "${CERT_DIR}/fullchain.pem" -noout -checkend 604800 >/dev/null 2>&1; then
      pass "TLS certificate valid for >7 days (${CERT_DIR}/fullchain.pem)"
    else
      fail "TLS certificate expired or expiring within 7 days (${CERT_DIR}/fullchain.pem)"
    fi
  else
    fail "TLS cert/key missing in ${CERT_DIR} (expected fullchain.pem & privkey.pem)"
  fi
else
  warn "SKIP_TLS_CHECK=true — TLS certificate check bypassed"
fi

# 7. Frontend dist bundle
FE_DIR="${CFG[FRONTEND_DIST_DIR]:-frontend/dist}"
if [ -f "${FE_DIR}/index.html" ]; then
  pass "Frontend production bundle present (${FE_DIR}/index.html)"
else
  fail "Frontend bundle missing at ${FE_DIR}/index.html (build or unpack matching Git SHA dist)"
fi

# 8. Staging Docker Compose config check
if [ "${SKIP_DOCKER_CONFIG:-false}" != "true" ] && command -v docker >/dev/null 2>&1; then
  if APP_VERSION="${CFG[APP_VERSION]:-staging}" \
     POSTGRES_PASSWORD="${CFG[POSTGRES_PASSWORD]:-check}" \
     REDIS_PASSWORD="${CFG[REDIS_PASSWORD]:-check}" \
     GRAFANA_ADMIN_PASSWORD="${CFG[GRAFANA_ADMIN_PASSWORD]:-check}" \
     ENV_FILE="$(cd "$(dirname "$ENV_FILE")" && pwd)/$(basename "$ENV_FILE")" \
     PROMETHEUS_SCRAPE_TOKEN_FILE_HOST="$(cd "$(dirname "$PROM_SECRET_PATH")" && pwd)/$(basename "$PROM_SECRET_PATH")" \
     docker compose -f "$COMPOSE_FILE" --profile migrate config -q >/dev/null 2>&1; then
    pass "Docker Compose Staging topology validated ($COMPOSE_FILE)"
  else
    fail "docker compose -f $COMPOSE_FILE --profile migrate config -q failed"
  fi
else
  warn "Docker Compose validation skipped (SKIP_DOCKER_CONFIG=true or docker unavailable)"
fi

echo "=========================================================="
if [ "$FAILURES" -gt 0 ]; then
  printf 'STAGING PRE-FLIGHT RESULT: FAIL (%d blocking issue(s))\n' "$FAILURES" >&2
  exit 1
fi
echo "STAGING PRE-FLIGHT RESULT: PASS (0 blocking issues)"
