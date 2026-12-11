# Thiết kế: Đồng bộ thu gọn Sidebar Học viên giống Gia sư (mốc 1024px)

**Ngày:** 2026-12-08  
**Quy mô:** Thay đổi nhỏ (Small change)

## Mục tiêu & Lý do
- Khắc phục lỗi sidebar học viên (`#learnerSidebar`) không ẩn/tắt được khi thu nhỏ màn hình hoặc bấm nút đóng (`#btnCloseSidebarMobile`, backdrop, phím `Escape`).
- Đồng bộ mốc thu gọn màn hình (breakpoint) của khung học viên về **`1024px` (`lg:`)** giống khung gia sư (`tutor-layout.js`), áp dụng cho cả dashboard/học tập (`learner-layout.js`) và trang hỗ trợ/chính sách (`learner-frame.css`).

## Không nằm trong phạm vi (Non-goals)
- Không thay đổi danh sách menu, màu sắc, nội dung hay cấu trúc các trang con.
- Không thêm nút thu gọn sidebar trên màn hình lớn (`>= 1024px`).

## Ràng buộc (Constraints)
- Phải giữ hoạt động trên cả 2 chế độ: trang dùng Tailwind (`learner-layout.js`) và trang dùng CSS biên dịch sẵn `.learner-frame` (`learner-frame.css`).
- Không được dùng `#learnerSidebar { transform: translateZ(0); }` vì bộ chọn ID sẽ ghi đè class `-translate-x-full`.

## Phương án đã chọn
- **Phương án A (Đồng bộ hoàn toàn với Gia sư ở mốc `1024px` / `lg`):**
  - *Lý do:* Khi thu nhỏ cửa sổ hoặc xem trên tablet, trải nghiệm học viên và gia sư nhất quán 100%; ngăn kéo sidebar tự ẩn dưới `1024px` và mở/tắt trơn tru qua nút menu, nút đóng `X`, backdrop, hoặc `Escape`.
  - *Đánh đổi:* Ở độ rộng `768px–1023px`, sidebar học viên cũng thu vào nút menu thay vì ghim sẵn.

## Thiết kế đề xuất
1. **Sửa [learner-layout.js](file:///c:/Users/Vuh26/Desktop/dev/KizunaTutor/frontend/components/learner-layout/learner-layout.js):**
   - Trong `injectGlobalLayoutStyles()`: xóa `transform: translateZ(0);` khỏi `#learnerSidebar` (giữ `backface-visibility: hidden; will-change: transform;`), và cập nhật `@media (max-width: 1023px)` cho `#learnerSidebarContainer { display: none; }` (chỉ ảnh hưởng trước khi placeholder được thay thế).
   - Trong `getLearnerSidebarHtml()` và `getLearnerHeaderHtml()`: đổi các class breakpoint từ `md:` sang `lg:` (`lg:static lg:translate-x-0`, `lg:hidden` cho `#btnCloseSidebarMobile`, `#learnerSidebarBackdrop`, `#btnOpenSidebarMobile`).
   - Trong `bindLearnerLayoutEvents()`: đổi `md:overflow-auto` sang `lg:overflow-auto` ở `openSidebar()` / `closeSidebar()`.
2. **Sửa [learner-frame.css](file:///c:/Users/Vuh26/Desktop/dev/KizunaTutor/frontend/styles/learner-frame.css):**
   - Đổi `@media(min-width:768px)` -> `@media(min-width:1024px)` và `@media(max-width:767px)` -> `@media(max-width:1023px)`.
3. **Kiểm thử:**
   - Thêm unit test kiểm tra HTML/CSS sinh ra bởi `learner-layout.js` (không còn `translateZ(0)` trên `#learnerSidebar`, dùng `lg:` thay cho `md:` ở sidebar/header/backdrop) và kiểm tra `learner-frame.css` dùng mốc `1024px`/`1023px`.
