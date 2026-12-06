# REPRODUCTION_STEPS — Baseline Failures & Defects

- **Run ID:** `QA-20261205-001`
- **Commit SHA:** `075c6306b49beafaaf06180e2453633a80ea3962` (`main`)
- **Mode:** Phases 1–6 Read-Only Baseline (all 6 baseline failures preserved below) + Phase 7 Surgical Resolution & Retest Summary appended at bottom.

---

## DEF-001 — Testcontainers `1.20.4` HTTP 400 on Docker Engine `29.8.2` (`S2`, Ops/Test-Infra)

1. **Environment:** Windows 11, JDK 25 (`--release 21`), Docker Desktop `29.8.2` (Linux engine).
2. **Account / Role:** N/A (test infrastructure).
3. **Steps:**
   1. Start Docker Desktop `29.8.2` (`docker version` confirms `Server=29.8.2`).
   2. Run `.\mvnw.cmd -q test "-Dtest=CleanEnvironmentAndRedisTestcontainersIntegrationTest"`.
4. **Expected:** Testcontainers connects to Docker Engine via named pipe and provisions `postgres:18-alpine` and `redis:7-alpine`.
5. **Actual:** `NpipeSocketClientProviderStrategy: failed with exception BadRequestException (Status 400)`. `Postgres18TestServer.isDockerAvailable()` returns `false`, falling back to local PG18 binaries and skipping Redis tests unless a Redis server listens on `127.0.0.1:6379`.
6. **Reproducible:** Yes (2/2 consecutive runs).
7. **Impact on MVP:** Does not affect production runtime, but breaks Testcontainers auto-provisioning on modern Docker 29+ CI/dev hosts.

---

## DEF-002 — Shared Redis Rate-Limit Key Leakage Across Tests & `resetLocalCounters()` In-Memory-Only Reset (`S2`, Backend/Test-Infra)

1. **Environment:** Windows 11, PG 18.6, live Docker Redis 7 Alpine (`taleb-qa-redis` on `127.0.0.1:6379`).
2. **Account / Role:** Synthetic test accounts in `AuthenticationApiIntegrationTest`, `DeviceAndActiveSessionIntegrationTest`, and `Wave06QuestionGroupsAndSmartImportIntegrationTest`.
3. **Steps:**
   1. Ensure Redis 7 is listening on `127.0.0.1:6379`.
   2. Run full `.\mvnw.cmd test` -> `AuthenticationApiIntegrationTest` (2 tests) and `DeviceAndActiveSessionIntegrationTest` (2 tests) fail with `429` due to accumulated `taleb:rate:ip:login:127.0.0.1` counts from preceding classes.
   3. Flush Redis (`docker exec taleb-qa-redis redis-cli FLUSHDB`) and run `.\mvnw.cmd test "-Dtest=Wave06QuestionGroupsAndSmartImportIntegrationTest"` alone -> `test03` line 528 fails with `Status expected:<200> but was:<429>`.
4. **Expected:**
   - Each test class starts with isolated rate-limit buckets.
   - Calling `rateLimitStore.resetLocalCounters()` in `Wave06` line 522 resets Teacher A's extraction rate-limit bucket so the next 2 calls return `200` and call #3 returns `429 SEC-010`.
5. **Actual:**
   - On clean Redis per class, `AuthenticationApiIntegrationTest` passes `6/6` and `DeviceAndActiveSessionIntegrationTest` passes `5/5`.
   - `Wave06` line 528 still returns `429` on loop iteration `i=0` because `test02`/`test03` already incremented `taleb:rate:question-import:<teacherId>` in live Redis and `resetLocalCounters()` only clears `fallbackBuckets` (in-memory).
6. **Reproducible:** Yes (2/2 consecutive runs).
7. **Impact on MVP:** Test-suite flakiness/false failures whenever Redis is active in CI (`ci.yml` runs with Redis 7!).

---

## DEF-003 — Per-IP Login Rate Limit (`30/min`) Blocks >30 Distinct Valid Students Sharing a NAT/CGNAT IP (`S1`, Security / Performance / Egypt CGNAT)

1. **Environment:** Windows 11, PG 18.6, live Docker Redis 7 Alpine (`taleb-qa-redis` on `127.0.0.1:6379`), default `LOGIN_RATE_LIMIT_PER_IP_MIN=30`.
2. **Account / Role:** 25–30 distinct valid `STUDENT` accounts + `TEACHER`/`MODERATOR`/`ADMIN`/`SUPPORT` in `EndToEndUatAndReleaseGateIntegrationTest` and `HighContentionConcurrencyStressIntegrationTest`.
3. **Steps:**
   1. Flush Redis (`docker exec taleb-qa-redis redis-cli FLUSHDB`).
   2. Run `.\mvnw.cmd test "-Dtest=EndToEndUatAndReleaseGateIntegrationTest"`.
   3. Flush Redis and run `.\mvnw.cmd test "-Dtest=HighContentionConcurrencyStressIntegrationTest"`.
4. **Expected:** 25–30 distinct valid student accounts logging in from the same NAT/CGNAT IP within 1 minute succeed (`200 OK`) — matching Egypt mobile carrier CGNAT / study center Wi-Fi and `TEST_STRATEGY.md` exam-minute burst target — while brute-force attacks remain blocked by per-account lock (`max-attempts=5`) and failed-login IP throttling.
5. **Actual:**
   - `EndToEndUatAndReleaseGateIntegrationTest.qa015_goldenMultiPersonaUatAnd25StudentPilotCohort`: fails with `Status expected:<200> but was:<429>`.
   - `HighContentionConcurrencyStressIntegrationTest.qa005_twentyFiveParallelHttpRedemptions_exactlyOneSuccessWithLatencyTelemetry`: fails with `Status expected:<200> but was:<429>`.
   - `HighContentionConcurrencyStressIntegrationTest.qa007_offlineQueueBatchReplayWithinReconnectGrace_preservesLatestSequenceWithoutExceedingDeadline`: fails with `Status expected:<200> but was:<429>`.
6. **Reproducible:** Yes (2/2 consecutive runs with live Redis).
7. **Impact on MVP:** **High real-world launch blocker for Egypt (`S1`).** On Egyptian 4G CGNAT (WE / Vodafone / Orange / Etisalat) or teacher center Wi-Fi, 31+ legitimate students logging in during the same exam start minute will be blocked with `HTTP 429`. Previously masked in local runs when Redis was off.

---

## DEF-004 — `SignedAttachmentService` Emits Arabic-Indic Digits (`expires=١٧٩٦٥٥٣٧٧٥`) in Signed PDF URLs Under Arabic JVM Locale (`S1`, Backend / Media)

1. **Environment:** Windows 11 (`Default locale: ar_SA`), JDK 25, Spring Boot `4.1.2`, QA DB `taleb_qa_20261205`.
2. **Account / Role:** Enrolled `STUDENT` (`qa_20261205_student_a01@qa.local`).
3. **Steps:**
   1. Start backend on any host whose default JVM locale uses Arabic-Indic numerals (`ar_SA` / `ar_EG`).
   2. Request a signed PDF download ticket: `POST /api/v1/student/courses/{courseId}/lessons/{lessonId}/attachments/{attachmentId}/ticket`.
   3. Inspect `data.downloadUrl`.
4. **Expected:** Standard ASCII numeric epoch seconds (`?expires=1796553775&viewer=...&token=...`) produced via `String.format(Locale.ROOT, ...)`.
5. **Actual:** `SignedAttachmentService.java:101` omits `Locale.ROOT`, producing `?expires=١٧٩٦٥٥٣٧٧٥&viewer=...&token=...` (Arabic-Indic Unicode digits).
6. **Reproducible:** Yes (100% deterministic whenever JVM locale is `ar_SA` / `ar_EG`).
7. **Impact on MVP:** **High (`S1`)** — violates RFC 3986 ASCII query expectations, risks `400` / WAF / Nginx / client rejection when students download private PDF attachments on Arabic-locale hosts. Must be fixed with `Locale.ROOT` + unit regression test under `Locale.forLanguageTag("ar-SA")` in Phase 7.

---

## DEF-005 — `GlobalExceptionHandler` Returns `HTTP 500 GEN-001` on Missing Required Query Param (`GET /api/v1/public/media/videos/{id}/stream`) (`S2`, Backend / API Contract)

1. **Environment:** Windows 11, Spring Boot `4.1.2`, QA API `:8080`, PG18 `:5544`.
2. **Account / Role:** `ANONYMOUS` (unauthenticated client).
3. **Steps:**
   1. Send `GET http://localhost:8080/api/v1/public/media/videos/nonexistent-guid/stream` without the required `expires` and `sig` query parameters.
4. **Expected:** `HTTP 400 GEN-002` (missing required parameter) or `403`, zero `5xx` error budget impact.
5. **Actual:** `HTTP 500 GEN-001` (`An unexpected error occurred`) because `GlobalExceptionHandler` has no `@ExceptionHandler` for `MissingServletRequestParameterException` or `MissingRequestHeaderException`, causing it to fall through to generic `Exception.class`.
6. **Reproducible:** Yes (2/2 consecutive runs).
7. **Impact on MVP:** **Medium (`S2`)** — any bot/scanner or malformed client calling endpoints with missing required query params/headers causes spurious `500` alerts and burns SLO error budget. Trivial, zero-risk fix in `GlobalExceptionHandler` in Phase 7.

---

## DEF-006 — Concurrent Identical `Idempotency-Key` on `POST /api/v1/admin/broadcasts` Returns `500 GEN-001` Instead of `200` Replay (`S2`, Backend / Concurrency)

1. **Environment:** Windows 11, Spring Boot `4.1.2`, QA API `:8080`, PG18 `:5544`.
2. **Account / Role:** `SUPER_ADMIN` (`qa_20261205_admin_a@qa.local`).
3. **Steps:**
   1. Dispatch 6 simultaneous `POST /api/v1/admin/broadcasts` requests sharing the same `Idempotency-Key`.
4. **Expected:** 1 request creates the broadcast (`202 ACCEPTED`), the other 5 return `200 OK` (`idempotentReplay=true`), `0` 5xx, strictly 1 row in `admin_broadcasts`.
5. **Actual:** 1 request returned `202 ACCEPTED` (DB unique constraint prevented duplicate rows), while the 5 concurrent requests hit `DataIntegrityViolationException` and returned `HTTP 500 GEN-001`.
6. **Reproducible:** Yes (100% under parallel race).
7. **Impact on MVP:** **Medium (`S2`)** — zero duplicate broadcasts are created (DB integrity holds), but double-clicking or concurrent proxy retries cause spurious `500` errors. Clean fix in `AdminBroadcastService` in Phase 7 (`saveAndFlush` + catch `DataIntegrityViolationException` -> return existing broadcast with `idempotentReplay=true`).


---

## Phase 7 — Surgical Resolutions & Retest Verification Summary

All baseline defects above were preserved in Read-Only mode across Phases 1–6 before applying surgical fixes in Phase 7:

| Defect ID | Severity | Phase 7 Fix Applied | Automated Regression Test | Live Retest Result |
|---|---|---|---|---|
| `DEF-001` | `S2` | Updated `RedisTestServer.java` to probe IPv4 `127.0.0.1:6379` before IPv6 `localhost` (`::1`) on Windows; documented Testcontainers `1.20.4` vs Docker Engine `29+` API `1.44` maintenance upgrade note without modifying `pom.xml`. | `CleanEnvironmentAndRedisTestcontainersIntegrationTest` (`3/3 PASS`, `0 skipped`) | **MITIGATED & VERIFIED** |
| `DEF-002` | `S2` | Isolated integration test Redis keys onto `spring.data.redis.database: 15`, updated `RateLimitStore.resetLocalCounters()` to clear `taleb:rate:*` keys in test Redis, and added `@BeforeEach` counter reset in `AuthenticationApiIntegrationTest` & `DeviceAndActiveSessionIntegrationTest`. | `Wave06QuestionGroupsAndSmartImportIntegrationTest.test03`, `AuthenticationApiIntegrationTest`, `DeviceAndActiveSessionIntegrationTest` | **RESOLVED & VERIFIED** (`0` cross-test `429` leaks) |
| `DEF-003` | `S1` | Updated `AuthRateLimitFilter.java` + `RateLimitStore.release()` so authenticated `200 OK` logins release their failed/in-flight IP slot while retaining a total per-IP ceiling (`max(limit * 10, 120)/min`) and strict failed-login / per-account (5 attempts) lockout. | `RateLimitingAndOtpAbuseIntegrationTest.sharedCgnatIpAllowsDistinctValidStudentsWhileBlockingPasswordSpray`, `EndToEndUatAndReleaseGateIntegrationTest`, `HighContentionConcurrencyStressIntegrationTest` | **RESOLVED & VERIFIED** (`34/34` distinct live CGNAT student logins `200 OK`, `0 × 429`) |
| `DEF-004` | `S1` | Enforced `String.format(Locale.ROOT, ...)` in `SignedAttachmentService.java:101`, `MaskedJsonLogLayout.java:92`, and `HttpSmsProvider.java:81`. | `SignedAttachmentServiceTest.mintsStrictAsciiEpochDigitsEvenUnderArabicDefaultJvmLocale`, `frontend/e2e/role-journeys.pw.ts` (`RJ-06`) | **RESOLVED & VERIFIED** (`?expires=1796581665`, `0` Arabic-Indic digits under `ar_SA` JVM) |
| `DEF-005` | `S2` | Added `@ExceptionHandler` for `MissingServletRequestParameterException` and `MissingRequestHeaderException` in `GlobalExceptionHandler.java` returning `400 GEN-002`. | `ApiContractAndSecurityHardeningIntegrationTest.unifiedErrorContractAndZeroStackTraceLeakage` | **RESOLVED & VERIFIED** (`EP-194` returns `400 GEN-002`, `83/83` live security probe PASS) |
| `DEF-006` | `S2` | Isolated `AdminBroadcastService.createBroadcast` write transaction via `TransactionTemplate` so concurrent `DataIntegrityViolationException` rolls back cleanly before querying and returning the winning broadcast (`200 OK`, `idempotentReplay=true`). | `Wave07SuperAdminCommandCenterIntegrationTest.concurrentParallelBroadcastIdempotencyRaceReturnsZero5xx` | **RESOLVED & VERIFIED** (`10`-worker live race: `1 × 202` + `9 × 200`, `0 × 5xx`) |
