# Specification Quality Checklist: FE-17 — Biểu mẫu xác minh gia sư

**Purpose**: Kiểm tra chất lượng spec trước khi lập kế hoạch
**Created**: 2026-11-30
**Feature**: [spec.md](../spec.md)

## Content Quality

- [x] Không lẫn chi tiết cài đặt vào yêu cầu nghiệp vụ (tên cột chỉ nêu để khẳng định không đổi dữ liệu)
- [x] Tập trung vào thao tác của gia sư
- [x] Đủ các mục bắt buộc

## Requirement Completeness

- [x] Không còn mục [NEEDS CLARIFICATION] (người phụ trách yêu cầu không hỏi lại; các điểm mở đã quyết định theo nguyên tắc giữ chức năng hiện có, ghi ở Clarifications)
- [x] Yêu cầu kiểm thử được, không mơ hồ
- [x] Tiêu chí thành công đo được
- [x] Kịch bản chấp nhận đầy đủ cho US1–US3
- [x] Đã nêu trường hợp biên (địa chỉ cũ gõ tự do, lỗi tải danh mục, hồ sơ đã phê duyệt, giấy tờ bị từ chối / mất tệp)
- [x] Phạm vi rõ ràng (chỉ trang xác minh của gia sư)
- [x] Đã nêu giả định (danh mục địa chỉ ở frontend, không đổi API / DB)

## Feature Readiness

- [x] Mỗi FR có kịch bản chấp nhận tương ứng
- [x] Giữ nguyên chức năng hiện có (giấy tờ không bắt buộc, thay tệp, gỡ, yêu cầu cập nhật, FE-16)
- [x] Không chạm mã của thành viên khác (chỉ dùng lại `searchable-select.js`, `address-helpers.js`, `vn-address-data.js` không sửa)

## Notes

- Lời nhắn thiếu địa chỉ ở máy chủ đổi "nhập" → "chọn" (FR-011), thuộc mã FE-03 của người phụ trách.
