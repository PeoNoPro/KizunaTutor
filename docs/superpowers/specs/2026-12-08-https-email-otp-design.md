# Thiết kế: Gửi Email OTP qua HTTPS API trên Railway

**Ngày:** 2026-12-08  
**Quy mô:** Thay đổi nhỏ (Small change)

## Mục tiêu & Lý do
- Khắc phục lỗi không gửi được email OTP đăng ký (và các email hệ thống khác) khi deploy trên **Railway** (nơi cổng SMTP `25/465/587` bị chặn trên các gói Free/Trial/Hobby).
- Giữ nguyên interface `JavaMailSender` để không phải sửa 8+ service đang dùng chung (`EmailServiceImpl`, `AuthServiceImpl`, `NotificationDispatchWorker`, `PaymentNotificationService`, v.v.).

## Không nằm trong phạm vi (Non-goals)
- Không đổi nhà cung cấp sang SMS OTP.
- Không thay đổi cấu trúc database hay giao diện trang Admin cấu hình email.

## Ràng buộc (Constraints)
- Chạy qua HTTPS cổng `443` để không bị firewall Railway chặn.
- Không lưu API key trong repo; đọc qua biến môi trường (`BREVO_API_KEY`) tương tự `MAIL_USERNAME` / `MAIL_PASSWORD`.
- Tương thích ngược với môi trường local: nếu không cấu hình `BREVO_API_KEY`, vẫn fallback về `JavaMailSender` (SMTP) như hiện tại.

## Các phương án đã cân nhắc
1. **Brevo Transactional Email HTTP API (`https://api.brevo.com/v3/smtp/email`) tích hợp trong `AdminMailConfiguration` (Đã chọn)**  
   - *Ưu điểm:* Dự án đã dùng Brevo sẵn; chỉ cần tích hợp một chỗ trong `SwitchingMailSender` (`AdminMailConfiguration`) là toàn bộ email trong hệ thống (OTP, quên mật khẩu, thanh toán, xác minh gia sư) đều chạy qua HTTPS `443`. Brevo cho phép gửi bằng email người gửi đã xác minh mà không bắt buộc mua domain riêng.
   - *Đánh đổi:* Phụ thuộc vào API key của Brevo (`BREVO_API_KEY`).
2. **Sửa riêng `EmailServiceImpl` gọi Resend / Brevo API**  
   - *Không chọn:* Chỉ sửa được email OTP đăng ký, các luồng email khác (quên mật khẩu, thanh toán, xác minh gia sư) vẫn bị lỗi timeout trên Railway. Resend cũng yêu cầu verify domain riêng để gửi tới email bất kỳ.

## Thiết kế đề xuất
1. **Tích hợp Brevo HTTP API vào `AdminMailConfiguration.SwitchingMailSender`:**
   - Thêm cấu hình `app.mail.brevo-api-key=${BREVO_API_KEY:}` trong `application.properties` và ghi chú trong `.env.example`.
   - Khi `BREVO_API_KEY` được cấu hình (và Admin không cấu hình tài khoản SMTP riêng, hoặc tài khoản Admin bị lỗi kết nối/SMTP bị chặn), `SwitchingMailSender` chuyển nội dung `MimeMessage` / `SimpleMailMessage` (người gửi, người nhận, tiêu đề, nội dung HTML/text) thành HTTP `POST` tới `https://api.brevo.com/v3/smtp/email` với header `api-key` bằng `java.net.http.HttpClient`.
   - Nếu gọi Brevo API thất bại (HTTP >= 400 hoặc lỗi mạng), ném `MailSendException` kèm status/message rõ ràng để ghi log và xử lý lỗi chuẩn Spring Mail.
2. **Báo lỗi rõ ràng khi gửi OTP đăng ký (`EmailServiceImpl`):**
   - Bỏ `@Async` (hoặc giữ đồng bộ với timeout ngắn) và không nuốt `Exception` ở `sendRegistrationOtpEmail` khi chạy production, để `POST /api/auth/register/send-otp` trả lỗi rõ ràng cho frontend nếu gửi thư thất bại thay vì mở modal nhập OTP giả.
3. **Kiểm thử:**
   - Viết unit test mock HTTP / `SwitchingMailSender` để kiểm tra: có `BREVO_API_KEY` thì gọi HTTPS API đúng payload; không có `BREVO_API_KEY` thì giữ nguyên hành vi SMTP cũ; lỗi HTTP trả về `MailSendException`.
