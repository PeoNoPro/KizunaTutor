# Thiết kế: Sửa Cache-Control cho JS/CSS ở `frontend/server.js`

- **Mục tiêu:** Đảm bảo trình duyệt luôn kiểm tra phiên bản mới nhất của file `.js`, `.mjs`, `.css` khi điều hướng trang hoặc reload, tránh giữ bản cũ 5 phút (`max-age=300, stale-while-revalidate=86400`), đồng thời vẫn giữ tốc độ nhờ `ETag` (`304 Not Modified`), `gzipCache` và cache 1 tuần cho ảnh/font.
- **Không thuộc phạm vi:** Không đổi cơ chế build/bundler, không thêm query hash vào HTML, không đổi `LONG_CACHE` (`.png`, `.jpg`, `.jpeg`, `.webp`, `.ico`, `.woff`, `.woff2`, `.ttf`).
- **Hướng tiếp cận đã chốt:**
  - Trả `Cache-Control: no-cache` cho `.js`, `.mjs`, `.css` (giống `.html`).
  - Giữ `public, max-age=604800` cho các định dạng trong `LONG_CACHE`.
  - Lý do loại các hướng khác: giảm `max-age` vẫn còn khoảng trễ giữ file cũ; gắn `?v=hash` vào HTML đòi hỏi sửa hàng loạt trang không qua bundler.
- **Phạm vi thay đổi:**
  - `frontend/server.js`: cập nhật biểu thức `cacheControl` (dòng 321–325) và comment mô tả ở dòng 6.
- **Kiểm chứng:** Khởi động/kiểm tra HTTP response cho `.js`, `.css` trả `Cache-Control: no-cache`, có `ETag`, và trả `304` khi gửi `If-None-Match` khớp `ETag`; file ảnh/font vẫn trả `public, max-age=604800`.
