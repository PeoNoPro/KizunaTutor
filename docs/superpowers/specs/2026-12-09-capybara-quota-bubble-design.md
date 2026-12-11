# Thiết kế: Khung thoại Capybara hiển thị lượt AI trên trang Đọc hiểu

**Ngày:** 2026-12-09  
**Quy mô:** Thay đổi nhỏ (Small change)

## Mục tiêu & Lý do
- Thay dòng thông báo `#aiQuotaBanner` dạng thanh ngang (`bolt` + `"Bạn còn ... lần sử dụng chức năng này."`) trên trang Đọc hiểu AI bằng một **khung thoại của nhân vật Capybara** (dùng ảnh sticker có sẵn trong `frontend/assets/stickers/`).
- Đặt khung thoại Capybara **cùng hàng** với nhóm nút hành động (`Làm sạch` và `Bắt đầu Luyện Đọc Hiểu AI`) theo đúng thứ tự:
  `(Capybara) ◀[ Bạn còn ... ]   [Làm sạch] [Bắt đầu Luyện Đọc Hiểu AI]`

## Không nằm trong phạm vi (Non-goals)
- Không thay đổi giao diện trang `ai-writing` (chỉ mở rộng `ai-quota-banner.js` theo hướng tùy chọn để không ảnh hưởng trang khác).
- Không thay đổi logic đếm lượt hay API `/api/ai-quota/me`.

## Ràng buộc (Constraints)
- Dùng ảnh sticker có sẵn trong `/assets/stickers/`:
  - Còn lượt / không giới hạn: `/assets/stickers/Lính Capybara Samurai Kawaii Giơ Ngón Cái.png`
  - Hết lượt / cảnh báo (`tone === 'warning'`): `/assets/stickers/Capybara Samurai Bị Sốc.png`
- Giữ nguyên cấu trúc CSS/Tailwind responsive (`flex-wrap`) để không tràn ngang trên màn hình hẹp.
- Khi chưa tải xong quota hoặc API lỗi (`#aiQuotaBanner` đang `hidden`), toàn bộ khối Capybara + bong bóng thoại đều ẩn theo (`hidden`).

## Phương án đã chọn
- **Cập nhật trực tiếp chân thẻ nhập liệu ở [ai-reading/index.html](file:///c:/Users/Vuh26/Desktop/dev/KizunaTutor/frontend/pages/ai-reading/index.html) + hỗ trợ `stickerEl` tùy chọn trong [ai-quota-banner.js](file:///c:/Users/Vuh26/Desktop/dev/KizunaTutor/frontend/js/ai-quota-banner.js):**
  - Đưa `#aiQuotaBanner` vào chung hàng chân thẻ (bên trái), bên phải là nhóm nút `#btnClearInput` (`Làm sạch`) và `#btnAnalyzeReading` (`Bắt đầu Luyện Đọc Hiểu AI`).
  - Trong `#aiQuotaBanner`: ảnh Capybara tròn (`w-10 h-10`) đứng bên trái, nối sang bong bóng thoại có mũi nhọn `◀` chứa `#aiQuotaText`, đổi màu viền/nền theo `tone` (`info`, `unlimited`, `warning`).

## Kiểm thử
- Bổ sung unit test trong `frontend/tests/ai-quota-banner.test.mjs` kiểm tra helper chọn ảnh sticker theo `tone` và kiểm tra markup trong `ai-reading/index.html` đặt `#aiQuotaBanner` cùng hàng trước `#btnClearInput` và `#btnAnalyzeReading`.
