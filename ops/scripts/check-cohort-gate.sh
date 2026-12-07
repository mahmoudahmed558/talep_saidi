#!/usr/bin/env bash
# ==============================================================================
# Taleb Saidi — Automated 72-Hour Cohort Expansion Gate Evaluator (REL-003)
# Reference: final.pdf §2.4 (pp. 15-16) & Appendix B (p. 143)
#
# Enforces all canonical expansion gates before issuing activation-code batches
# for the next cohort wave (50-300 -> 1,000 -> 3,000 -> 10,000 -> 30,000):
#   1. Observation window >= 72 continuous hours
#   2. Server 5xx rate < 0.5% over 72h
#   3. API p95 latency < 500 ms
#   4. Open Sev-1 critical bugs == 0
#   5. Unresolved top student complaints == 0
#   6. EXAM_CODE_FREEZE != true
# ==============================================================================
set -euo pipefail

WINDOW_HOURS="${WINDOW_HOURS:-72}"
RATE_5XX="${RATE_5XX:-}"
API_P95_MS="${API_P95_MS:-}"
OPEN_SEV1="${OPEN_SEV1:-0}"
UNRESOLVED_COMPLAINTS="${UNRESOLVED_COMPLAINTS:-0}"
CURRENT_COHORT="${CURRENT_COHORT:-250}"
EXAM_FREEZE="${EXAM_CODE_FREEZE:-false}"
PROMETHEUS_URL="${PROMETHEUS_URL:-}"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --window-hours) WINDOW_HOURS="$2"; shift 2 ;;
    --5xx-rate) RATE_5XX="$2"; shift 2 ;;
    --p95-ms) API_P95_MS="$2"; shift 2 ;;
    --open-sev1) OPEN_SEV1="$2"; shift 2 ;;
    --unresolved-complaints) UNRESOLVED_COMPLAINTS="$2"; shift 2 ;;
    --current-cohort) CURRENT_COHORT="$2"; shift 2 ;;
    --exam-freeze) EXAM_FREEZE="$2"; shift 2 ;;
    --prometheus-url) PROMETHEUS_URL="$2"; shift 2 ;;
    *)
      echo "Unknown option: $1" >&2
      exit 2
      ;;
  esac
done

# Optional live query against Prometheus if PROMETHEUS_URL is provided and explicit metrics omitted
if [[ -n "${PROMETHEUS_URL}" ]]; then
  if [[ -z "${RATE_5XX}" ]]; then
    RATE_5XX="$(curl -fsSG "${PROMETHEUS_URL}/api/v1/query" \
      --data-urlencode 'query=(sum(rate(http_server_requests_seconds_count{status=~"5.."}[72h])) / clamp_min(sum(rate(http_server_requests_seconds_count[72h])), 1e-9)) * 100' \
      | awk -F'"' '/"value"/ {print $(NF-1); exit}')"
    RATE_5XX="${RATE_5XX:-0}"
  fi
  if [[ -z "${API_P95_MS}" ]]; then
    API_P95_MS="$(curl -fsSG "${PROMETHEUS_URL}/api/v1/query" \
      --data-urlencode 'query=histogram_quantile(0.95, sum(rate(http_server_requests_seconds_bucket{uri=~"/api/v1/.*"}[72h])) by (le)) * 1000' \
      | awk -F'"' '/"value"/ {printf "%.0f", $(NF-1); exit}')"
    API_P95_MS="${API_P95_MS:-0}"
  fi
fi

if [[ -z "${RATE_5XX}" || -z "${API_P95_MS}" ]]; then
  echo "ERROR: Provide --5xx-rate and --p95-ms or --prometheus-url." >&2
  exit 2
fi

FAILURES=()

if (( WINDOW_HOURS < 72 )); then
  FAILURES+=("INSUFFICIENT_OBSERVATION_WINDOW: ${WINDOW_HOURS}h < required 72h")
fi

if (( CURRENT_COHORT < 50 )); then
  FAILURES+=("PILOT_NOT_COMPLETED: current cohort (${CURRENT_COHORT}) < minimum 50 Pilot students")
fi

if ! awk -v r="${RATE_5XX}" 'BEGIN { exit !(r >= 0 && r < 0.5) }'; then
  FAILURES+=("HIGH_5XX_ERROR_RATE: ${RATE_5XX}% >= 0.5% ceiling")
fi

if (( API_P95_MS < 0 || API_P95_MS >= 500 )); then
  FAILURES+=("HIGH_API_P95_LATENCY: ${API_P95_MS}ms >= 500ms ceiling")
fi

if (( OPEN_SEV1 != 0 )); then
  FAILURES+=("OPEN_SEV1_DEFECTS: ${OPEN_SEV1} open Sev-1 blocker(s)")
fi

if (( UNRESOLVED_COMPLAINTS != 0 )); then
  FAILURES+=("UNRESOLVED_RECURRING_COMPLAINTS: ${UNRESOLVED_COMPLAINTS} unmitigated top student complaint(s)")
fi

if [[ "${EXAM_FREEZE}" == "true" || "${EXAM_FREEZE}" == "1" ]]; then
  FAILURES+=("EXAM_CODE_FREEZE_ACTIVE: Cohort expansion forbidden during exam freeze")
fi

if (( CURRENT_COHORT <= 300 )); then
  NEXT_STAGE="COHORT_1_1000"
  NEXT_MAX=1000
elif (( CURRENT_COHORT <= 1000 )); then
  NEXT_STAGE="COHORT_2_3000"
  NEXT_MAX=3000
elif (( CURRENT_COHORT <= 3000 )); then
  NEXT_STAGE="COHORT_3_10000"
  NEXT_MAX=10000
else
  NEXT_STAGE="COHORT_4_MULTI_TEACHER_30000"
  NEXT_MAX=30000
fi

echo "============================================================"
echo " Taleb Saidi — REL-003 Cohort Expansion Gate Evaluation"
echo "============================================================"
echo " Current Cohort Students   : ${CURRENT_COHORT}"
echo " Observation Window        : ${WINDOW_HOURS}h (req >= 72h)"
echo " 72h Server 5xx Rate       : ${RATE_5XX}% (req < 0.5%)"
echo " 72h API p95 Latency       : ${API_P95_MS}ms (req < 500ms)"
echo " Open Sev-1 Bugs           : ${OPEN_SEV1} (req == 0)"
echo " Unresolved Top Complaints : ${UNRESOLVED_COMPLAINTS} (req == 0)"
echo " Exam Code Freeze          : ${EXAM_FREEZE} (req == false)"
echo "------------------------------------------------------------"

if (( ${#FAILURES[@]} == 0 )); then
  echo " VERDICT: APPROVED -> Safe to advance to ${NEXT_STAGE} (up to ${NEXT_MAX} students)"
  exit 0
else
  echo " VERDICT: BLOCKED -> Hold at ${CURRENT_COHORT} students until all gates pass:"
  for reason in "${FAILURES[@]}"; do
    echo "   - ${reason}"
  done
  exit 1
fi
