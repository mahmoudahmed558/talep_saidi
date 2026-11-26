// ==============================================================================
// Taleb Saidi LMS — QA-010 Read Baseline Load Test (k6)
// Reference: final.pdf pp. 21, 35, 101
// Targets: p95 < 300ms, p99 < 800ms, error rate < 0.5%
// Usage:
//   k6 run -e BASE=https://staging.talebsaidi.example.com ops/loadtest/loadtest-catalog.mjs
// ==============================================================================
import http from "k6/http";
import { check, sleep } from "k6";

const BASE = __ENV.BASE || "http://localhost:8080";
if (/talebsaidi\.com$/i.test(BASE) && !/staging|localhost|127\.0\.0\.1/i.test(BASE)) {
  throw new Error("SAFETY ABORT: Never run k6 load tests against Production!");
}

const PEAK_VUS = Number(__ENV.PEAK_VUS || 300);

export const options = {
  scenarios: {
    catalog_browse_baseline: {
      executor: "ramping-vus",
      startVUs: 0,
      stages: [
        { duration: "1m", target: Math.round(PEAK_VUS * 0.5) },
        { duration: "3m", target: PEAK_VUS },
        { duration: "1m", target: PEAK_VUS * 2 },
        { duration: "1m", target: 0 },
      ],
    },
  },
  thresholds: {
    http_req_failed: ["rate<0.005"],
    http_req_duration: ["p(95)<300", "p(99)<800"],
    "http_req_duration{endpoint:courses}": ["p(95)<300"],
    "http_req_duration{endpoint:teachers}": ["p(95)<300"],
  },
};

const GRADES = ["SEC_1", "SEC_2", "SEC_3"];

export default function () {
  const grade = GRADES[__VU % GRADES.length];

  const coursesRes = http.get(`${BASE}/api/v1/courses?gradeLevel=${grade}&page=0&size=12`, {
    tags: { endpoint: "courses" },
  });
  check(coursesRes, {
    "courses 200": (r) => r.status === 200,
    "courses envelope valid": (r) => r.json("success") === true,
  });

  const teachersRes = http.get(`${BASE}/api/v1/public/teachers?page=0&size=12`, {
    tags: { endpoint: "teachers" },
  });
  check(teachersRes, {
    "teachers 200": (r) => r.status === 200,
  });

  const pathsRes = http.get(`${BASE}/api/v1/learning-paths?page=0&size=10`, {
    tags: { endpoint: "paths" },
  });
  check(pathsRes, {
    "paths 200": (r) => r.status === 200,
  });

  const lookupsRes = http.get(`${BASE}/api/v1/public/lookups?category=GOVERNORATE`, {
    tags: { endpoint: "lookups" },
  });
  check(lookupsRes, {
    "lookups 200": (r) => r.status === 200,
  });

  sleep(1 + Math.random() * 2);
}
