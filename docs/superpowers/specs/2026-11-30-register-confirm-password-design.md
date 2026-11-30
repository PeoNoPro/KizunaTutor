# Register Confirm Password & Submit Label Design

**Date:** 2026-11-30  
**Status:** Approved

## Intent & Why
- Yêu cầu người dùng nhập lại mật khẩu khi đăng ký để tránh gõ sai mật khẩu trước khi xác thực OTP.
- Đổi nhãn nút gửi form đăng ký từ `"Nhận mã xác thực OTP"` thành `"Đăng ký"` để trực quan và quen thuộc hơn với người dùng.

## Goals / Non-Goals
- **Goals:**
  - Thêm ô `#regConfirmPassword` (`Xác nhận mật khẩu`, có nút ẩn/hiện) trên `/register`.
  - Kiểm tra khớp `password === confirmPassword` ở cả frontend (`register.js`) và backend (`RegisterRequest`).
  - Đổi nhãn nút `#btnSubmitRegistration` thành `"Đăng ký"` (cả HTML tĩnh và trạng thái reset trong `register.js`).
- **Non-Goals:**
  - Không thay đổi luồng gửi/xác thực OTP (`OtpServiceImpl` vẫn gửi OTP sau khi submit form).

## Changes
1. **Backend (`RegisterRequest.java`):**
   - Thêm trường `confirmPassword` với `@NotBlank(message = "Vui lòng nhập lại mật khẩu")`.
   - Thêm `@AssertTrue(message = "Mật khẩu xác nhận không trùng khớp")` (`isPasswordConfirmed()`).
   - Cập nhật các test `RegisterRequest.builder()` trong `AuthRequestValidationTest.java` (và thêm case test mismatch).
2. **Frontend (`register/index.html` & `register.js`):**
   - Thêm ô `#regConfirmPassword` (`name="confirmPassword"`, `minlength="8"`, `maxlength="72"`, có toggle `data-toggle-password`).
   - Đổi `<span>Nhận mã xác thực OTP</span>` thành `<span>Đăng ký</span>` ở `register/index.html` và `register.js`.
   - Trong `register.js`, kiểm tra `password !== confirmPassword` trước khi gọi `/api/auth/register/send-otp` và gửi kèm `confirmPassword` trong payload JSON.
