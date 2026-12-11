# Thiết kế: Khung thông báo nổi (Floating Overlay Alert) cho khu vực Xác thực

**Ngày:** 2026-12-10  
**Quy mô:** Thay đổi nhỏ (Small change)

## Mục tiêu & Lý do
- Loại bỏ hoàn toàn hiện tượng xê dịch bố cục (layout shift) khi hiển thị thông báo thành công / lỗi trên `/login` và `/register` (bao gồm cả các modal: nhập OTP, đổi mật khẩu lần đầu, chọn vai trò Google).
- Hiển thị thông báo dạng **field box nổi đè lên trên** ở chính giữa phía trên màn hình, tự động ẩn sau **5 giây** và có nút **`×`** để tắt nhanh.

## Không nằm trong phạm vi (Non-goals)
- Không thay đổi thông báo toast chung của các trang khác (`main.js` `showToast`).
- Không thay đổi API hoặc logic xác thực phía Backend.

## Ràng buộc (Constraints)
- Dùng `textContent` để hiển thị nội dung thông báo (chống XSS).
- Phải nằm trên cả header (`z-50`) và các modal (`z-50`), dùng `z-[80]`, căn giữa phía trên (`fixed top-5 left-1/2 -translate-x-1/2 w-[calc(100%-2rem)] max-w-md`).
- Khi hiển thị thông báo mới trong lúc thông báo cũ đang chạy bộ đếm, phải `clearTimeout` cũ và bắt đầu lại đúng `5000ms`.
- Khi bấm nút tắt nhanh (`×`) hoặc gọi `hide...Alert()`, phải `clearTimeout` và ẩn khung ngay lập tức.

## Thiết kế đề xuất
1. **Tạo helper dùng chung [auth-alert.js](file:///c:/Users/Vuh26/Desktop/dev/KizunaTutor/frontend/js/auth-alert.js):**
   - `showFloatingAuthAlert(message, type = 'danger', { durationMs = 5000 } = {})`:
     - Tự tạo/tái sử dụng 1 phần tử `#authFloatingAlert` gắn trực tiếp vào `document.body` (vị trí `fixed top-5 left-1/2 -translate-x-1/2 z-[80]`).
     - Hỗ trợ `type === 'success'` (xanh emerald) và `'danger'` (đỏ rose), kèm icon `check_circle` / `warning`, nội dung `.textContent`, và nút đóng `×` (`aria-label="Đóng thông báo"`).
     - Tự động ẩn sau `5000ms` (reset timer khi gọi lại).
   - `hideFloatingAuthAlert()`: hủy timer và ẩn `#authFloatingAlert`.
2. **Cập nhật [login.js](file:///c:/Users/Vuh26/Desktop/dev/KizunaTutor/frontend/pages/login/login.js) & [register.js](file:///c:/Users/Vuh26/Desktop/dev/KizunaTutor/frontend/pages/register/register.js):**
   - `showLoginAlert` / `hideLoginAlert` và `showRegisterAlert` / `hideRegisterAlert` / `showOtpAlert` / `hideOtpAlert` gọi sang `showFloatingAuthAlert` / `hideFloatingAuthAlert` (và ẩn các `#loginAlertBox`, `#registerAlertBox`, `#otpAlertBox`, `#firstTimeModalAlert`, `#googleRoleModalAlert` cũ để không bao giờ đẩy bố cục).
   - Trong `login.js`, chuyển các chỗ ghi trực tiếp vào `#firstTimeModalAlert` và `#googleRoleModalAlert` sang `showLoginAlert(...)` để đồng bộ cùng 1 khung nổi giữa phía trên màn hình.

## Kiểm thử
- Tạo unit test `frontend/tests/auth-alert.test.mjs` kiểm tra: hiển thị `success`/`danger` dùng `textContent`, nút tắt nhanh `×` ẩn ngay và hủy timer, và tự ẩn sau 5000ms (kèm reset timer khi có thông báo mới).
