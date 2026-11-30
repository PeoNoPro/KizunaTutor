# Research: FE-17 — Biểu mẫu xác minh gia sư

## R1. Nguồn danh mục địa chỉ

- **Quyết định**: Dùng `frontend/js/vn-address-data.js` (34 tỉnh, 3.321 phường / xã, sau 01/07/2025), tải động bằng `import()` như hồ sơ học viên và địa chỉ lớp học.
- **Lý do**: Đã có trong dự án, cùng nguồn với các trang khác; không cần gọi API ngoài hay thêm bảng.
- **Phương án loại**: Bảng tỉnh / phường trong DB + API mới (thêm migration, API ngoài phạm vi); gọi `provinces.open-api.vn` lúc chạy (phụ thuộc mạng ngoài).

## R2. Ô chọn

- **Quyết định**: Dùng lại `mountSearchableSelect` (`frontend/js/searchable-select.js`) — ô chọn có ô tìm không phân biệt dấu, dùng bàn phím được.
- **Lý do**: Danh sách phường của một tỉnh có thể tới hơn 160 mục; `<select>` thường khó tìm. Thành phần đã có, không phải viết mới.
- **Lưu ý**: Thành phần dùng màu chung của khu học viên; chấp nhận trên trang gia sư thay vì sửa thành phần của người khác.

## R3. Cách lưu địa chỉ

- **Quyết định**: Ghép "Phường / Xã, Tỉnh / Thành phố" bằng `composeAddress` và tách ngược bằng `parseAddress` (`frontend/js/address-helpers.js`), lưu vào cột `tutors.address` (VARCHAR 255) qua `PUT /api/tutor/verification` như cũ.
- **Lý do**: Không đổi API, DB; cán bộ học vụ và trang tìm gia sư vẫn đọc địa chỉ dạng chữ.
- **Phương án loại**: Thêm cột `province`, `ward` riêng (cần migration, sửa DTO, sửa trang cán bộ học vụ — vượt phạm vi).

## R4. Mục giấy tờ cố định

- **Quyết định**: Định nghĩa danh sách mục trong một helper thuần (`frontend/js/verification-document-slots.js`): mỗi mục có loại gửi lên, các loại được tính vào mục, cờ bắt buộc. Tên giấy tờ tự đặt theo tên mục, đánh số khi trùng.
- **Lý do**: Tách logic khỏi DOM để viết test `node --test`; backend vẫn nhận `type` + `title` như hợp đồng hiện có.
- **Chứng chỉ tiếng Nhật khác**: gộp vào mục bắt buộc "Chứng chỉ năng lực tiếng Nhật" (backend `isJapaneseProficiency()` đã coi hai loại tương đương), tải mới lưu loại `JLPT_CERTIFICATE`.

## R5. Kiểm tra phía máy chủ

- Không thêm kiểm tra địa chỉ thuộc danh mục: danh mục chỉ có ở frontend, chép sang backend là trùng dữ liệu. Ghi ở plan.md Complexity Tracking.
