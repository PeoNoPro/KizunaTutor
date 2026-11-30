# Register Confirm Password & Submit Label Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add required password confirmation (`confirmPassword`) to registration (both frontend and backend) and rename the register submit button from `"Nhận mã xác thực OTP"` to `"Đăng ký"`.

**Architecture:** Add `confirmPassword` with `@NotBlank` and `@AssertTrue` matching check on `RegisterRequest`, add `#regConfirmPassword` input with visibility toggle on `frontend/pages/register/index.html`, and validate/send `confirmPassword` in `frontend/pages/register/register.js`.

**Tech Stack:** Java 17 / Jakarta Validation, JUnit 5, HTML5, Vanilla ES Modules.

**Spec:** `docs/superpowers/specs/2026-11-30-register-confirm-password-design.md`

## Global Constraints

- Keep `@ValidPassword` and existing `fullName`/`email`/`role` validation on `RegisterRequest`.
- Keep OTP flow (`/api/auth/register/send-otp` -> OTP modal) unchanged.

## Review Focus

- `RegisterRequest` with `password != confirmPassword` fails Bean Validation; `password == confirmPassword` passes.
- `AuthServiceImplTest` and `AuthRequestValidationTest` still pass after adding `confirmPassword`.
- `#btnSubmitRegistration` displays `"Đăng ký"` both on initial load and after `finally` reset in `register.js`.

---

### Task 1: Backend `RegisterRequest.confirmPassword` & Tests

**Files:**
- Modify: `backend/src/main/java/com/kizuna/features/auth/dto/request/RegisterRequest.java:25-39`
- Test: `backend/src/test/java/com/kizuna/features/auth/validation/AuthRequestValidationTest.java`

- [ ] **Step 1: Update `AuthRequestValidationTest.java` with `confirmPassword` and mismatch test**

Include `.confirmPassword("Strong@123")` on valid `RegisterRequest` builders and add a test asserting `confirmPassword = "Different@123"` produces a violation.

- [ ] **Step 2: Run `AuthRequestValidationTest` to verify failure (RED)**

Run: `cd backend; .\mvnw.cmd test -Dtest=AuthRequestValidationTest`
Expected: Compilation FAIL (`confirmPassword` method does not exist).

- [ ] **Step 3: Add `confirmPassword` and `@AssertTrue` check to `RegisterRequest.java`**

Add `@NotBlank(message = "Vui lòng nhập lại mật khẩu") private String confirmPassword;` and `isPasswordConfirmed()` annotated with `@AssertTrue(message = "Mật khẩu xác nhận không trùng khớp")`.

- [ ] **Step 4: Run `AuthRequestValidationTest` and `AuthServiceImplTest` (GREEN)**

Run: `cd backend; .\mvnw.cmd test "-Dtest=AuthRequestValidationTest,AuthServiceImplTest"`
Expected: PASS.

---

### Task 2: Frontend `#regConfirmPassword` & `"Đăng ký"` Button Label

**Files:**
- Modify: `frontend/pages/register/index.html:136-152`
- Modify: `frontend/pages/register/register.js:47-126`

- [ ] **Step 1: Add `#regConfirmPassword` and rename button to `"Đăng ký"` in `register/index.html`**

Add the `Xác nhận mật khẩu` field with `id="regConfirmPassword"`, `name="confirmPassword"`, `required`, `minlength="8"`, `maxlength="72"`, and password visibility toggle button (`data-toggle-password`, `data-password-target="#regConfirmPassword"`). Update `#btnSubmitRegistration` text from `Nhận mã xác thực OTP` to `Đăng ký`.

- [ ] **Step 2: Validate and send `confirmPassword` + update button reset text in `register.js`**

Read `#regConfirmPassword`, check `!confirmPassword` and `password !== confirmPassword`, include `confirmPassword` in the `/api/auth/register/send-otp` JSON body, and update the `finally` block button HTML to `<span>Đăng ký</span>`.
