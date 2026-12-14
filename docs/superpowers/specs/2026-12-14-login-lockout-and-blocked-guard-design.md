# Thiết kế: Khóa tạm 3 phút khi đăng nhập sai 5 lần & Chặn tài khoản bị khóa trên Frontend

- **Mục tiêu:**
  1. Khi người dùng nhập sai mật khẩu liên tiếp **5 lần**, tạm khóa đăng nhập tài khoản đó trong **3 phút** (lưu bền vững trong DB). Trong 3 phút này, dù nhập đúng mật khẩu hay đăng nhập bằng Google OAuth vẫn bị từ chối. Hết 3 phút cho đăng nhập lại bình thường; đăng nhập đúng sẽ reset bộ đếm về 0.
  2. Khi tài khoản bị khóa/cấm/chờ kích hoạt/xóa mềm (`accountStatus != ACTIVE` hoặc `deletedAt != null`), Frontend (`apiClient.js` và các màn hình Learning Support) phải tự xóa phiên (`localStorage` + cookie `access_token`) và đẩy về `/login` ngay khi Backend trả `401` (`ACCOUNT_BLOCKED`).

- **Không thuộc phạm vi:** Không thay đổi quy trình khóa vĩnh viễn (`SUSPENDED`/`BANNED`) của Manager, không sửa `api.js` (đã có `logoutBlockedAccount()` sẵn).

- **Hướng tiếp cận đã chốt (Cách 1 — Lưu DB):**
  - **Database (`database/migrations/051_user_login_lockout.sql`):** Thêm 2 cột vào bảng `users`:
    - `failed_login_attempts INTEGER NOT NULL DEFAULT 0`
    - `locked_until TIMESTAMPTZ NULL`
  - **Backend (`User.java` & `AuthServiceImpl.java`):**
    - `User.java`: thêm `failedLoginAttempts` (`int`, default `0`) và `lockedUntil` (`OffsetDateTime`).
    - `AuthServiceImpl.login(...)`: bỏ `readOnly = true`. Kiểm tra `user.getDeletedAt() != null || user.getAccountStatus() != UserAccountStatus.ACTIVE` (403) và `lockedUntil != null && lockedUntil.isAfter(now)` (423 Locked, thông báo thời gian chờ còn lại, kể cả khi mật khẩu đúng). Nếu sai mật khẩu: tăng `failedLoginAttempts`; nếu `>= 5`, set `lockedUntil = now + 3 phút` và báo tạm khóa 3 phút. Nếu hết 3 phút và nhập đúng: reset `failedLoginAttempts = 0`, `lockedUntil = null`.
    - `AuthServiceImpl.authenticateExistingGoogleUser(...)`: kiểm tra `lockedUntil != null && lockedUntil.isAfter(now)` để không thể lách khóa 3 phút qua Google Sign-In; nếu đã hết khóa và đăng nhập Google thành công thì reset `failedLoginAttempts = 0`, `lockedUntil = null`.
  - **Frontend (`frontend/js/api/apiClient.js`):**
    - Khi nhận `401` có `code === 'ACCOUNT_BLOCKED'` (hoặc `401` khi đang có token), xóa `kizuna_token`, `kizuna_user`, `access_token`, `refresh_token`, xóa cookie `access_token`, và chuyển hướng về `/login?error=account_blocked`.

- **Kiểm chứng:**
  - Backend unit tests (`AuthServiceLoginTest` / `AuthServiceImplTest`): sai 4 lần chưa khóa; sai lần 5 khóa 3 phút; trong 3 phút nhập đúng mật khẩu hoặc Google login vẫn bị chặn; sau 3 phút nhập đúng mật khẩu đăng nhập thành công và reset bộ đếm.
  - Frontend test (`node --test` nếu chạy ở môi trường có Node) & kiểm tra diff.
