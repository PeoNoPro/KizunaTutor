# Auth Input & Password Validation Hardening Design

**Date:** 2026-11-30  
**Status:** Draft (Pending User Approval)

## Intent & Why
- Siết chặt kiểm tra ký tự đầu vào cho luồng đăng ký (`RegisterRequest`, `/register`) để ngăn mật khẩu yếu, chuỗi quá dài vượt giới hạn 72 bytes của BCrypt, khoảng trắng thừa/ký tự điều khiển, và leo thang `role` qua API.
- Đồng nhất quy tắc mật khẩu mạnh trên toàn bộ các luồng xác thực: Đăng ký (`/register`), Quên mật khẩu - bước đặt lại (`/login`), và Đổi mật khẩu lần đầu (`/login`), khớp cả backend lẫn frontend.

## Goals / Non-Goals / Anti-Goals
- **Goals:**
  - Một quy tắc mật khẩu duy nhất dùng chung giữa backend (`@ValidPassword`) và frontend (`auth-validation.js`).
  - Kiểm tra chặt chẽ `fullName`, `email`, `password`, `role` trên `RegisterRequest`.
  - Thông báo lỗi tiếng Việt rõ ràng, nhất quán khi người dùng nhập thiếu điều kiện.
- **Non-Goals:**
  - Không thay đổi quy tắc đăng nhập (`LoginRequest`) để tránh khóa tài khoản cũ đang dùng mật khẩu yếu hơn.
  - Không thay đổi `ChangePasswordRequest` trong module `profile` (hiện tuân theo `contracts/profile-api.md` với quy tắc 8–64 ký tự chữ + số).
- **Anti-Goals:**
  - Không làm hỏng các luồng OAuth2 Google (tạo user với mật khẩu random UUID đã hash).
  - Không trim mật khẩu của người dùng một cách âm thầm; nếu có khoảng trắng thì từ chối rõ ràng.

## Constraints
- BCrypt chỉ băm tối đa 72 bytes; giới hạn độ dài mật khẩu tối đa `72` ký tự (với ASCII; hoặc kiểm tra độ dài UTF-8 bytes `<= 72` nếu có ký tự đa byte).
- Phải giữ nguyên hành vi `AuthServiceImpl` và các modal hiện có trên `/login` và `/register`.

## Approaches
- **Phương án 1 (Chỉ siết phần Đăng ký):** Nhanh, gọn, nhưng để lại sự không đồng nhất với Quên mật khẩu (`min = 6`) và Đổi mật khẩu lần đầu (`min = 8`, không check ký tự).
- **Phương án 2 (Được chọn — Đồng nhất toàn bộ luồng Auth):** Tạo `@ValidPassword` dùng chung cho `RegisterRequest`, `ResetPasswordRequest`, `FirstTimePasswordChangeRequest`, kết hợp `auth-validation.js` dùng chung cho `register.js` và `login.js`. Đảm bảo nhất quán 100% giữa các màn hình Auth.
- **Phương án 3 (Mức nhẹ):** Chỉ yêu cầu chữ + số, bỏ qua chữ hoa và ký tự đặc biệt — không đủ mạnh theo yêu cầu siết chặt.

## Detailed Design

### 1. Quy tắc mật khẩu thống nhất (`@ValidPassword` & `validatePassword`)
- Độ dài: `8` đến `72` ký tự (và tổng số byte UTF-8 `<= 72`).
- Không chứa bất kỳ ký tự khoảng trắng nào (`\s`).
- Bắt buộc có ít nhất:
  - 1 chữ cái viết hoa (`A-Z`)
  - 1 chữ cái viết thường (`a-z`)
  - 1 chữ số (`0-9`)
  - 1 ký tự đặc biệt (không phải chữ cái, không phải số, không phải khoảng trắng)

### 2. Backend (`com.kizuna.features.auth`)
- Tạo annotation `@ValidPassword` + `PasswordConstraintValidator` trong `com.kizuna.features.auth.validation` (hoặc `core.validation`).
- Áp dụng `@ValidPassword` cho:
  - `RegisterRequest.password`
  - `ResetPasswordRequest.newPassword`
  - `FirstTimePasswordChangeRequest.newPassword`
- Siết chặt các trường khác trong `RegisterRequest`:
  - `fullName`: `@NotBlank`, `@Size(min = 2, max = 100)`, `@Pattern(regexp = "^[\\p{L}\\s'-]+$")` (chỉ chữ cái Unicode, khoảng trắng, `-`, `'`; chặn `< > { }`, số, ký tự điều khiển).
  - `email`: `@NotBlank`, `@Email`, `@Size(max = 255)`.
  - `role`: `@Pattern(regexp = "^(ROLE_LEARNER|ROLE_TUTOR)$")` (cho phép `null`/mặc định `ROLE_LEARNER`, chặn `ROLE_ADMIN`/`ROLE_MANAGER`...).

### 3. Frontend (`frontend/js` & `frontend/pages`)
- Tạo `frontend/js/auth-validation.js` export `validatePassword(password)` và `validateFullName(fullName)`.
- Cập nhật `frontend/pages/register/index.html` & `register.js`:
  - Input `#regPassword`: `minlength="8"`, `maxlength="72"`, cập nhật placeholder/hướng dẫn rõ yêu cầu mật khẩu.
  - Input `#regFullName`: `minlength="2"`, `maxlength="100"`.
  - Validate trước khi gọi `/api/auth/register/send-otp`.
- Cập nhật `frontend/pages/login/index.html` & `login.js`:
  - Các input mật khẩu mới (`#firstTimeNewPassword`, `#firstTimeConfirmPassword`, `#resetNewPassword`, `#resetConfirmPassword`): `minlength="8"`, `maxlength="72"`.
  - Dùng `validatePassword` trong handler submit của form đổi mật khẩu lần đầu và form đặt lại mật khẩu.

### 4. Verification
- Backend: Unit test cho `PasswordConstraintValidator` và Bean Validation trên `RegisterRequest`, `ResetPasswordRequest`, `FirstTimePasswordChangeRequest`.
- Frontend: Unit test cho `auth-validation.js` (kiểm tra các case hợp lệ, thiếu hoa/thường/số/đặc biệt, có khoảng trắng, quá ngắn `< 8`, quá dài `> 72` hoặc `> 72` UTF-8 bytes, họ tên chứa `<script>`).
