# HTTPS Email OTP (Brevo API) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Enable KizunaTutor to send registration OTP and all system emails over HTTPS (port 443) via Brevo Transactional Email API on Railway, and surface email delivery failures instead of silently swallowing them.

**Architecture:** Extract a focused `BrevoHttpMailClient` using `java.net.http.HttpClient` + Jackson to POST to `https://api.brevo.com/v3/smtp/email`, and wire it into `AdminMailConfiguration.SwitchingMailSender` so every `JavaMailSender` consumer (OTP, forgot password, notifications, payments, verification) works over HTTPS when `BREVO_API_KEY` is configured while preserving SMTP fallback when unset. Remove `@Async` exception swallowing in `EmailServiceImpl.sendRegistrationOtpEmail` so `/api/auth/register/send-otp` fails cleanly with `ServiceUnavailableException` when email delivery fails.

**Tech Stack:** Java 17, Spring Boot 3, `java.net.http.HttpClient`, Jackson `ObjectMapper`, Jakarta Mail (`MimeMessage` / `SimpleMailMessage`), JUnit 5, Mockito.

**Spec:** `docs/superpowers/specs/2026-12-08-https-email-otp-design.md`

## Global Constraints
- Outbound email transport on Railway MUST use HTTPS port `443` (`https://api.brevo.com/v3/smtp/email`), never blocked SMTP ports `25/465/587` when `BREVO_API_KEY` is set.
- Never hardcode or commit API keys; read via `app.mail.brevo-api-key=${BREVO_API_KEY:}`.
- Backward compatible with local development: when `BREVO_API_KEY` is blank/unset, preserve existing `JavaMailSender` SMTP behavior.
- Existing `SwitchingMailSender(JavaMailSenderImpl, SystemSettingService)` constructor signature must remain intact for existing tests.

## Review Focus
- **Multipart / MimeMessage extraction:** `MimeMessage` built by `MimeMessageHelper(..., true, "UTF-8")` wraps content in `MimeMultipart` (`text/html` or `text/plain` nested parts), not a plain `String` — `BrevoHttpMailClient` must recursively extract HTML and plain-text bodies instead of calling `toString()` on `MimeMultipart`.
- **Missing sender address:** When `MimeMessage.getFrom()` is empty or null, fall back to configured `defaultSenderEmail` / `defaultSenderName` so Brevo API does not reject with 400 `sender is missing`.
- **Admin mail account fallback on Railway:** If an Admin mail account is configured in DB but fails on Railway (`MailAuthenticationException | MailSendException`), `SwitchingMailSender` should fall back to `BrevoHttpMailClient` (when `BREVO_API_KEY` is present) before attempting `server.send(...)`.
- **HTTP 4xx/5xx & network timeout:** Brevo returning HTTP 400/401/429 or throwing `IOException`/`InterruptedException` must throw `MailSendException` with status code and response summary (never logging the `api-key` header).
- **OTP error propagation:** `EmailServiceImpl.sendRegistrationOtpEmail` throwing `ServiceUnavailableException` when `mailSender.send(...)` fails must cause `/api/auth/register/send-otp` to return an error status instead of `200 OK` (and `resend-otp` must behave consistently).

---

### Task 1: Brevo HTTP Mail Client (`BrevoHttpMailClient`)

**Files:**
- Create: `backend/src/main/java/com/kizuna/features/admin/config/BrevoHttpMailClient.java`
- Test: `backend/src/test/java/com/kizuna/features/admin/config/BrevoHttpMailClientTest.java`

**Interfaces:**
- Produces:
  - `BrevoHttpMailClient(String apiKey, String defaultSenderEmail, String defaultSenderName, String endpoint, HttpClient httpClient, ObjectMapper objectMapper)`
  - `BrevoHttpMailClient(String apiKey, String defaultSenderEmail, String defaultSenderName)`
  - `boolean isConfigured()`
  - `void send(MimeMessage... mimeMessages) throws MailException`
  - `void send(SimpleMailMessage... simpleMessages) throws MailException`

- [ ] **Step 1: Write the failing test**

Create `backend/src/test/java/com/kizuna/features/admin/config/BrevoHttpMailClientTest.java` testing:
1. `sendsMimeMultipartHtmlEmailToBrevoEndpoint`: builds a `MimeMessage` with `MimeMessageHelper(msg, true, "UTF-8")` (HTML body + `setFrom("no-reply@kizuna.test", "KizunaTutor")` + `setTo("learner@test.invalid")`), mocks `HttpClient.send(...)` returning status `201`, asserts `POST https://api.brevo.com/v3/smtp/email`, header `api-key: test-key`, and JSON body containing `sender.email`, `to[0].email`, `subject`, and `htmlContent`.
2. `sendsSimpleMailMessageAsTextContent`: sends a `SimpleMailMessage` with `textContent` and asserts JSON payload has `textContent` and `to[0].email`.
3. `fallsBackToDefaultSenderWhenFromIsMissing`: sends a `MimeMessage` without `from` and asserts `sender.email` uses `defaultSenderEmail`.
4. `throwsMailSendExceptionOnHttpError`: mocks `HttpClient.send(...)` returning `401` and asserts `MailSendException` is thrown with `"401"` in message (and not `"test-key"`).

- [ ] **Step 2: Run test to verify it fails**

Run: `mvn -B -pl backend test -Dtest=BrevoHttpMailClientTest` (from repo root `c:\Users\Vuh26\Desktop\dev\KizunaTutor`)
Expected: FAIL with compilation error (`BrevoHttpMailClient` does not exist).

- [ ] **Step 3: Implement `BrevoHttpMailClient`**

Create `backend/src/main/java/com/kizuna/features/admin/config/BrevoHttpMailClient.java`:
- Use `java.net.http.HttpClient` with 10s connect/request timeout and `ObjectMapper` for JSON serialization.
- `isConfigured()` returns `apiKey != null && !apiKey.isBlank()`.
- Recursively extract `htmlContent` and `textContent` from `Part` / `Multipart` (`text/html` vs `text/plain`), falling back to `Part.getContent().toString()` if needed.
- Extract `TO` / `CC` / `BCC` recipients as `List<Map<String, String>>` (`{"email": ...}`), `sender` (`{"email": ..., "name": ...}`), `subject`.
- On HTTP status `< 200 || >= 300` or `IOException` / `InterruptedException` / `MessagingException`, throw `MailSendException` (restoring interrupt flag on `InterruptedException`).

- [ ] **Step 4: Run test to verify it passes**

Run: `mvn -B -pl backend test -Dtest=BrevoHttpMailClientTest`
Expected: PASS (4 tests green).

- [ ] **Step 5: Commit**

```bash
git add backend/src/main/java/com/kizuna/features/admin/config/BrevoHttpMailClient.java backend/src/test/java/com/kizuna/features/admin/config/BrevoHttpMailClientTest.java
git commit -m "feat(mail): add BrevoHttpMailClient for HTTPS email delivery"
```

---

### Task 2: Wire `BrevoHttpMailClient` into `AdminMailConfiguration` & Config

**Files:**
- Modify: `backend/src/main/java/com/kizuna/features/admin/config/AdminMailConfiguration.java:33-175`
- Modify: `backend/src/main/resources/application.properties:40-43`
- Modify: `.env.example:24-30`
- Test: `backend/src/test/java/com/kizuna/features/admin/config/AdminMailFallbackTest.java`

**Interfaces:**
- Consumes: `BrevoHttpMailClient` from Task 1.
- Produces: `SwitchingMailSender(JavaMailSenderImpl server, SystemSettingService settings, BrevoHttpMailClient brevoClient)` alongside existing 2-arg constructor.

- [ ] **Step 1: Write the failing tests in `AdminMailFallbackTest.java`**

Add tests to `backend/src/test/java/com/kizuna/features/admin/config/AdminMailFallbackTest.java`:
1. `usesBrevoClientWhenConfiguredAndNoAdminAccount`: `brevoClient.isConfigured() == true`, `settings.mailAccount() == null` -> `sender.send(otp)` calls `brevoClient.send(otp)` and never calls `server.send(...)`.
2. `brokenAdminAccountFallsBackToBrevoClientWhenConfigured`: `settings.mailAccount() == BROKEN`, `brevoClient.isConfigured() == true` -> `sender.send(otp)` calls `brevoClient.send(otp)` with original `from` restored, and never calls `server.send(...)`.
3. `usesBrevoClientForSimpleMessagesWhenConfigured`: same for `SimpleMailMessage`.

- [ ] **Step 2: Run test to verify it fails**

Run: `mvn -B -pl backend test -Dtest=AdminMailFallbackTest`
Expected: FAIL with constructor `SwitchingMailSender(JavaMailSenderImpl, SystemSettingService, BrevoHttpMailClient)` undefined.

- [ ] **Step 3: Update `AdminMailConfiguration.java`, `application.properties`, and `.env.example`**

- In `application.properties`: add `app.mail.brevo-api-key=${BREVO_API_KEY:}`.
- In `.env.example`: document `# BREVO_API_KEY=` for HTTPS email delivery on Railway/cloud.
- In `AdminMailConfiguration`:
  - Inject `@Value("${app.mail.brevo-api-key:}") String brevoApiKey`, `@Value("${app.mail.sender-email:${spring.mail.username:}}") String senderEmail`, `@Value("${app.mail.sender-name:KizunaTutor}") String senderName` into `javaMailSender(...)` bean method, constructing `BrevoHttpMailClient`.
  - Add 3-arg constructor to `SwitchingMailSender`; keep 2-arg constructor passing `null`.
  - In `send(MimeMessage...)` and `send(SimpleMailMessage...)`: when `account == null` or when `account` fails with `MailAuthenticationException | MailSendException`, if `brevoClient != null && brevoClient.isConfigured()` delegate to `brevoClient.send(...)`; otherwise delegate to `server.send(...)`.

- [ ] **Step 4: Run tests to verify they pass**

Run: `mvn -B -pl backend test -Dtest=AdminMailFallbackTest,BrevoHttpMailClientTest`
Expected: PASS (all tests in both classes green).

- [ ] **Step 5: Commit**

```bash
git add backend/src/main/java/com/kizuna/features/admin/config/AdminMailConfiguration.java backend/src/main/resources/application.properties .env.example backend/src/test/java/com/kizuna/features/admin/config/AdminMailFallbackTest.java
git commit -m "feat(mail): route system emails through Brevo HTTPS API when configured"
```

---

### Task 3: Surface OTP Email Delivery Failures (`EmailServiceImpl`)

**Files:**
- Modify: `backend/src/main/java/com/kizuna/features/auth/service/impl/EmailServiceImpl.java:26-55`
- Create: `backend/src/test/java/com/kizuna/features/auth/EmailServiceImplTest.java`

**Interfaces:**
- Consumes: `JavaMailSender` (`SwitchingMailSender`) from Task 2.
- Produces: `EmailServiceImpl.sendRegistrationOtpEmail(String toEmail, String fullName, String otp)` throwing `ServiceUnavailableException` when `mailSender.send(...)` fails.

- [ ] **Step 1: Write the failing test**

Create `backend/src/test/java/com/kizuna/features/auth/EmailServiceImplTest.java`:
1. `throwsServiceUnavailableWhenMailSenderFails`: mock `JavaMailSender` (`createMimeMessage()` returns real `MimeMessage`, `doThrow(new MailSendException("timeout")).when(mailSender).send(any(MimeMessage.class))`), call `emailService.sendRegistrationOtpEmail("a@test.com", "Nguyen Van A", "123456")`, assert `ServiceUnavailableException` is thrown with a clear Vietnamese user-facing message.
2. `sendsMimeMessageSuccessfully`: mock `JavaMailSender` succeeding, call `sendRegistrationOtpEmail(...)`, verify `mailSender.send(any(MimeMessage.class))` was invoked once.

- [ ] **Step 2: Run test to verify it fails**

Run: `mvn -B -pl backend test -Dtest=EmailServiceImplTest`
Expected: FAIL (`throwsServiceUnavailableWhenMailSenderFails` does not throw because `EmailServiceImpl` currently catches `Exception`).

- [ ] **Step 3: Update `EmailServiceImpl.java`**

- Remove `@Async` from `sendRegistrationOtpEmail` so failures propagate synchronously to `/api/auth/register/send-otp` and `/api/auth/register/resend-otp`.
- In `catch (Exception e)`: log the error and throw `new ServiceUnavailableException("Không thể gửi email xác thực OTP lúc này. Vui lòng thử lại sau.", e)` (or 1-arg constructor if `ServiceUnavailableException` only takes `String` — check `ServiceUnavailableException.java` before editing).

- [ ] **Step 4: Run auth & mail test suite**

Run: `mvn -B -pl backend test -Dtest=EmailServiceImplTest,AuthServiceImplTest,OtpServiceImplTest,AdminMailFallbackTest,BrevoHttpMailClientTest`
Expected: PASS (all tests green).

- [ ] **Step 5: Commit**

```bash
git add backend/src/main/java/com/kizuna/features/auth/service/impl/EmailServiceImpl.java backend/src/test/java/com/kizuna/features/auth/EmailServiceImplTest.java
git commit -m "fix(auth): propagate OTP email delivery errors instead of swallowing them"
```
