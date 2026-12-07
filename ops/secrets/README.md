# Production & Staging Docker Secrets Directory (`ops/secrets/`)

This directory holds host-mounted Docker Secret files referenced by `ops/docker-compose.prod.yml`
and `ops/docker-compose.staging.yml` (`PROD-CFG-09`).

**NEVER commit real secret files to Git.** `.gitignore` ignores everything in `ops/secrets/*` except this README.

## Required Secret Files on Target Host (`chmod 0640`, root:10001 or readable by container UID)

1. `ops/secrets/prometheus_scrape_token`
   - Generate with: `openssl rand -base64 48 | tr -d '\n' > ops/secrets/prometheus_scrape_token`
   - Mounted read-only into:
     - `prometheus` at `/etc/prometheus/scraper_token` (`mode: 0440`)
     - `app-1` & `app-2` at `/run/secrets/prometheus_scrape_token` (`mode: 0440`)
   - Supports zero-downtime token rotation: update the secret file on disk (and reload Prometheus / wait next scrape); Spring Boot reloads the file automatically on mtime change.

2. `ops/secrets/alert_webhook_url`
   - Contains the HTTPS webhook destination URL for Alertmanager P1/P2 notifications (single line, no trailing newline).
   - Mounted read-only into `alertmanager` at `/run/secrets/alert_webhook_url` (`mode: 0440`).
   - Validated at container boot by `ops/observability/alertmanager-entrypoint.sh` + `amtool check-config`.
