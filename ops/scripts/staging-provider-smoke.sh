#!/usr/bin/env bash
# ==============================================================================
# Taleb Saidi LMS — Staging External Cutover & Security Smoke Suite (EXT-01..EXT-02)
# Verifies live Staging HTTPS, Nginx Security Headers, Turnstile CSP, blocked
# Actuator/Swagger routes, SPA deep links, and external provider connectivity
# (Bunny Stream, Cloudflare Turnstile, SMS Gateway) WITHOUT printing secrets.
# Usage:
#   STAGING_BASE_URL=https://staging.example.com ./ops/scripts/staging-provider-smoke.sh [.env.staging]
# ==============================================================================
set -euo pipefail

ENV_FILE="${1:-.env.staging}"
BASE_URL="${STAGING_BASE_URL:?STAGING_BASE_URL is required (e.g. https://staging.yourdomain.com)}"
BASE_URL="${BASE_URL%/}"
FAILURES=0

pass() { printf '[PASS] %s\n' "$1"; }
warn() { printf '[WARN] %s\n' "$1"; }
fail() { printf '[FAIL] %s\n' "$1" >&2; FAILURES=$((FAILURES + 1)); }

if [[ ! "$BASE_URL" =~ ^https:// ]]; then
  fail "STAGING_BASE_URL must use https:// (got: $BASE_URL)"
  exit 1
fi

declare -A CFG=()
if [ -f "$ENV_FILE" ]; then
  while IFS= read -r raw_line || [ -n "$raw_line" ]; do
    line="${raw_line%$'\r'}"
    case "$line" in ''|'#'*) continue ;; esac
    if [[ "$line" =~ ^([A-Z0-9_]+)=(.*)$ ]]; then
      k="${BASH_REMATCH[1]}"; v="${BASH_REMATCH[2]}"
      if [[ "$v" =~ ^\"(.*)\"$ ]]; then v="${BASH_REMATCH[1]}"; fi
      if [[ "$v" =~ ^\'(.*)\'$ ]]; then v="${BASH_REMATCH[1]}"; fi
      CFG["$k"]="$v"
    fi
  done < "$ENV_FILE"
fi

echo "=== 1. EXT-01: HTTPS, SPA Routing, Blocked Admin Endpoints & Security Headers ==="

ROOT_HEADERS="$(curl -fsS -D - -o /dev/null --max-time 15 "${BASE_URL}/")"
pass "HTTPS GET ${BASE_URL}/ returned 2xx"

for hdr in "Strict-Transport-Security" "Content-Security-Policy" "X-Frame-Options" "X-Content-Type-Options" "Referrer-Policy"; do
  if printf '%s\n' "$ROOT_HEADERS" | grep -iq "^${hdr}:"; then
    pass "Security header present on /: ${hdr}"
  else
    fail "Missing security header on /: ${hdr}"
  fi
done

if printf '%s\n' "$ROOT_HEADERS" | grep -iq "^Content-Security-Policy:.*https://challenges\.cloudflare\.com"; then
  pass "CSP explicitly allows Cloudflare Turnstile (https://challenges.cloudflare.com)"
else
  fail "CSP on / does not include https://challenges.cloudflare.com (PROD-CFG-08)"
fi

SPA_CODE="$(curl -sS -o /dev/null -w '%{http_code}' --max-time 15 "${BASE_URL}/courses/staging-spa-smoke-check")"
if [ "$SPA_CODE" = "200" ]; then
  pass "SPA deep route returned HTTP 200"
else
  fail "SPA deep route returned HTTP ${SPA_CODE} (expected 200)"
fi

for blocked in "/actuator/prometheus" "/actuator/health" "/swagger-ui/index.html" "/v3/api-docs"; do
  code="$(curl -sS -o /dev/null -w '%{http_code}' --max-time 10 "${BASE_URL}${blocked}")"
  if [ "$code" = "404" ]; then
    pass "Public exposure blocked (${blocked} -> HTTP 404)"
  else
    fail "Sensitive endpoint ${blocked} returned HTTP ${code} instead of 404"
  fi
done

echo "=== 2. EXT-02: Bunny Stream Staging Connectivity ==="
if [ "${CFG[VIDEO_PROVIDER]:-mock}" = "bunny" ]; then
  LIB_ID="${CFG[BUNNY_STREAM_LIBRARY_ID]:-}"
  API_KEY="${CFG[BUNNY_STREAM_API_KEY]:-}"
  if [ -z "$LIB_ID" ] || [ -z "$API_KEY" ]; then
    fail "VIDEO_PROVIDER=bunny but BUNNY_STREAM_LIBRARY_ID or BUNNY_STREAM_API_KEY missing in $ENV_FILE"
  else
    BUNNY_CODE="$(curl -sS -o /dev/null -w '%{http_code}' --max-time 15 \
      -H "AccessKey: ${API_KEY}" -H "Accept: application/json" \
      "https://video.bunnycdn.com/library/${LIB_ID}/videos?page=1&itemsPerPage=1")"
    if [ "$BUNNY_CODE" = "200" ]; then
      pass "Bunny Stream API authenticated cleanly (library=${LIB_ID}, HTTP 200)"
    else
      fail "Bunny Stream API check returned HTTP ${BUNNY_CODE} (expected 200)"
    fi
  fi
else
  warn "VIDEO_PROVIDER=${CFG[VIDEO_PROVIDER]:-mock} — skipping live Bunny Stream API auth check"
fi

echo "=== 3. EXT-02: Cloudflare Turnstile Siteverify Connectivity ==="
if [ "${CFG[CAPTCHA_ENABLED]:-false}" = "true" ]; then
  TS_SECRET="${CFG[TURNSTILE_SECRET]:-}"
  if [ -z "$TS_SECRET" ]; then
    fail "CAPTCHA_ENABLED=true but TURNSTILE_SECRET missing in $ENV_FILE"
  else
    TS_RESP="$(curl -fsS --max-time 15 -X POST "https://challenges.cloudflare.com/turnstile/v0/siteverify" \
      --data-urlencode "secret=${TS_SECRET}" \
      --data-urlencode "response=dummy-smoke-token")"
    if printf '%s' "$TS_RESP" | grep -q '"success":false'; then
      pass "Cloudflare Turnstile Siteverify endpoint reachable and rejected dummy token cleanly"
    else
      fail "Unexpected Turnstile Siteverify response (expected JSON with success:false)"
    fi
  fi
else
  warn "CAPTCHA_ENABLED=${CFG[CAPTCHA_ENABLED]:-false} — skipping Turnstile Siteverify check"
fi

echo "=== 4. EXT-02: SMS Provider Gateway TLS Reachability ==="
if [ "${CFG[OTP_PROVIDER]:-mock}" = "http" ]; then
  SMS_URL="${CFG[SMS_ENDPOINT_URL]:-}"
  SMS_HOST="$(printf '%s' "$SMS_URL" | sed -E 's|^https?://([^/:]+).*|\1|')"
  if [ -z "$SMS_HOST" ]; then
    fail "Unable to parse host from SMS_ENDPOINT_URL"
  elif curl -sS -I --max-time 15 "https://${SMS_HOST}/" >/dev/null 2>&1; then
    pass "SMS gateway TLS handshake succeeded (${SMS_HOST}) without sending unsolicited SMS"
  else
    fail "Unable to complete TLS handshake to SMS gateway host (${SMS_HOST})"
  fi
else
  warn "OTP_PROVIDER=${CFG[OTP_PROVIDER]:-mock} — skipping live SMS gateway TLS check"
fi

echo "=========================================================="
if [ "$FAILURES" -gt 0 ]; then
  printf 'STAGING PROVIDER SMOKE RESULT: FAIL (%d error(s))\n' "$FAILURES" >&2
  exit 1
fi
echo "STAGING PROVIDER SMOKE RESULT: PASS (0 errors)"
