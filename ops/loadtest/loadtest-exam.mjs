// ==============================================================================
// Taleb Saidi LMS — QA-011 2,000-Student Synchronized Exam Rush Load Test (k6)
// Reference: final.pdf pp. 21, 35, 101-102
// Simulates:
//   - 2,000 enrolled students entering within 60 seconds
//   - Periodic conditional JSONB autosave every 25-30 seconds with monotonic clientSeq
//   - Atomic idempotent submission at exam completion
// Thresholds:
//   - Error rate < 0.5% (0 target 5xx)
//   - Start attempt p95 < 500ms
//   - Autosave p95 < 150ms
// Usage (Staging ONLY with stub SMS/Video):
//   k6 run -e BASE=https://staging.example.com -e COURSE_ID=<uuid> -e EXAM_ID=<uuid> ops/loadtest/loadtest-exam.mjs
// ==============================================================================
import http from "k6/http";
import { check, sleep } from "k6";
import { SharedArray } from "k6/data";

const BASE = __ENV.BASE || "http://localhost:8080";
if (/talebsaidi\.com$/i.test(BASE) && !/staging|localhost|127\.0\.0\.1/i.test(BASE)) {
  throw new Error("SAFETY ABORT: Never run 2,000-student exam load test on Production!");
}

const COURSE_ID = __ENV.COURSE_ID || "00000000-0000-0000-0000-000000000001";
const EXAM_ID = __ENV.EXAM_ID || "00000000-0000-0000-0000-000000000002";
const TARGET_VUS = Number(__ENV.TARGET_VUS || 2000);
const SAVE_ROUNDS = Number(__ENV.SAVE_ROUNDS || 20);
const SAVE_INTERVAL_SEC = Number(__ENV.SAVE_INTERVAL_SEC || 25);

const users = new SharedArray("exam_users", () =>
  JSON.parse(open(__ENV.USERS_FILE || "./users.sample.json"))
);

export const options = {
  scenarios: {
    exam_rush: {
      executor: "ramping-vus",
      startVUs: 0,
      stages: [
        { duration: "1m", target: TARGET_VUS },
        { duration: "10m", target: TARGET_VUS },
        { duration: "1m", target: 0 },
      ],
    },
  },
  thresholds: {
    http_req_failed: ["rate<0.005"],
    "http_req_duration{name:start}": ["p(95)<500"],
    "http_req_duration{name:save}": ["p(95)<150"],
    "http_req_duration{name:submit}": ["p(95)<500"],
  },
};

export default function () {
  const u = users[(__VU - 1) % users.length];
  const deviceFp = `k6-exam-device-vu-${__VU}`;

  // 1. Authenticate student
  const loginRes = http.post(
    `${BASE}/api/v1/auth/login`,
    JSON.stringify({ phone: u.phone, password: u.password }),
    {
      headers: {
        "Content-Type": "application/json",
        "X-Device-Fingerprint": deviceFp,
      },
      tags: { name: "login" },
    }
  );
  if (!check(loginRes, { "login 200": (r) => r.status === 200 })) {
    return;
  }

  const token = loginRes.json("data.accessToken.accessToken");
  const authHeaders = {
    Authorization: `Bearer ${token}`,
    "Content-Type": "application/json",
    "X-Device-Fingerprint": deviceFp,
  };

  // 2. Start or resume attempt idempotently
  const startRes = http.post(
    `${BASE}/api/v1/student/courses/${COURSE_ID}/assessments/${EXAM_ID}/attempts/start`,
    JSON.stringify({}),
    {
      headers: {
        ...authHeaders,
        "Idempotency-Key": `k6-${EXAM_ID}-vu-${__VU}-iter-${__ITER}`,
      },
      tags: { name: "start" },
    }
  );
  if (!check(startRes, { "start 200/201": (r) => r.status === 200 || r.status === 201 })) {
    return;
  }

  const attemptId = startRes.json("data.attemptId");
  const questions = startRes.json("data.questions") || [];
  if (!attemptId || questions.length === 0) {
    return;
  }

  // 3. Periodic JSONB autosave every 25s with monotonic clientSeq
  let clientSeq = 1;
  for (let round = 0; round < SAVE_ROUNDS; round++) {
    const q = questions[round % questions.length];
    const qId = q.id || q.examQuestionId;
    const firstOptId = q.options && q.options.length > 0 ? q.options[0].id : null;
    const answerItem = firstOptId
      ? { examQuestionId: qId, selectedOptionIds: [firstOptId], clientSeq: clientSeq++ }
      : { examQuestionId: qId, answerText: `إجابة الطالب رقم ${__VU}`, clientSeq: clientSeq++ };

    const saveRes = http.put(
      `${BASE}/api/v1/student/courses/${COURSE_ID}/assessments/${EXAM_ID}/attempts/${attemptId}/answers`,
      JSON.stringify({ answers: [answerItem] }),
      { headers: authHeaders, tags: { name: "save" } }
    );
    check(saveRes, { "autosave 200": (r) => r.status === 200 });
    sleep(SAVE_INTERVAL_SEC + Math.random() * 3);
  }

  // 4. Atomic idempotent submit
  const submitRes = http.post(
    `${BASE}/api/v1/student/courses/${COURSE_ID}/assessments/${EXAM_ID}/attempts/${attemptId}/submit`,
    JSON.stringify({ finalAnswers: [] }),
    { headers: authHeaders, tags: { name: "submit" } }
  );
  check(submitRes, { "submit 200": (r) => r.status === 200 });
}
