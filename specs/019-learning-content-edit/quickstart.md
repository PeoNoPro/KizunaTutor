# Quickstart: FE-19 — Sửa / xóa mục trong kho học liệu

1. Chạy backend (`backend`, JDK 17: `.\mvnw.cmd spring-boot:run`) và frontend (`node frontend/server.js`).
2. Đăng nhập bằng tài khoản cán bộ học vụ, mở "Kho học liệu".

## Sửa

1. Tab Danh sách → loại "Từ vựng" → tìm một từ → bấm "Sửa".
2. Đổi "Nghĩa tiếng Việt" → "Lưu thay đổi" → thấy toast "Đã lưu thay đổi." và dòng đổi nghĩa.
3. Xóa trống "Nghĩa tiếng Việt" → lỗi cạnh ô, không lưu.
4. Đổi (từ, cách đọc) thành một từ đã có → lỗi "… đã có trong kho học liệu.".
5. Loại "Kanji" → sửa một chữ có nét viết: ô chữ chỉ đọc, ô số nét khóa; đổi nghĩa lưu được.

## Xóa

1. Nhập thử 1 từ vựng bằng Excel → tab Danh sách sắp "Mới thêm" → bấm "Xóa" → xác nhận → toast "Đã xóa … khỏi kho học liệu.", số mục giảm 1.
2. Loại "Kanji" → bấm "Xóa" ở chữ có nét viết: hộp xác nhận bắt đầu bằng "Cảnh báo: chữ … có dữ liệu nét viết…". Bấm Hủy để không xóa.

## Từ lịch sử nhập

1. Tab Lịch sử nhập → "Xem chi tiết" một lần nhập → bảng "Các mục của lần nhập này còn trong kho" kèm "Còn X / N mục".
2. Sửa / xóa một mục trong bảng → bảng tải lại; tab Danh sách thấy thay đổi.

## Kiểm tra tự động

```bash
cd backend && .\mvnw.cmd test -Dtest=LearningContentEditTest
node --test frontend/tests/content-import-helpers.test.mjs
```
