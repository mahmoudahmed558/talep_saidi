# PRODUCTION_HARDENING_WAVE_A_REPORT — Security & Request Integrity

- **Branch:** `release/rc-2026-12`
- **Previous Base SHA:** `02c4e9a4980109206de055e7cec16eb9ab84ef75`
- **Wave A Commit SHA:** `e9f15fa2dee9765b6ee6c624e21b784fa77eb0bc`
- **Commit Message:** `fix(ops,security): harden trusted proxy XFF, upload size limits & CGNAT auth rate limits (Wave A: PROD-CFG-01..03)`
- **Scope Covered:** `PROD-CFG-01`, `PROD-CFG-02`, `PROD-CFG-03` ONLY (Zero MVP scope changes; Wave B & Wave C NOT started)
- **Pre-Edit Backups Archived:** `scratch/backups/wave-a/` (5 pre-edit files preserved)
- **Protected Local Files Verified Untouched:** `run-local.ps1`, `src/main/resources/application-local.yml`
- **Gitleaks Secret Scan on Wave A Commit:** **PASS** (`1` commit scanned, `0` leaks, Exit `0`)

---

## 1. Fixes Implemented & Verified (`3 / 3 FIXED_VERIFIED`)

| Finding ID | Severity | Files Modified | Hardening Implemented | Final Status |
|---|---|---|---|---|
| **`PROD-CFG-01`** | `P0` | `ops/nginx/proxy_common.conf`, `ops/nginx/nginx.conf`, `AuthRateLimitFilter.java`, `AppProperties.java`, `application.yml` | 1) Nginx now sets `real_ip_recursive on;` alongside Cloudflare CIDRs + `CF-Connecting-IP` and **overwrites** `proxy_set_header X-Forwarded-For $remote_addr;` (stripping any client-forged `X-Forwarded-For`).<br>2) Spring `AuthRateLimitFilter` validates `request.getRemoteAddr()` against configurable `app.rate-limit.trusted-proxies` (`TRUSTED_PROXY_CIDRS`: loopback + RFC1918 private proxy CIDRs), ignores forwarded headers completely from untrusted peers, and walks `X-Forwarded-For` **right-to-left** when behind a trusted proxy without triggering DNS lookups. | **`FIXED_VERIFIED`** |
| **`PROD-CFG-02`** | `P0` | `ops/nginx/nginx.conf` | Kept global `client_max_body_size 1m;` for general JSON APIs while adding exact route-specific upload ceilings aligned with `AppProperties`: `52m` for `/teacher/courses/{c}/lessons/{l}/attachments(/upload)?`, `16m` for `/teacher/questions/extract`, and `6m` for `/account/avatar`, `/teacher/questions/images`, `/teacher/courses/{c}/cover`, and `/teacher/courses/{c}/lessons/{l}/thumbnail`. | **`FIXED_VERIFIED`** |
| **`PROD-CFG-03`** | `P0` | `ops/nginx/nginx.conf` | Replaced single `zone=auth 10r/m` across all `/api/v1/auth/` with 3 dedicated edge policies:<br>1) `/api/v1/auth/(me\|refresh\|logout\|devices)` -> `zone=api burst=60 nodelay` (never shares OTP/login throttle).<br>2) `/api/v1/auth/login` -> `zone=auth_login 120r/m burst=60 nodelay` (Egypt 4G CGNAT & study-center burst safe; backed by Spring failed-login throttling + 5-attempt account lockout).<br>3) Remaining `/api/v1/auth/` (`/register`, `/resend-otp`, `/verify`, `/password/forgot`, `/password/reset`) -> `zone=auth_strict 15r/m burst=10 nodelay`. | **`FIXED_VERIFIED`** |

---

## 2. Mandatory Verification Evidence (All Executed — Zero Mocked Nginx Claims)

### 2.1 Java / Spring Boot Security & ArchUnit Verification (`26 / 26 PASS`, `0` Fail, `0` Skip)
Command: `.\mvnw.cmd test "-Dtest=AuthRateLimitFilterTrustedProxyTest,RateLimitingAndOtpAbuseIntegrationTest,IdentityAndSessionSecurityAuditIntegrationTest,ArchitectureRulesTest"`

| Test Suite | Tests | Result | Key Assertions Verified |
|---|---:|---|---|
| `AuthRateLimitFilterTrustedProxyTest` *(NEW)* | `5` | **5 / 5 PASS** | Untrusted public peer forged `XFF`/`X-Real-IP` ignored; forged leftmost hop ignored (right-to-left walk); trusted Docker Nginx (`172.18.0.4`) resolves distinct student IPs (`41.234.10.11` vs `41.234.10.12`); IPv4/IPv6 multi-hop proxy chain; malformed hostname XFF rejected with zero DNS lookup. |
| `RateLimitingAndOtpAbuseIntegrationTest` *(+1 NEW)* | `6` | **6 / 6 PASS** | Untrusted peer rotating forged `XFF` (`198.51.100.1..250`) still hits `429 SEC-010` on attempt #4; 12 distinct valid students behind shared Egypt CGNAT IP (`41.234.10.77`) succeed `200 OK` while 5th password spray hits `429 SEC-010`; 3/hr OTP cap sends `0` SMS on `429`; global daily cap & circuit breaker; Turnstile CAPTCHA guard. |
| `IdentityAndSessionSecurityAuditIntegrationTest` | `6` | **6 / 6 PASS** | Brute-force recovery defense, token tampering, session revocation, RBAC & device guards intact. |
| `ArchitectureRulesTest` | `9` | **9 / 9 PASS** | Zero modular boundary violations introduced. |

### 2.2 Real Docker `nginx:1.27.3-alpine` Verification (`nginx -t` + `18 / 18` Live Checks PASS)
Executed against actual `ops/nginx/nginx.conf` + `ops/nginx/proxy_common.conf` mounted read-only inside ephemeral `nginx:1.27.3-alpine` with self-signed TLS and live upstream echo containers (`app-1`, `app-2`):

| Check Category | Test Case | Expected | Actual | Status |
|---|---|---|---|---|
| Config Syntax | `nginx -t` inside `nginx:1.27.3-alpine` | `syntax is ok` / `test is successful` (`Exit 0`) | `syntax is ok` / `test is successful` (`Exit 0`) | **PASS** |
| Trusted Proxy / XFF | Client sends `X-Forwarded-For: 1.2.3.4, 9.9.9.9`, `X-Real-IP: 8.8.8.8`, untrusted `CF-Connecting-IP: 41.234.10.99` | Forged headers stripped; upstream receives real peer IP (`172.22.0.1`) | `upstreamXff="172.22.0.1"`, `upstreamRealIp="172.22.0.1"` | **PASS** |
| Upload Boundary (`1m`) | `POST /api/v1/courses`: `0.5 MB` vs `1.5 MB` | `200` vs `413` | `200` vs `413` | **PASS** |
| Upload Boundary (`6m`) | `/account/avatar`, `/teacher/questions/images`, `/teacher/courses/c1/cover`, `/teacher/courses/c1/lessons/l1/thumbnail`: `4 MB` vs `7 MB` (8 cases) | `200` vs `413` | `8 / 8` exact `200` vs `413` | **PASS** |
| Upload Boundary (`16m`) | `POST /api/v1/teacher/questions/extract`: `12 MB` vs `18 MB` | `200` vs `413` | `200` vs `413` | **PASS** |
| Upload Boundary (`52m`) | `POST /api/v1/teacher/courses/c1/lessons/l1/attachments/upload`: `20 MB` vs `54 MB` | `200` vs `413` | `200` vs `413` | **PASS** |
| Session Auth Separation | `25` rapid requests to `GET /api/v1/auth/me` | `25 × 200`, `0 × 429` | `25 × 200`, `0 × 429` | **PASS** |
| CGNAT Login Burst | `35` rapid requests to `POST /api/v1/auth/login` | `35 × 200`, `0 × 429` | `35 × 200`, `0 × 429` | **PASS** |
| Strict Registration/OTP | `16` rapid requests to `POST /api/v1/auth/register` | Burst allowed, excess `429` | `11 × 200`, **`5 × 429`** | **PASS** |

---

## 3. Next Step (Paused Pending Owner Approval)

Wave A is complete and committed at `e9f15fa2dee9765b6ee6c624e21b784fa77eb0bc` (local `release/rc-2026-12`; not pushed to `main`, zero deployment performed).  
Awaiting owner approval to begin **Wave B — Persistence & Production Boot (`PROD-CFG-04`, `PROD-CFG-05`, `PROD-CFG-06`)**.
