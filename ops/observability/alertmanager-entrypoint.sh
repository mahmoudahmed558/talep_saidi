#!/bin/sh
# ==============================================================================
# Taleb Saidi LMS — Alertmanager Safe Runtime Config Generator & Validator (PROD-CFG-09)
# Rules:
#   - Reads webhook credentials from Docker Secret file (ALERT_WEBHOOK_URL_FILE) or env.
#   - Fails fast with exit 1 if webhook URL is missing, blank, placeholder, or invalid.
#   - Never prints webhook URLs/tokens to stdout, stderr, or process arguments.
#   - Generates /tmp/alertmanager.generated.yml (0600) and validates with `amtool check-config`.
# ==============================================================================
set -eu

TEMPLATE_PATH="${ALERTMANAGER_TEMPLATE:-/etc/alertmanager/alertmanager.yml.tmpl}"
OUTPUT_PATH="/tmp/alertmanager.generated.yml"
ALLOW_HTTP="${ALERTMANAGER_ALLOW_HTTP_WEBHOOK:-false}"

read_secret_or_env() {
  file_var="$1"
  env_val="$2"
  if [ -n "$file_var" ]; then
    if [ ! -r "$file_var" ]; then
      echo "FATAL: Alertmanager secret file is not readable." >&2
      exit 1
    fi
    tr -d '\r\n' < "$file_var"
    return
  fi
  printf '%s' "$env_val"
}

validate_webhook_url() {
  label="$1"
  val="$2"
  if [ -z "$val" ]; then
    echo "FATAL: ${label} is required; refusing to start Alertmanager without alert delivery destination." >&2
    exit 1
  fi
  lower="$(printf '%s' "$val" | tr '[:upper:]' '[:lower:]')"
  case "$lower" in
    *change_me*|*\<your_*|*replace_*|*example.com*|*example.eg*|*placeholder*)
      echo "FATAL: ${label} contains a forbidden placeholder/example value; refusing to start Alertmanager." >&2
      exit 1
      ;;
  esac
  case "$val" in
    https://*)
      ;;
    http://*)
      if [ "$ALLOW_HTTP" != "true" ]; then
        echo "FATAL: ${label} must use https:// in production (set ALERTMANAGER_ALLOW_HTTP_WEBHOOK=true only for isolated local tests)." >&2
        exit 1
      fi
      ;;
    *)
      echo "FATAL: ${label} must be a valid https:// webhook URL." >&2
      exit 1
      ;;
  esac
}

BASE_URL="$(read_secret_or_env "${ALERT_WEBHOOK_URL_FILE:-}" "${ALERT_WEBHOOK_URL:-}")"
URGENT_URL="${ALERT_URGENT_WEBHOOK_URL:-$BASE_URL}"
OPS_URL="${ALERT_OPS_WEBHOOK_URL:-$BASE_URL}"

validate_webhook_url "ALERT_URGENT_WEBHOOK_URL / ALERT_WEBHOOK_URL" "$URGENT_URL"
validate_webhook_url "ALERT_OPS_WEBHOOK_URL / ALERT_WEBHOOK_URL" "$OPS_URL"

if [ ! -r "$TEMPLATE_PATH" ]; then
  echo "FATAL: Alertmanager config template not found at ${TEMPLATE_PATH}." >&2
  exit 1
fi

umask 077
# Escape backslashes and double quotes for safe YAML double-quoted scalar embedding
escape_yaml_dq() {
  printf '%s' "$1" | sed 's/\\/\\\\/g; s/"/\\"/g'
}

export _AM_URGENT_URL="$(escape_yaml_dq "$URGENT_URL")"
export _AM_OPS_URL="$(escape_yaml_dq "$OPS_URL")"

awk '{
  gsub(/__ALERT_URGENT_WEBHOOK_URL__/, ENVIRON["_AM_URGENT_URL"]);
  gsub(/__ALERT_OPS_WEBHOOK_URL__/, ENVIRON["_AM_OPS_URL"]);
  print;
}' "$TEMPLATE_PATH" > "$OUTPUT_PATH"
chmod 0600 "$OUTPUT_PATH"

# Unset temporary exported URLs before exec so /proc/<pid>/environ stays clean
unset _AM_URGENT_URL _AM_OPS_URL ALERT_WEBHOOK_URL ALERT_URGENT_WEBHOOK_URL ALERT_OPS_WEBHOOK_URL

# Validate generated config with amtool BEFORE launching Alertmanager
if ! /bin/amtool check-config "$OUTPUT_PATH" >/dev/null 2>&1; then
  echo "FATAL: amtool check-config FAILED on generated Alertmanager configuration." >&2
  rm -f "$OUTPUT_PATH"
  exit 1
fi

echo "INFO: Alertmanager configuration generated and validated successfully via amtool check-config."
exec /bin/alertmanager --config.file="$OUTPUT_PATH" --storage.path=/alertmanager "$@"
