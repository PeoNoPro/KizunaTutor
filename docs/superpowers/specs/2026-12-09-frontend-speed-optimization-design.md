# Thiết kế: Tối ưu tốc độ tải trang (Hướng 1 — Ảnh & Cache)

**Ngày:** 2026-12-09  
**Quy mô:** Thay đổi nhỏ (Small change)

## Mục tiêu & Lý do
- Giảm mạnh dung lượng các ảnh sticker và ảnh nền đang nặng `1.5 MB – 5.24 MB` xuống kích thước phù hợp hiển thị web (`<= 512px` cho sticker, `<= 1280px` cho ảnh trang chủ) để giảm thời gian tải và giật lag.
- Giảm số lượng request hỏi lại server (`304`) khi chuyển trang bằng cách tinh chỉnh `Cache-Control` trong `frontend/server.js`.

## Không nằm trong phạm vi (Non-goals)
- Không thay đổi tên file ảnh (giữ nguyên toàn bộ đường dẫn trong HTML/JS).
- Không bỏ Tailwind CDN (`cdn.tailwindcss.com`) ở các trang HTML (thuộc Hướng 2).

## Ràng buộc (Constraints)
- Giữ nguyên định dạng `.png` / `.jpg` / `.webp` và độ trong suốt (alpha channel) của sticker.
- Không cache cứng `.html` (giữ `no-cache` cho `.html` để cập nhật trang mới hiển thị ngay).

## Thiết kế đề xuất
1. **Tối ưu & resize ảnh nặng trong `frontend/assets/`:**
   - Resize các ảnh sticker trong `frontend/assets/stickers/` và `frontend/assets/images/stickers/` có chiều dài/rộng > `512px` (hoặc dung lượng > `300 KB`) về tối đa `512px` (giữ nguyên tỉ lệ và kênh alpha).
   - Resize các ảnh lớn khác trong `frontend/assets/images/` (> `1280px` hoặc > `500 KB`) về tối đa `1280px` (giữ nguyên tỉ lệ).
2. **Tinh chỉnh `Cache-Control` trong [server.js](file:///c:/Users/Vuh26/Desktop/dev/KizunaTutor/frontend/server.js):**
   - Ảnh/font (`LONG_CACHE`): `public, max-age=604800` (7 ngày).
   - `.js` / `.css`: `public, max-age=300, stale-while-revalidate=86400` (cache 5 phút, tránh phải chờ hỏi server mỗi lần đổi trang).
   - `.html`: giữ `no-cache` (dùng `ETag`).
3. **Khuyến nghị hạ tầng (không cần sửa code):**
   - Kiểm tra **Settings → Region** trên Railway đặt ở **Singapore (`ap-southeast-1`)** cho gần người dùng Việt Nam và Supabase (`ap-south-1`).

## Kiểm thử
- Kiểm tra lại dung lượng toàn bộ ảnh trong `frontend/assets/` sau khi resize (đảm bảo không còn file sticker > `300 KB` và toàn bộ file vẫn đọc được kích thước hợp lệ).
- Kiểm tra `server.js` trả đúng `Cache-Control` cho `.png`, `.js`/`.css`, và `.html`.
