# Auth UI Cleanup Design (Login & Register)

**Date:** 2026-11-30  
**Status:** Approved

## Intent & Why
- Loại bỏ toàn bộ sticker/logo hình capybara trên hai màn hình `/login` và `/register` để giao diện gọn gàng, tập trung vào form xác thực.
- Đồng bộ bố cục nút đăng nhập Google trên trang `/login` theo phong cách của trang `/register` (nút submit full-width, đường kẻ phân cách, nút Google full-width có nhãn rõ ràng) để nhất quán trải nghiệm người dùng.

## Goals / Non-Goals
- **Goals:**
  - Không còn hiển thị hay tải sticker capybara trên `/login` và `/register`.
  - Trang `/login` có nút `"Đăng nhập"` full-width, dải phân cách `"Hoặc đăng nhập bằng"`, và nút `"Đăng nhập trực tiếp với Google"` full-width trỏ về `/oauth2/authorization/google`.
- **Non-Goals:**
  - Không thay đổi luồng xác thực backend, OAuth2 role handling, hay các trang khác ngoài `/login` và `/register`.

## Constraints
- Giữ nguyên `href="/oauth2/authorization/google"` trên trang `/login` (không gắn `?role=ROLE_LEARNER` vì đăng nhập áp dụng cho mọi vai trò đã có tài khoản).
- Giữ nguyên toàn bộ modal (đổi mật khẩu lần đầu, quên mật khẩu 2 bước) và các `id`/`name` hiện có để không ảnh hưởng `login.js`.

## Approaches
- **Phương án được chọn:** Gỡ thẻ `<script type="module" src="/js/auth-stickers.js"></script>` khỏi `frontend/pages/login/index.html` và `frontend/pages/register/index.html`, đồng thời cập nhật markup phần nút submit + Google OAuth trong `frontend/pages/login/index.html` theo đúng cấu trúc Tailwind của `frontend/pages/register/index.html`.
- **Phương án loại bỏ:** Ẩn sticker bằng CSS (`display: none`) — vẫn tải script và ảnh không cần thiết; giữ nguyên nút Google icon-only cạnh nút Đăng nhập — không đạt yêu cầu đồng bộ bố cục.

## Changes
1. `frontend/pages/login/index.html`:
   - Chuyển nút `#btnLoginSubmit` thành `w-full` (bỏ flex row bọc ngoài nút Google).
   - Thêm dải phân cách `Hoặc đăng nhập bằng` và nút Google full-width `Đăng nhập trực tiếp với Google` (`href="/oauth2/authorization/google"`).
   - Xóa dòng `<script type="module" src="/js/auth-stickers.js"></script>`.
2. `frontend/pages/register/index.html`:
   - Xóa dòng `<script type="module" src="/js/auth-stickers.js"></script>`.
