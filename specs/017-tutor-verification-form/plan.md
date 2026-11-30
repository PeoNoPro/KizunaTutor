# Implementation Plan: FE-17 — Biểu mẫu xác minh gia sư

**Branch**: `han` | **Date**: 2026-11-30 | **Spec**: [spec.md](spec.md)

## Summary

Đổi trang "Xác minh hồ sơ gia sư" của gia sư: (1) trường Địa chỉ chọn tỉnh rồi phường từ danh mục có sẵn, ghép chuỗi lưu vào cột `address` cũ; (2) dấu \* đỏ cho trường bắt buộc; (3) mục giấy tờ thành danh sách mục cố định theo loại, mỗi mục một nút tải lên. Gần như toàn bộ ở frontend; backend chỉ đổi một lời nhắn. Không đổi API, DB.

**Trạng thái cuối (sau các lần điều chỉnh 2–5, 2026-11-30)** — xem [data-model.md](data-model.md), [quickstart.md](quickstart.md):
- Trang theo **phương án A**: hồ sơ sửa được hiện 3 bước (Thông tin → Giấy tờ → Xác nhận và nộp), không có nút lưu riêng, giữ tiến trình khi vào lại; hồ sơ đã nộp hiện chế độ xem có ảnh thu nhỏ giấy tờ.
- Địa chỉ là **một ô** (tỉnh → phường trong cùng ô, `js/address-cascade-select.js`).
- Bắt buộc **CCCD mặt trước + mặt sau** (máy chủ: ≥ 2 giấy tờ tùy thân).
- Đã phê duyệt **chỉ sửa Chuyên môn và Giấy tờ**; máy chủ bỏ qua thông tin cá nhân trong `PUT /api/tutor/verification` (đổi hợp đồng, xem contracts lần 4). Đổi JLPT ở khối Chuyên môn (gửi yêu cầu cập nhật).
- Dùng sẵn thông tin đã nhập ở Hồ sơ cá nhân (FE-02): đọc địa chỉ dạng "Tỉnh - Khu vực", lấy số điện thoại tài khoản khi hồ sơ gia sư chưa có.
- Trang cán bộ học vụ: tab "Tất cả" đầu tiên và mặc định khi không còn đơn chờ; mới nhất lên đầu; bộ lọc cho Duyệt bài đăng (thêm tham số `GET /api/academic/posts`).

## Technical Context

- **Frontend**: HTML + Tailwind CDN + JS module thuần. Trang `frontend/pages/tutor-verification/`.
- **Dùng lại (không sửa)**: `js/searchable-select.js`, `js/address-helpers.js`, `js/vn-address-data.js`, `js/api.js`.
- **Mới**: `js/verification-document-slots.js` (helper thuần: mục giấy tờ, tên tự đặt, địa chỉ tỉnh / phường) + test `tests/verification-document-slots.test.mjs`.
- **Backend**: `VerificationViewAssembler`, `TutorVerificationServiceImpl` — lời nhắn thiếu địa chỉ.
- **Test**: `node --test`; JUnit các lớp test xác minh hiện có.

## Constitution Check

| Nguyên tắc | Đánh giá |
| --- | --- |
| I. Tiếng Việt, không lộ mã | Nhãn mục giấy tờ tiếng Việt; mã loại chỉ dùng nội bộ. ✅ |
| II. Dữ liệu thật | Danh mục địa chỉ là dữ liệu hành chính thật có sẵn; giấy tờ từ API. Lỗi tải danh mục có thông báo. ✅ |
| III. Kiến trúc phân hệ | Không gọi chéo feature; backend chỉ sửa chuỗi trong `verification`. ✅ |
| IV. Giao diện chuẩn | Giữ lớp `tv-*` của khu gia sư; ô chọn tìm kiếm dùng thành phần chung. ✅ |
| V. Ranh giới, test, Git | Có test helper mới; chạy lại test xác minh; không tự commit / push. ✅ |

## Project Structure

```
specs/017-tutor-verification-form/   spec, plan, research, data-model, contracts, quickstart, tasks, checklists
frontend/js/verification-document-slots.js          (mới)
frontend/tests/verification-document-slots.test.mjs (mới)
frontend/pages/tutor-verification/index.html        (sửa)
frontend/pages/tutor-verification/tutor-verification.js (sửa)
backend/.../verification/service/VerificationViewAssembler.java      (sửa lời nhắn)
backend/.../verification/service/impl/TutorVerificationServiceImpl.java (sửa lời nhắn)
```

## Complexity Tracking

| Lệch / quyết định | Lý do | Phương án đơn giản hơn bị loại |
| --- | --- | --- |
| Máy chủ không kiểm tra địa chỉ thuộc danh mục | Danh mục chỉ có ở frontend; chép sang Java là trùng 91KB dữ liệu | Thêm bảng địa giới + API: vượt phạm vi, cần migration |
| Ô chọn dùng màu của thành phần chung (khu học viên) | Không sửa mã người khác | Viết ô chọn riêng cho khu gia sư: thừa mã |
| Giữ mục không bắt buộc | Giữ chức năng tải thêm bằng cấp / chứng chỉ sư phạm | Bỏ hẳn: mất chức năng hiện có |
| Giữ nhận PDF | Người phụ trách nói "mục ảnh"; giữ định dạng cũ để không đổi kiểm tra máy chủ và giấy tờ đã nộp | Chỉ nhận ảnh: phải đổi `VerificationDocumentStorage` |

## Ghi chú triển khai (2026-11-30)

- Đã làm T001–T010. Test: `verification-document-slots.test.mjs` 10/10, cùng `verification-update-helpers` và `address-helpers` 25/25; JUnit xác minh (TutorVerificationServiceTest, VerificationReviewServiceTest, VerificationStateMachineTest, VerificationSummaryTest, VerificationDocumentStorageTest) 131 test, 0 lỗi.
- Kiểm tra giao diện bằng trang thử ngoài repo (giả lập phản hồi API, không gọi backend / DB): địa chỉ chọn sẵn đúng, địa chỉ cũ gõ tự do có nhắc chọn lại, mục giấy tờ và dấu * hiển thị đúng. Chưa thử tải tệp thật trên giao diện với tài khoản gia sư — người phụ trách kiểm tra theo quickstart.md.
- `.tv-btn-small` ghi đè nền của `.tv-btn-primary`, nên nút "Tải lên" của mục bắt buộc chưa có tệp dùng `tv-btn tv-btn-primary` cỡ thường (không sửa CSS chung).

## Điều chỉnh lần 2 (2026-11-30)

- Ô địa chỉ một trường viết mới ở `frontend/js/address-cascade-select.js` (không sửa `searchable-select.js` của nhóm; chỉ dùng lại hàm `filterOptions`).
- Bỏ nút lưu với hồ sơ chưa nộp: thông tin lưu qua `PUT /api/tutor/verification` ngay trước `POST /submit` (luồng có sẵn). Hồ sơ đã phê duyệt vẫn cần nút lưu vì không có bước nộp. Không thêm tự lưu nháp — rời trang khi chưa nộp thì hỏi lại (`beforeunload`).
- CCCD hai mặt: máy chủ đếm ≥ 2 giấy tờ tùy thân (không kiểm tra tên) để không phụ thuộc chuỗi tiêu đề; giao diện nhận mặt theo tên cố định. Quy tắc gỡ giấy tờ của hồ sơ đã phê duyệt giữ nguyên (còn ít nhất 1 giấy tờ tùy thân) để không chặn gia sư đã duyệt từ trước.
- Test lần 2: frontend 25/25 (`verification-document-slots` 10 + `verification-update-helpers` + `address-helpers`); JUnit `com.kizuna.features.verification.**` + `TutorPost*` 163 test, 0 lỗi. Kiểm tra giao diện bằng trang thử ngoài repo (giả lập API): một ô địa chỉ hoạt động hai bước, mục CCCD hai mặt, ô chọn loại giấy tờ không bắt buộc, không còn nút lưu và khung còn thiếu.
- Sửa lỗi ô địa chỉ (2026-11-30): chọn tỉnh làm bảng đóng — danh sách vẽ lại khi chọn nên mục vừa bấm bị gỡ khỏi trang, trình nghe `bấm ra ngoài` ở document tưởng bấm ngoài ô; thêm `stopPropagation` ở danh sách và nút quay lại. Bỏ dòng `Bước 1 / Bước 2`; nút quay lại chỉ hiện tên tỉnh. Đã thử bấm chuột giả lập: chọn Hà Nội → bảng giữ mở, hiện ngay phường.
