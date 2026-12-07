# PRODUCTION_ALERTMANAGER_VALIDATION_REPORT — Wave C2 (`PROD-CFG-09`)

- **Branch:** `release/rc-2026-12`
- **Wave C2 Code Commit SHA:** `dfd95a54f444cec3cddb1b48807eb096c33447b3`
- **Verification Date:** 2026-12-07
- **Verdict:** **`PASS — FIXED_VERIFIED`**

---

## 1. Root Cause & Safe Config Generation Design

Alertmanager (`prom/alertmanager:v0.27.0`) does **not** expand shell syntax such as `${ALERT_WEBHOOK_URL:-http://localhost:9999/...}`. The previous static YAML failed Alertmanager configuration validation.

### Implemented Remediation
1. **Explicit Template (`ops/observability/alertmanager.yml`):** Replaced invalid `${VAR:-default}` syntax with explicit placeholders (`__ALERT_URGENT_WEBHOOK_URL__`, `__ALERT_OPS_WEBHOOK_URL__`) and modernized P1 routing to Alertmanager v0.27 `matchers: ['severity="P1"']`.
2. **Safe Runtime Entrypoint (`ops/observability/alertmanager-entrypoint.sh`):**
   - Reads webhook URL from read-only Docker Secret `/run/secrets/alert_webhook_url` (`ALERT_WEBHOOK_URL_FILE`, mounted via `ops/docker-compose.prod.yml`) or env fallback.
   - Enforces strict fail-fast startup validation (`Exit 1`) if missing/empty, if containing placeholder/example domains (`CHANGE_ME`, `<YOUR_`, `example.com`, `example.eg`), or if using plain `http://` without explicit isolated-test opt-in (`ALERTMANAGER_ALLOW_HTTP_WEBHOOK=true`).
   - Renders `/tmp/alertmanager.generated.yml` (`umask 077`, `chmod 0600`) via safe `awk` `ENVIRON` substitution (no `eval`, no `sed` delimiter injection), unsets secret env vars before `exec`, and validates via **`/bin/amtool check-config`** before launching Alertmanager.
   - Never prints webhook URLs/tokens to stdout, stderr, or container process arguments.

---

## 2. Live Container Validation & Delivery Results (`prom/alertmanager:v0.27.0`)

| # | Test Scenario | Executed Action | Observed Result | Verdict |
|---|---|---|---|---|
| 1 | **Negative — Missing Credentials** | Started container with neither `ALERT_WEBHOOK_URL_FILE` nor `ALERT_WEBHOOK_URL` | Exited immediately (`Exit 1`), `FATAL: ALERT_URGENT_WEBHOOK_URL / ALERT_WEBHOOK_URL is required` | **PASS** |
| 2 | **Negative — Placeholder URL** | Started container with `ALERT_WEBHOOK_URL=https://api.example.com/hook` | Exited immediately (`Exit 1`), `forbidden placeholder/example value` | **PASS** |
| 3 | **Negative — Insecure HTTP in Prod** | Started container with `ALERT_WEBHOOK_URL=http://internal.hooks.local/alerts` (default prod mode) | Exited immediately (`Exit 1`), `must use https:// in production` | **PASS** |
| 4 | **Positive — Runtime Generation + `amtool check-config`** | Mounted read-only secret file `/run/secrets/alert_webhook_url` | `AM_AMTOOL_OK=True` (`Alertmanager configuration generated and validated successfully via amtool check-config`) | **PASS** |
| 5 | **Zero Secret Leakage** | Inspected `docker logs` and `docker inspect --format '{{.Args}}'` | `AM_LOG_LEAK=False`, `AM_ARGS_LEAK=False` | **PASS** |
| 6 | **Live P1 Alert Routing & Webhook Delivery** | Posted live firing alert (`alertname=WaveC2LiveDeliveryTest`, `severity=P1`) to `POST /api/v2/alerts` (`HTTP 200`) with live webhook sink container on internal network | Webhook sink received JSON payload routed to `oncall-urgent-webhook` containing `WaveC2LiveDeliveryTest` (`AM_LIVE_DELIVERY_OK=True`) | **PASS** |
| 7 | **Shell Syntax & Compose Parity** | `bash -n ops/observability/alertmanager-entrypoint.sh` & `docker compose -f ops/docker-compose.prod.yml config --quiet` | Both `Exit 0` (zero Compose warnings) | **PASS** |
