# Auth Input & Password Validation Hardening Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Enforce a single strong password policy (`8–72` chars/bytes, no whitespace, upper + lower + digit + special char) across registration, reset-password, and first-time password change, and harden `fullName`, `email`, and `role` input validation on registration.

**Architecture:** Backend uses a custom Jakarta Bean Validation constraint (`@ValidPassword` + `PasswordConstraintValidator`) applied to `RegisterRequest`, `ResetPasswordRequest`, and `FirstTimePasswordChangeRequest`. Frontend uses a pure ES module (`frontend/js/auth-validation.js`) shared by `register.js`, `login.js`, and `auth-features.js` so client-side checks mirror backend rules exactly.

**Tech Stack:** Java 17+, Spring Boot / Jakarta Validation (`@Constraint`), JUnit 5, Vanilla ES Modules, Tailwind HTML5.

**Spec:** `docs/superpowers/specs/2026-11-30-auth-input-validation-design.md`

## Global Constraints

- Password must be `8–72` characters AND `<= 72` UTF-8 bytes (BCrypt limit), contain zero whitespace (`\s`), and include at least 1 uppercase (`A-Z`), 1 lowercase (`a-z`), 1 digit (`0-9`), and 1 special character (`[^A-Za-z0-9\s]`).
- Never silently trim passwords; reject whitespace explicitly.
- Keep `LoginRequest` and `profile/ChangePasswordRequest` unchanged.
- Preserve existing `AuthServiceImpl` behavior and Google OAuth2 flows.

## Review Focus

- Multi-byte UTF-8 characters (e.g., Vietnamese/emoji) in password exceeding 72 bytes even if `length <= 72` must be rejected by both backend and frontend.
- `RegisterRequest.role` when omitted/null defaults to `ROLE_LEARNER`, but if explicitly sent as `ROLE_ADMIN` or `ROLE_MANAGER` must fail validation.
- `fullName` containing HTML/script tags (`<script>`) or digits must fail validation, while Vietnamese diacritics (`Nguyễn Văn Ánh`) and Japanese characters (`田中 太郎`) and `-` / `'` must pass.
- `ResetPasswordRequest` and `FirstTimePasswordChangeRequest` must reject weak passwords like `123456` or `abcdefgh` both in backend DTO validation and in `login.js` / `auth-features.js`.

---

### Task 1: Backend `@ValidPassword` Constraint & Validator

**Files:**
- Create: `backend/src/main/java/com/kizuna/features/auth/validation/ValidPassword.java`
- Create: `backend/src/main/java/com/kizuna/features/auth/validation/PasswordConstraintValidator.java`
- Test: `backend/src/test/java/com/kizuna/features/auth/validation/AuthRequestValidationTest.java`

**Interfaces:**
- Produces: `@ValidPassword` annotation (`jakarta.validation.Constraint`) and `PasswordConstraintValidator implements ConstraintValidator<ValidPassword, String>`.

- [ ] **Step 1: Write failing unit tests for `@ValidPassword` in `AuthRequestValidationTest.java`**

Create `AuthRequestValidationTest` testing `PasswordConstraintValidator` (or a small test holder with `@ValidPassword`) for:
- valid password `"Strong@123"` -> 0 violations
- null/blank -> handled cleanly (`@NotBlank` handles empty, validator returns `false` or defers if null; test `@NotBlank @ValidPassword`)
- `< 8` chars (`"Ab1@xyz"`) -> violation
- `> 72` chars (`"A".repeat(70) + "a1@"`) -> violation
- `> 72` UTF-8 bytes (`"Á".repeat(36) + "a1@"`) -> violation
- contains whitespace (`"Strong @123"`) -> violation
- missing uppercase (`"strong@123"`) -> violation
- missing lowercase (`"STRONG@123"`) -> violation
- missing digit (`"Strong@abc"`) -> violation
- missing special char (`"Strong1234"`) -> violation

- [ ] **Step 2: Run test to verify it fails**

Run: `cd backend; .\mvnw.cmd test -Dtest=AuthRequestValidationTest`
Expected: Compilation FAIL (`ValidPassword` does not exist).

- [ ] **Step 3: Implement `ValidPassword.java` and `PasswordConstraintValidator.java`**

Implement `PasswordConstraintValidator.isValid(String value, ConstraintValidatorContext context)`:
- If `value == null || value.isEmpty()`, return `true` (let `@NotBlank` report blank/null cleanly without duplicate errors).
- Check `value.length() >= 8 && value.length() <= 72` and `value.getBytes(StandardCharsets.UTF_8).length <= 72`.
- Check no whitespace (`!value.chars().anyMatch(Character::isWhitespace)`).
- Check presence of uppercase `[A-Z]`, lowercase `[a-z]`, digit `[0-9]`, and special char `[^A-Za-z0-9\s]`.
- Set clear Vietnamese violation message when invalid.

- [ ] **Step 4: Run test to verify it passes**

Run: `cd backend; .\mvnw.cmd test -Dtest=AuthRequestValidationTest`
Expected: PASS.

---

### Task 2: Harden `RegisterRequest`, `ResetPasswordRequest`, and `FirstTimePasswordChangeRequest`

**Files:**
- Modify: `backend/src/main/java/com/kizuna/features/auth/dto/request/RegisterRequest.java:15-33`
- Modify: `backend/src/main/java/com/kizuna/features/auth/dto/request/ResetPasswordRequest.java:18-33`
- Modify: `backend/src/main/java/com/kizuna/features/auth/dto/request/FirstTimePasswordChangeRequest.java:14-25`
- Test: `backend/src/test/java/com/kizuna/features/auth/validation/AuthRequestValidationTest.java`

**Interfaces:**
- Consumes: `@ValidPassword` from Task 1.

- [ ] **Step 1: Add DTO validation tests to `AuthRequestValidationTest.java`**

Add tests for:
- `RegisterRequest`: valid Vietnamese/Japanese `fullName`, rejects `<script>`, digits, `< 2` chars, `> 100` chars; rejects `email > 255` chars; rejects `role = "ROLE_ADMIN"` while allowing `ROLE_LEARNER` and `ROLE_TUTOR`; rejects weak `password`.
- `ResetPasswordRequest`: rejects weak `newPassword`, accepts `"Strong@123"`.
- `FirstTimePasswordChangeRequest`: rejects weak `newPassword`, accepts `"Strong@123"`.

- [ ] **Step 2: Run test to verify new assertions fail**

Run: `cd backend; .\mvnw.cmd test -Dtest=AuthRequestValidationTest`
Expected: FAIL on DTO validation assertions.

- [ ] **Step 3: Update the three DTOs**

- `RegisterRequest`:
  - `fullName`: `@NotBlank`, `@Size(min = 2, max = 100)`, `@Pattern(regexp = "^[\\p{L}\\s'-]+$")`
  - `email`: `@NotBlank`, `@Email`, `@Size(max = 255)`
  - `password`: `@NotBlank`, `@ValidPassword`
  - `role`: `@Pattern(regexp = "^(ROLE_LEARNER|ROLE_TUTOR)$")`
- `ResetPasswordRequest`:
  - `email`: `@NotBlank`, `@Email`, `@Size(max = 255)`
  - `newPassword`: `@NotBlank`, `@ValidPassword`
- `FirstTimePasswordChangeRequest`:
  - `newPassword`: `@NotBlank`, `@ValidPassword`

- [ ] **Step 4: Run auth tests to verify everything passes**

Run: `cd backend; .\mvnw.cmd test -Dtest=AuthRequestValidationTest,AuthServiceImplTest`
Expected: PASS.

---

### Task 3: Frontend Shared Validation Helper (`auth-validation.js`) & Unit Tests

**Files:**
- Create: `frontend/js/auth-validation.js`
- Test: `frontend/tests/auth-validation.test.mjs`

**Interfaces:**
- Produces: `validatePassword(password)` -> `{ valid: boolean, message: string }` and `validateFullName(fullName)` -> `{ valid: boolean, message: string }`.

- [ ] **Step 1: Write `frontend/tests/auth-validation.test.mjs`**

Cover all valid/invalid cases for `validatePassword` (8–72 chars, UTF-8 byte limit 72, no whitespace, uppercase, lowercase, digit, special char) and `validateFullName` (Vietnamese/Japanese names, `-` / `'`, `<script>`, digits, too short/long).

- [ ] **Step 2: Implement `frontend/js/auth-validation.js`**

Use `new TextEncoder().encode(password).length <= 72` for byte length, `/\s/.test(password)` for whitespace, `/[A-Z]/`, `/[a-z]/`, `/[0-9]/`, `/[^A-Za-z0-9\s]/`, and `/^[\p{L}\s'-]+$/u` for `fullName`.

---

### Task 4: Wire `auth-validation.js` into `/register` and `/login`

**Files:**
- Modify: `frontend/pages/register/index.html:90-126`
- Modify: `frontend/pages/register/register.js:1-68`
- Modify: `frontend/pages/login/index.html:177-194, 329-358`
- Modify: `frontend/pages/login/login.js:1-237`
- Modify: `frontend/js/auth-features.js:1-206`

**Interfaces:**
- Consumes: `validatePassword`, `validateFullName` from `frontend/js/auth-validation.js`.

- [ ] **Step 1: Update HTML constraints and hints in `register/index.html` and `login/index.html`**

- `register/index.html`: `#regFullName` `minlength="2" maxlength="100"`; `#regPassword` `minlength="8" maxlength="72"` and placeholder `"8–72 ký tự (hoa, thường, số, ký tự đặc biệt)"`.
- `login/index.html`: `#firstTimeNewPassword`, `#firstTimeConfirmPassword`, `#resetNewPassword`, `#resetConfirmPassword` updated to `minlength="8" maxlength="72"` with consistent placeholder.

- [ ] **Step 2: Wire `validateFullName` and `validatePassword` in `register.js`, `login.js`, and `auth-features.js`**

- `register.js`: validate `fullName` with `validateFullName` and `password` with `validatePassword` before `fetch('/api/auth/register/send-otp')`.
- `login.js` (`handleFirstTimeChangePassword`): validate `newPass` with `validatePassword` before `fetch('/api/auth/change-password-first-time')`.
- `auth-features.js` (`resetPasswordForm` submit handler): validate `newPassword` with `validatePassword` before `apiClient.post('/api/auth/reset-password', ...)`.

- [ ] **Step 3: Verify backend tests and inspect frontend references**

Run: `cd backend; .\mvnw.cmd test -Dtest=AuthRequestValidationTest,AuthServiceImplTest`
Expected: PASS.
