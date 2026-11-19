# تقرير تدقيق أمان الهوية والجلسات — المرحلة الرابعة (`ID-014`)
## منصة طالب صعيدي (Taleb Saidi LMS)

- **التاريخ:** 2026-11-19
- **النطاق:** `04_IDENTITY_SECURITY` (`ID-001` .. `ID-014`)
- **الهدف:** التحقق المنهجي من إغلاق جميع ثغرات المصادقة وإدارة الجلسات قبل الانتقال إلى المرحلة الخامسة (`05_TEACHER_SPACE`).
- **الحالة:** ✅ **لا توجد ثغرة حرجة (Critical) أو عالية (High) مفتوحة في نطاق الهوية والجلسات.**

---

## 1. ملخص نتائج التدقيق والتحصينات الإضافية (Audit Findings & Remediations)

أثناء المراجعة الشاملة لكود المرحلة الرابعة تم رصد **5 نقاط تحصين أمني** وإغلاقها فورًا بالكود والاختبارات الآلية:

| # | المجال | الملاحظة المرصودة أثناء التدقيق | الإصلاح المُطبّق | الدليل الآلي |
|---|---|---|---|---|
| 1 | **Token Revocation on Suspend/Delete** | `UserLifecycleService.suspendAccount` و `softDisableAccount` كانت تُخلي `active_session_id` و Redis دون إبطال صفوف `refresh_tokens` النشطة في قاعدة البيانات (احتمال بقاء Refresh Token صالح لو أعيد تفعيل الحساب لاحقًا). | استدعاء `userRepository.revokeActiveRefreshTokens(userId, Instant.now())` داخل `suspendAccount` و `softDisableAccount`. | `IdentityAndSessionSecurityAuditIntegrationTest#tokenTamperingAndAccountSuspensionRevokeEverything` |
| 2 | **Actuator Exposure & Health Details Hardening** | `SecurityConfig` كانت تسمح بالوصول العام إلى `/actuator/**` بالكامل، و `application.yml` كانت تعرض `show-details: always` (وحتى `when-authorized` بدون `roles` يكشف التفاصيل للمستخدم المجهول `AnonymousAuthenticationToken` في Spring Boot). | قصر الوصول العام على `/actuator/health` و `/actuator/health/**` مع ضبط `show-details: when-authorized` + `show-components: when-authorized` + `roles: [SUPER_ADMIN]`، وحصر بقية `/actuator/**` في `SUPER_ADMIN`. | `IdentityAndSessionSecurityAuditIntegrationTest#privilegeEscalationAndActuatorHardening` |
| 3 | **OTP Verification & Forgot-Password IP Brute Force** | `AuthRateLimitFilter` لم تكن تطبّق حدًا بالـ IP على `/api/v1/auth/password/reset` و `/api/v1/auth/register/verify*` ولا حدًا مستقلًا لاستكشاف `/api/v1/auth/password/forgot` على أرقام غير مسجلة. | إضافة معدل حدّي بالـ IP (`429 SEC-010` + `Retry-After`) على `/password/reset` و `/register/verify*` و `/password/forgot`. | `IdentityAndSessionSecurityAuditIntegrationTest#bruteForceDefenseOnPasswordRecoveryEndpoints` |
| 4 | **CSRF Referer Fallback & CORS Credentials** | `RefreshCookieSupport.assertCsrfSafe` كانت تفحص `Origin` فقط دون التحقق من `Referer` في حال غياب `Origin`، و `WebConfig` لم تكن تفعّل `allowCredentials(true)` مع قائمة الأصول الصريحة. | إضافة فحص أصل `Referer` ضد `allowedOrigins` في `RefreshCookieSupport` وتفعيل `allowCredentials(true)` + `.cors(Customizer.withDefaults())` في `SecurityConfig`/`WebConfig`. | `IdentityAndSessionSecurityAuditIntegrationTest#cookieCsrfOriginRefererAndSecurityHeaders` |
| 5 | **Eliminate Default Auto-Generated Dev Password** | `UserDetailsServiceAutoConfiguration` كانت تولّد وتطبع كلمة مرور افتراضية عشوائية (`inMemoryUserDetailsManager`) في سجلات الإقلاع. | تعريف `statelessUserDetailsService()` في `SecurityConfig` لإلغاء الحساب الافتراضي في الذاكرة ومنع طباعة أي كلمة مرور عشوائية في السجلات. | تحقق إقلاع `SpringBootTest` + `SecurityConfig` |

---

## 2. مصفوفة التحقق الأمني الشامل (6 محاور `ID-014`)

| المحور الأمني | الضوابط المطبّقة في الكود | حزمة الاختبارات الآلية | النتيجة |
|---|---|---|---|
| **1. Brute Force & Abuse Controls** | قفل الحساب 15 دقيقة بعد 5 محاولات دخول فاشلة + Dummy BCrypt + Anti-enumeration (`401 SEC-004`)؛ قفل OTP بعد 5 محاولات؛ 3 OTP/ساعة/رقم؛ 15 OTP/ساعة/IP؛ سقف يومي عام + Circuit Breaker؛ CAPTCHA/Turnstile اختياري؛ حد IP على `/login`, `/register`, `/password/forgot`, `/password/reset`, `/register/verify*` مع `Retry-After`. | `AuthenticationApiIntegrationTest`, `OtpChallengeIntegrationTest`, `RateLimitingAndOtpAbuseIntegrationTest`, `PasswordRecoveryApiIntegrationTest`, `IdentityAndSessionSecurityAuditIntegrationTest` | **PASS** |
| **2. Token Theft & Reuse** | Access Token بصيغة HS256 (15 دقيقة) مع تثبيت Header ضد `alg=none` و Algorithm Confusion؛ مقارنة Signature بزمن ثابت؛ التحقق الفوري من `active_session_id` (Redis + Fallback لـ PostgreSQL 18)؛ Refresh Token 256-bit مخزن كـ SHA-256 فقط؛ تدوير ذري `UPDATE ... WHERE used_at IS NULL`؛ كشف إعادة الاستخدام وإبطال كامل `family_id` والجلسة؛ إبطال فوري عند التغيير/الاستعادة/الإيقاف/إعادة ضبط الجهاز. | `JwtTokenServiceTest`, `TokenLifecycleApiIntegrationTest`, `DeviceAndActiveSessionIntegrationTest`, `PasswordRecoveryApiIntegrationTest`, `IdentityAndSessionSecurityAuditIntegrationTest` | **PASS** |
| **3. Privilege Escalation (Vertical & Horizontal)** | فصل صارم بين `/api/v1/admin/**` (`SUPER_ADMIN`) و `/api/v1/support/**` (`SUPER_ADMIN`, `SUPPORT`) و `/api/v1/teacher/**` (`TEACHER`, `MODERATOR` مع `@TeacherOnly`) و `/api/v1/student/**` (`STUDENT`)؛ الدفاع بعمق عبر Route Matchers + `@PreAuthorize`؛ تقييد `/actuator/**` (غير health) لـ `SUPER_ADMIN`؛ استخراج الهوية حصراً من التوكن الموقّع ومنع استهداف مستخدمين آخرين (IDOR)؛ عزل أغراض OTP (`REGISTER` ≠ `RESET_PASSWORD`). | `RbacAuthorizationMatrixIntegrationTest`, `DeviceAndActiveSessionIntegrationTest`, `PasswordRecoveryApiIntegrationTest`, `IdentityAndSessionSecurityAuditIntegrationTest` | **PASS** |
| **4. Session Fixation** | إنشاء `sessionId` عشوائي جديد كلياً من الخادم عند كل تسجيل دخول، وتجاهل أي `Authorization` أو `Cookie` مرفقة مع طلب الدخول، وإبطال الجلسة السابقة وتوكنات التجديد القديمة فورًا (`D-013`). | `TokenLifecycleApiIntegrationTest`, `DeviceAndActiveSessionIntegrationTest`, `IdentityAndSessionSecurityAuditIntegrationTest` | **PASS** |
| **5. Cookie, CSRF & Security Headers** | كوكي التجديد محصّنة بـ `HttpOnly; Secure; SameSite=Strict; Path=/api/v1/auth; Max-Age`؛ حماية CSRF عبر `X-Requested-With` + فحص `Origin` + فحص `Referer` ضد قائمة `allowedOrigins`؛ عدم استهلاك التوكن الشرعي عند رفض طلب CSRF؛ `Cache-Control: no-store` على ردود المصادقة؛ تفعيل `X-Content-Type-Options: nosniff` و `X-Frame-Options: DENY`. | `TokenLifecycleApiIntegrationTest`, `PasswordRecoveryApiIntegrationTest`, `IdentityAndSessionSecurityAuditIntegrationTest` | **PASS** |
| **6. Secret & PII Leakage** | عدم تسريب كلمات المرور أو BCrypt hashes أو أكواد OTP أو Refresh Tokens أو مفاتيح JWT/HMAC أو Stack Traces في أي رد HTTP أو استثناء؛ JWT Payload خالٍ من PII تماماً؛ تشفير/تجزئة كل الأسرار في PostgreSQL (`$2a$12$`, `CHAR(64)`)؛ إخفاء منتصف رقم الهاتف (`+2010****5678`) وحجب الأسرار في `toString()` والسجلات؛ رفض المفتاح الافتراضي لـ JWT عند تفعيل بروفايل `prod`. | `JwtTokenServiceTest`, `PasswordHashingTest`, `EgyptianPhoneTest`, `OtpDeliveryServiceIntegrationTest`, `PasswordRecoveryApiIntegrationTest`, `IdentityAndSessionSecurityAuditIntegrationTest` | **PASS** |

---

## 3. قائمة التحقق اليدوي قبل الإنتاج (Manual Pre-Production Security Checklist)

يجب التحقق من البنود التشغيلية التالية عند تهيئة بيئة Staging / Production قبل الإطلاق الفعلي:

- [ ] **تعيين الأسرار الخارجية (Environment Secrets):** توفير قيم عشوائية قوية لا تقل عن 256-bit لكل من `JWT_SECRET` (Base64)، `OTP_HMAC_SECRET`، و `DEVICE_FINGERPRINT_PEPPER` عبر Secret Manager (يتحقق `JwtTokenService` تلقائياً ويرفض إقلاع `prod` بالمفتاح الافتراضي).
- [ ] **فرض HTTPS و `REFRESH_COOKIE_SECURE=true`:** التأكد من إنهاء TLS عند Reverse Proxy / Load Balancer وضبط `X-Forwarded-For` من الـ Proxy الموثوق فقط لمنع تزوير IP في Rate Limiter.
- [ ] **ضبط قائمة `app.cors.allowed-origins`:** حصر الأصول المسموحة في نطاقات الإنتاج الرسمية فقط (حذف `localhost:5173` و `localhost:3000` في ملف `application-prod.yml`).
- [ ] **تفعيل Cloudflare Turnstile / CAPTCHA في الإنتاج:** ضبط `CAPTCHA_ENABLED=true` وتوفير `TURNSTILE_SECRET` على نقاط التسجيل وإعادة إرسال OTP واستعادة كلمة المرور.
- [ ] **مراجعة سقف SMS اليومي وقاطع الدائرة:** ضبط `OTP_GLOBAL_DAILY_CAP` بما يتناسب مع الميزانية اليومية واختبار تبديل `OTP_CIRCUIT_BREAKER_OPEN=true` عند الطوارئ.
- [ ] **مراجعة صلاحيات قاعدة البيانات وRedis:** تشغيل التطبيق بمستخدم PostgreSQL ذي أقل صلاحيات ممكنة (بلا `DROP/ALTER/TRUNCATE` وبلا `UPDATE/DELETE` على `audit_log`) وتفعيل مصادقة Redis (`REDIS_PASSWORD`) داخل الشبكة الخاصة فقط.
- [ ] **التحقق اليدوي عبر Postman / Browser DevTools:**
  - فحص عدم ظهور `refresh_token` في `document.cookie` (إثبات `HttpOnly`).
  - فحص إرسال الكوكي على `/api/v1/auth/refresh` فقط وعدم إرسالها على `/api/v1/student/**` (إثبات `Path=/api/v1/auth`).
  - فحص عدم تسجيل أي OTP أو كلمة مرور أو Refresh Token في ملفات Log الفعلية للخادم.
