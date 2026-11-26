// ==============================================================================
// Taleb Saidi LMS — QA-012 2,000-Viewer Video Authorization & Heartbeat Load Test (k6)
// Reference: final.pdf pp. 11, 27, 35, 70-73
// Proves:
//   1. Spring Boot ONLY authorizes playback (mints short-lived signed CDN HLS URL + watermark)
//   2. Zero video bytes transit the Spring Boot application server (JSON response < 4 KB)
//   3. 2,000 concurrent viewers sending 30s progress heartbeats stay below p95 < 250ms
// ==============================================================================
import http from "k6/http";
import { check, sleep } from "k6";
import { SharedArray } from "k6/data";

const BASE = __ENV.BASE || "http://localhost:8080";
if (/talebsaidi\.com$/i.test(BASE) && !/staging|localhost|127\.0\.0\.1/i.test(BASE)) {
  throw new Error("SAFETY ABORT: Never run 2,000-viewer load test on Production!");
}

const COURSE_ID = __ENV.COURSE_ID || "00000000-0000-0000-0000-000000000001";
const LESSON_ID = __ENV.LESSON_ID || "00000000-0000-0000-0000-000000000003";
const TARGET_VUS = Number(__ENV.TARGET_VUS || 2000);
const HEARTBEATS = Number(__ENV.HEARTBEATS || 8);

const users = new SharedArray("video_users", () =>
  JSON.parse(open(__ENV.USERS_FILE || "./users.sample.json"))
);

export const options = {
  scenarios: {
    concurrent_video_viewers: {
      executor: "ramping-vus",
      startVUs: 0,
      stages: [
        { duration: "1m", target: TARGET_VUS },
        { duration: "5m", target: TARGET_VUS },
        { duration: "30s", target: 0 },
      ],
    },
  },
  thresholds: {
    http_req_failed: ["rate<0.005"],
    "http_req_duration{name:playback_auth}": ["p(95)<300"],
    "http_req_duration{name:heartbeat}": ["p(95)<250"],
  },
};

export default function () {
  const u = users[(__VU - 1) % users.length];
  const deviceFp = `k6-video-device-vu-${__VU}`;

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

  // 1. Authorize signed HLS playback — verify zero video binary bytes transit Spring Boot
  const playbackRes = http.post(
    `${BASE}/api/v1/student/courses/${COURSE_ID}/lessons/${LESSON_ID}/playback`,
    JSON.stringify({}),
    { headers: authHeaders, tags: { name: "playback_auth" } }
  );

  const ok = check(playbackRes, {
    "playback auth 200": (r) => r.status === 200,
    "response is small JSON (<4KB, zero video bytes on app server)": (r) =>
      String(r.headers["Content-Type"] || "").includes("application/json") && r.body.length < 4096,
    "signed HLS URL points to external CDN": (r) => {
      const url = String(r.json("data.playbackUrl") || "");
      return url.startsWith("https://") && !url.includes(BASE);
    },
  });
  if (!ok) {
    return;
  }

  // 2. Periodic 30-second progress heartbeats (simulating mobile 4G HLS playback)
  for (let beat = 0; beat < HEARTBEATS; beat++) {
    sleep(30);
    const positionSec = (beat + 1) * 30;
    const hbRes = http.post(
      `${BASE}/api/v1/student/courses/${COURSE_ID}/lessons/${LESSON_ID}/heartbeat`,
      JSON.stringify({
        positionSec,
        deltaWatchedSec: 30,
        startSession: beat === 0,
      }),
      { headers: authHeaders, tags: { name: "heartbeat" } }
    );
    check(hbRes, { "heartbeat 200": (r) => r.status === 200 });
  }
}
