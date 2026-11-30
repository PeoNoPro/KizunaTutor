# Contract: FE-17 — API dùng lại, không đổi

FE-17 không thêm, bớt, đổi tên endpoint hay trường. Chỉ đổi cách giao diện điền giá trị.

## `PUT /api/tutor/verification` (UC-23, đã có)

- `address`: chuỗi "Phường / Xã, Tỉnh / Thành phố" (ví dụ `"Phường Hai Bà Trưng, Thành phố Hà Nội"`) hoặc `""`. Giới hạn 255 ký tự như cũ.
- Các trường khác không đổi.

## `POST /api/tutor/verification/documents` (multipart, đã có)

- `type`: loại theo mục giấy tờ (`IDENTITY_DOCUMENT`, `JLPT_CERTIFICATE`, `DEGREE`, `TEACHING_CERTIFICATE`, `OTHER`).
- `title`: tên tự đặt theo mục.
- `file`: PDF / PNG / JPG, tối đa 10MB (không đổi).

## `POST /api/tutor/verification/submit` (UC-24, đã có)

- Lỗi `SUBMISSION_INCOMPLETE`: trường `fields.address` đổi lời nhắn thành `"Vui lòng chọn địa chỉ."` (trước: "Vui lòng nhập địa chỉ."). Mã lỗi và cấu trúc không đổi.
- (Lần 2) Điều kiện giấy tờ tùy thân: cần ít nhất **2** giấy tờ loại `IDENTITY_DOCUMENT` không bị từ chối và còn tệp (mặt trước + mặt sau). Thiếu thì `missingDocuments` chứa `"Căn cước công dân (mặt trước và mặt sau)"` (trước: "Giấy tờ tùy thân"). Trường `missingRequirements` của `GET /api/tutor/verification` dùng cùng nhãn.
- Giao diện gửi `title` cố định cho hai mặt: `"Căn cước công dân - mặt trước"`, `"Căn cước công dân - mặt sau"`.

## `PUT /api/tutor/verification/documents/{id}` (đã có)

- Giao diện không còn gửi `type` (bỏ ô đổi loại); vẫn gửi `file` khi "Thay tệp". Endpoint giữ nguyên.

## (Lần 3) `GET /api/academic/posts` — thêm tham số lọc (tùy chọn, không bắt buộc)

| Tham số | Giá trị | Lỗi |
| --- | --- | --- |
| `jlptLevel` | `N1`–`N5` (trình độ JLPT cao nhất của gia sư); trống = mọi trình độ | khác N1–N5 → 400 "Trình độ JLPT không hợp lệ." |
| `submittedFrom`, `submittedTo` | `yyyy-MM-dd`, tính theo ngày gửi hiển thị (`submittedAt` = cột `updated_at`), gồm cả ngày cuối | từ > đến → 400 "Ngày kết thúc phải sau hoặc bằng ngày bắt đầu." |
| `sort` | `newest` (mặc định) / `oldest` | — |

Các tham số cũ (`status`, `keyword`, `page`, `size`) và dạng phản hồi không đổi.

## (Lần 4) `PUT /api/tutor/verification` khi hồ sơ đã phê duyệt

Chỉ lưu `bio` (tối thiểu 20 ký tự) và `experienceYears`; bỏ qua `fullName`, `dateOfBirth`, `phone`, `address`, `highestJlptLevel` (trước đây lưu được `phone`, `address`). Lỗi chỉ còn ở trường `bio`. Dạng yêu cầu / phản hồi không đổi.
