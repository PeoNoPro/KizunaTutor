# Login Lockout (5 Attempts / 3 Minutes) & Blocked Account Frontend Guard Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Tạm khóa đăng nhập 3 phút trong DB khi sai mật khẩu 5 lần liên tiếp, và chặn tài khoản bị khóa ở lại trong giao diện web qua `apiClient.js`.

**Architecture:** Thêm `failed_login_attempts` và `locked_until` vào bảng `users` + `User.java`, cập nhật `AuthServiceImpl.login` và `authenticateExistingGoogleUser` để kiểm tra/cập nhật khóa 3 phút, và đồng bộ xử lý `401 ACCOUNT_BLOCKED` trong `frontend/js/api/apiClient.js`.

**Tech Stack:** Java 17, Spring Boot 3.3, JPA/PostgreSQL, JUnit 5 + Mockito, Vanilla JS (`apiClient.js`)

**Spec:** `docs/superpowers/specs/2026-12-14-login-lockout-and-blocked-guard-design.md`

## Global Constraints

- Ngưỡng khóa: `MAX_FAILED_LOGIN_ATTEMPTS = 5`, thời gian khóa: `LOGIN_LOCKOUT_DURATION = Duration.ofMinutes(3)`.
- Trong thời gian `lockedUntil > now`: cả `login()` (kể cả đúng mật khẩu) và `authenticateExistingGoogleUser()` đều phải từ chối với HTTP `423` (Locked) và thông báo rõ thời gian chờ.
- Hết 3 phút (`lockedUntil <= now`): cho đăng nhập lại bình thường; đăng nhập thành công reset `failedLoginAttempts = 0` và `lockedUntil = null`.
- Không thay đổi trạng thái `UserAccountStatus` (`ACTIVE` vẫn giữ nguyên khi khóa tạm 3 phút) để không lẫn với `PENDING` (chưa xác thực email) hay `SUSPENDED`/`BANNED` của Manager.
- Frontend `apiClient.js` khi nhận `401` có `code === 'ACCOUNT_BLOCKED'` phải xóa `kizuna_token`, `kizuna_user`, `access_token`, `refresh_token`, xóa cookie `access_token` và chuyển về `/login?error=account_blocked`.

## Review Focus

- Sai 4 lần liên tiếp → chưa khóa, lần 5 nhập đúng mật khẩu → đăng nhập thành công và reset `failedLoginAttempts = 0`.
- Sai 5 lần → lần 6 nhập đúng mật khẩu trong vòng 3 phút → vẫn bị từ chối (`423`) và không cấp JWT.
- Đang bị khóa 3 phút → đăng nhập bằng Google OAuth cùng email → vẫn bị từ chối (`423`).
- Sau 3 phút (`lockedUntil` đã qua) → nhập sai tiếp 1 lần nữa → đếm lại từ 1 (không khóa ngay lập tức lần nữa nếu vừa hết hạn khóa cũ), nhập đúng → reset về `0 / null`.
- Tài khoản đã `SUSPENDED`/`BANNED`/`LOCKED`/`PENDING` nhưng đang giữ JWT cũ ở `localStorage` → gọi qua `apiClient.js` nhận `401 ACCOUNT_BLOCKED` phải xóa sạch token và điều hướng về `/login`.

---

### Task 1: Thêm migration SQL & cập nhật entity `User.java`

**Files:**
- Create: `database/migrations/051_user_login_lockout.sql`
- Modify: `backend/src/main/java/com/kizuna/core/entity/User.java:54-60`

**Interfaces:**
- Produces: `User.getFailedLoginAttempts(): int`, `User.setFailedLoginAttempts(int)`, `User.getLockedUntil(): OffsetDateTime`, `User.setLockedUntil(OffsetDateTime)`

- [ ] **Step 1: Tạo `database/migrations/051_user_login_lockout.sql`**

Thêm 2 cột `failed_login_attempts INTEGER NOT NULL DEFAULT 0` và `locked_until TIMESTAMPTZ` vào bảng `users` (dùng `ADD COLUMN IF NOT EXISTS`).

- [ ] **Step 2: Cập nhật `User.java`**

Thêm `failedLoginAttempts` (`@Builder.Default private int failedLoginAttempts = 0;`) và `lockedUntil` (`private OffsetDateTime lockedUntil;`).

- [ ] **Step 3: Kiểm tra biên dịch**

Run: `.\mvnw.cmd test-compile -q`
Expected: Exit code `0`.

---

### Task 2: Khóa tạm 3 phút khi sai mật khẩu 5 lần trong `AuthServiceImpl`

**Files:**
- Modify: `backend/src/main/java/com/kizuna/features/auth/service/impl/AuthServiceImpl.java:381-445,535-575`
- Test: `backend/src/test/java/com/kizuna/features/auth/AuthServiceImplTest.java`

**Interfaces:**
- Consumes: `User.getFailedLoginAttempts()`, `User.setFailedLoginAttempts(int)`, `User.getLockedUntil()`, `User.setLockedUntil(OffsetDateTime)`

- [ ] **Step 1: Write failing tests in `AuthServiceImplTest.java`**

Thêm 4 unit test:
- `login_whenWrongPassword5Times_locksAccountFor3Minutes`
- `login_whenWithin3MinuteLockout_rejectsEvenWithCorrectPassword`
- `login_whenAfter3MinuteLockout_allowsValidLoginAndResetsCounter`
- `authenticateExistingGoogleUser_whenWithin3MinuteLockout_throws423`

- [ ] **Step 2: Run `AuthServiceImplTest` to verify RED**

Run: `.\mvnw.cmd test -Dtest=AuthServiceImplTest`
Expected: FAIL vì chưa có logic khóa 5 lần / 3 phút.

- [ ] **Step 3: Implement lockout logic in `AuthServiceImpl.java`**

- Bỏ `readOnly = true` ở `login(...)` (`@Transactional`).
- Thêm helper `ensureNotTemporarilyLocked(User user, OffsetDateTime now)` kiểm tra `lockedUntil != null && lockedUntil.isAfter(now)` → ném `BusinessException(423, ...)` kèm số phút/giây còn lại.
- Khi sai mật khẩu: nếu `lockedUntil` cũ đã hết hạn thì reset `failedLoginAttempts = 0`, `lockedUntil = null` trước khi cộng `1`; tăng `failedLoginAttempts`, nếu `>= 5` thì set `lockedUntil = now.plusMinutes(3)`, lưu `userRepository.save(user)` và ném `BusinessException(423, ...)` (nếu `< 5` thì lưu và ném `BadRequestException`).
- Khi `login` hoặc `authenticateExistingGoogleUser` thành công: gọi `ensureNotTemporarilyLocked(user, now)` trước, rồi reset `failedLoginAttempts = 0`, `lockedUntil = null` nếu `> 0` hoặc `!= null` và lưu lại.

- [ ] **Step 4: Run `AuthServiceImplTest` & Auth tests to verify GREEN**

Run: `.\mvnw.cmd test -Dtest="AuthServiceImplTest,JwtAuthenticationFilterTest,GoogleOAuth2HandlersTest"`
Expected: PASS (0 Failures, 0 Errors).

---

### Task 3: Chặn tài khoản bị khóa ở lại trong web qua `frontend/js/api/apiClient.js`

**Files:**
- Modify: `frontend/js/api/apiClient.js`
- Test: `frontend/tests/api-client-blocked.test.mjs`

**Interfaces:**
- Produces: `handleBlockedAccountResponse(status, body, storage, redirectFn)` (hoặc tích hợp trực tiếp trong `ApiClient.request`)

- [ ] **Step 1: Write failing test in `frontend/tests/api-client-blocked.test.mjs`**

Test `401` với `code: 'ACCOUNT_BLOCKED'` xóa `kizuna_token`, `kizuna_user`, `access_token`, `refresh_token` và gọi chuyển hướng về `/login?error=account_blocked`.

- [ ] **Step 2: Update `frontend/js/api/apiClient.js`**

Kiểm tra `response.status === 401` kèm `data?.code === 'ACCOUNT_BLOCKED'` trong luồng xử lý response của `ApiClient` → xóa token trong `localStorage`, xóa cookie `access_token`, và chuyển trang về `/login?error=account_blocked`.

- [ ] **Step 3: Verify**

Kiểm tra `git diff` và chạy `node --test` nếu môi trường có Node.
