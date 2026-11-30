# Data Model: FE-17 — Biểu mẫu xác minh gia sư (trạng thái cuối, 2026-11-30)

Không thêm bảng / cột, không migration. Dùng lại dữ liệu của FE-03.

## Dữ liệu dùng lại

| Bảng / cột | Dùng thế nào |
| --- | --- |
| `users.full_name`, `tutors.phone`, `tutors.date_of_birth`, `tutors.highest_jlpt_level`, `tutors.experience_years`, `tutors.bio` | Thông tin bước 1. Cùng cột với trang Hồ sơ cá nhân (FE-02) nên thông tin nhập ở đó được dùng sẵn. `tutors.phone` trống thì hiển thị số của tài khoản (`users.phone`). |
| `tutors.address` (VARCHAR 255) | Lưu "Phường / Xã, Tỉnh / Thành phố" (ví dụ "Phường Hai Bà Trưng, Thành phố Hà Nội") từ **một ô chọn** địa chỉ. Đọc được cả dạng "Tỉnh - Khu vực" do trang Hồ sơ cá nhân lưu. Chuỗi rỗng = chưa có. |
| `tutor_credentials.credential_type`, `title` | Loại và tên giấy tờ theo mục (bảng dưới). |
| `tutor_verification_histories` | Yêu cầu cập nhật hồ sơ đã phê duyệt (đổi JLPT, thêm / gỡ giấy tờ) như FE-03. |

## Mục giấy tờ

| Mục | Bắt buộc | Loại gửi lên | Tên gửi lên | Tính vào mục |
| --- | --- | --- | --- | --- |
| Căn cước công dân - mặt trước | Có (1 tệp) | `IDENTITY_DOCUMENT` | "Căn cước công dân - mặt trước" | Giấy tờ tùy thân đúng tên này |
| Căn cước công dân - mặt sau | Có (1 tệp) | `IDENTITY_DOCUMENT` | "Căn cước công dân - mặt sau" | Giấy tờ tùy thân đúng tên này |
| Chứng chỉ năng lực tiếng Nhật | Có | `JLPT_CERTIFICATE` | "Chứng chỉ năng lực tiếng Nhật", "(2)"… | `JLPT_CERTIFICATE`, `OTHER_JAPANESE_CERTIFICATE` |
| Giấy tờ không bắt buộc (ô chọn loại) | Không | `DEGREE` / `TEACHING_CERTIFICATE` / `OTHER` | Tên loại, "(2)"… | Ba loại đó |

- Mục bắt buộc "đã đủ": có giấy tờ thuộc mục, không `REJECTED`, còn xem được tệp.
- Máy chủ: đủ điều kiện nộp khi có **≥ 2** giấy tờ tùy thân dùng được (`VerificationViewAssembler.MIN_IDENTITY_DOCUMENTS`) và ≥ 1 chứng chỉ tiếng Nhật; nhãn còn thiếu "Căn cước công dân (mặt trước và mặt sau)".
- Giấy tờ tùy thân tên khác (tải trước FE-17) hiện ở khung "Giấy tờ tùy thân đã tải trước đây".

## Quy tắc sửa theo trạng thái

| Trạng thái | Giao diện | Sửa được |
| --- | --- | --- |
| Chưa nộp / Cần bổ sung / Bị từ chối đã hết 3 ngày chờ | 3 bước: Thông tin → Giấy tờ → Xác nhận và nộp | Tất cả; thông tin lưu khi bấm "Tiếp tục" ở bước 1 và khi nộp |
| Đang chờ thẩm định / Bị từ chối còn thời gian chờ | Chế độ xem | Không |
| Đã phê duyệt | Chế độ xem | Chuyên môn: kinh nghiệm, giới thiệu (lưu ngay); trình độ JLPT (gửi yêu cầu cập nhật). Giấy tờ: thêm / thay / đề nghị gỡ (gửi yêu cầu cập nhật). Thông tin cá nhân **không sửa được** — máy chủ bỏ qua họ tên, ngày sinh, số điện thoại, địa chỉ, JLPT gửi kèm `PUT`. |

Vào lại trang khi đang làm dở: mở bước 1 nếu thông tin chưa đủ, bước 2 nếu thiếu giấy tờ bắt buộc, bước 3 nếu đủ (`resumeStep`).
