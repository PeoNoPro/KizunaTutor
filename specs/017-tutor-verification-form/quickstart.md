# Quickstart: FE-17 — Biểu mẫu xác minh gia sư (trạng thái cuối, 2026-11-30)

## Kiểm tra tự động

```powershell
node --test "frontend/tests/verification-document-slots.test.mjs" "frontend/tests/verification-update-helpers.test.mjs" "frontend/tests/address-helpers.test.js"
cd backend; .\mvnw.cmd test "-Dtest=com.kizuna.features.verification.**.*Test,TutorPost*Test"
```

## Gia sư — hồ sơ chưa nộp (3 bước)

1. Chạy backend (8085) và `node frontend/server.js` (3000), đăng nhập gia sư chưa nộp hồ sơ, mở `/tutor/verification`.
2. **Bước 1 — Thông tin cá nhân + Chuyên môn**: không có nút "Lưu thay đổi"; dấu \* đỏ ở Họ và tên, Ngày sinh, Số điện thoại, Địa chỉ, Trình độ JLPT, Giới thiệu ngắn. Thông tin đã nhập ở Hồ sơ cá nhân (họ tên, số điện thoại, địa chỉ, JLPT, kinh nghiệm, giới thiệu) hiện sẵn.
3. Địa chỉ là **một ô**: bấm → chọn "Hà Nội" → cùng ô hiện danh sách phường (ô tìm "Tìm kiếm") → chọn "Phường Hai Bà Trưng" → ô hiện "Phường Hai Bà Trưng, Hà Nội"; "‹ Hà Nội" để đổi tỉnh.
4. Bỏ trống trường bắt buộc rồi bấm "Tiếp tục" → lỗi dưới từng ô, không sang bước 2. Đủ → sang bước 2 (thông tin đã được lưu).
5. **Bước 2 — Giấy tờ**: 3 thẻ "Căn cước công dân - mặt trước \*", "- mặt sau \*", "Chứng chỉ năng lực tiếng Nhật \*"; bấm thẻ để chọn ảnh; mỗi mặt CCCD một tệp. "Giấy tờ không bắt buộc": chọn loại rồi "Tải lên". Thiếu mục bắt buộc mà bấm "Tiếp tục" → thông báo "Còn thiếu: …".
6. Chuyển sang trang khác rồi quay lại → mở đúng bước đang dở (bước 2 nếu đã đủ thông tin nhưng thiếu giấy tờ).
7. **Bước 3 — Xác nhận**: tóm tắt có nút "Sửa" về từng bước; tick cam kết → "Nộp hồ sơ" → chế độ xem "Đang chờ thẩm định".

## Gia sư — sau khi nộp

8. **Đang chờ thẩm định**: chỉ xem; giấy tờ dạng thẻ có ảnh thu nhỏ và nút "Xem".
9. **Đã phê duyệt**: Thông tin cá nhân khóa (có ghi chú). Chuyên môn → "Sửa": đổi kinh nghiệm / giới thiệu → "Lưu thay đổi" lưu ngay; đổi trình độ JLPT → tự gửi yêu cầu, khối Chuyên môn hiện "đang chờ duyệt lên Nx".
10. Giấy tờ → "Cập nhật giấy tờ": thêm giấy tờ (chọn loại → Tải lên), "Đề nghị gỡ" / "Hoàn tác", tóm tắt, "Gửi yêu cầu cập nhật" (không có ô JLPT / ghi chú ở đây).
11. **Cần bổ sung**: khung phản hồi của cán bộ học vụ + 3 bước như hồ sơ chưa nộp; nộp lại ở bước 3.

## Cán bộ học vụ

12. `/academic/verifications` và `/academic/posts`: tab "Tất cả" đứng đầu; không còn đơn chờ → mở tab "Tất cả", còn đơn chờ → mở tab chờ duyệt; danh sách mới nhất lên đầu.
13. Hồ sơ xác thực: ô sắp xếp "Mới nhất / Cũ nhất". Duyệt bài đăng: bộ lọc trình độ JLPT, "Mới nhất / Cũ nhất", "Ngày gửi" (từ / đến ngày, "Xóa bộ lọc").
