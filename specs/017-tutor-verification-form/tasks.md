---
description: "Danh sách công việc triển khai FE-17 — Biểu mẫu xác minh gia sư"
---

# Tasks: FE-17 — Biểu mẫu xác minh gia sư

**Input**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md), [data-model.md](data-model.md), [contracts/tutor-verification-form-api.md](contracts/tutor-verification-form-api.md), [quickstart.md](quickstart.md).

**Tests**: Có. `node --test` cho helper mới; JUnit xác minh hiện có.

Viết tắt: `FE` = `frontend`, `TV` = `frontend/pages/tutor-verification`, `VER` = `backend/src/main/java/com/kizuna/features/verification`.

## Phase 1: Setup

- [x] T001 Tạo thư mục đặc tả `specs/017-tutor-verification-form`

## Phase 2: Foundational

- [x] T002 [P] `FE/js/verification-document-slots.js`: `DOCUMENT_SLOTS`, `documentsForSlot`, `slotSatisfied`, `nextDocumentTitle`, `slotForMissingLabel`, `REQUIRED_PROFILE_FIELDS`, `shortProvinceName`, `provinceOptions`, `wardOptions`, `addressFromChoice`, `choiceFromAddress`
- [x] T003 [P] `FE/tests/verification-document-slots.test.mjs`: test các hàm T002

## Phase 3: User Story 1 — Chọn địa chỉ (P1)

- [x] T004 [US1] `TV/index.html`: thay ô gõ địa chỉ bằng khung chọn tỉnh + phường (phường ẩn tới khi chọn tỉnh), chỗ nhắc địa chỉ cũ
- [x] T005 [US1] `TV/tutor-verification.js`: gắn `mountSearchableSelect`, nạp danh mục, điền từ địa chỉ đã lưu, khóa theo chế độ chỉ xem, ghép khi lưu, lỗi khi thiếu phường
- [x] T006 [US1] `VER/service/VerificationViewAssembler.java`, `VER/service/impl/TutorVerificationServiceImpl.java`: lời nhắn "Vui lòng chọn địa chỉ."

## Phase 4: User Story 2 — Dấu sao đỏ (P1)

- [x] T007 [US2] `TV/index.html`: dấu \* đỏ ở nhãn trường bắt buộc, ô cam kết, dòng chú thích

## Phase 5: User Story 3 — Mục giấy tờ cố định (P1)

- [x] T008 [US3] `TV/index.html`: bỏ biểu mẫu chọn loại / tên giấy tờ, thêm khung danh sách mục và ô chọn tệp ẩn
- [x] T009 [US3] `TV/tutor-verification.js`: dựng mục theo `DOCUMENT_SLOTS`, tải lên theo mục, bỏ ô đổi loại, "Tải lên ngay" mở đúng mục, giữ Xem / Thay tệp / Gỡ / đề nghị gỡ

## Phase 6: Polish

- [x] T010 Chạy `node --test` (helper mới + `verification-update-helpers` + `address-helpers`), JUnit xác minh; mở trang kiểm tra tay theo quickstart

## Phase 7: Điều chỉnh lần 2 (2026-11-30)

- [x] T011 [P] `FE/js/address-cascade-select.js`: ô địa chỉ một trường (tỉnh → phường trong cùng ô, nút đổi tỉnh, tìm không dấu, bàn phím)
- [x] T012 [P] `FE/js/verification-document-slots.js`: `REQUIRED_SLOTS` (CCCD mặt trước, mặt sau, chứng chỉ), `OPTIONAL_TYPES`, `otherIdentityDocuments`, `optionalDocuments`, `slotAcceptsUpload`, `slotDocumentTitle`, `optionalDocumentTitle`, `addressLabel`; cập nhật test
- [x] T013 `TV/index.html`: bỏ dòng mô tả, một ô địa chỉ, bỏ khung "Hồ sơ còn thiếu"
- [x] T014 `TV/tutor-verification.js`: bỏ nút lưu khi hồ sơ chưa nộp (giữ khi sửa hồ sơ đã phê duyệt), giữ dữ liệu đang nhập, hỏi lại khi rời trang; mục CCCD hai mặt; ô chọn loại giấy tờ không bắt buộc; báo thiếu khi nộp không qua khung
- [x] T015 `VER/service/VerificationViewAssembler.java`, `VerificationLabels.java`: ≥ 2 giấy tờ tùy thân khi nộp, nhãn còn thiếu mới; cập nhật `TutorVerificationServiceTest`, `TutorSubmissionConcurrencyIT`

## Phase 8: Điều chỉnh lần 3 (2026-11-30) — trang cán bộ học vụ

Yêu cầu người phụ trách: "Phần hồ sơ gia sư và duyệt bài đăng nếu như không có đơn duyệt thì sẽ hiển thị mục tất cả, còn nếu như có đơn duyệt thì để như hiện tại."

- [x] T016 `FE/pages/academic-tutor-verifications/academic-tutor-verifications.js`: khi mở trang, tải số đếm trước; không còn đơn "Chờ xét duyệt" (gồm yêu cầu cập nhật hồ sơ) thì chọn tab "Tất cả"; mở kèm `?status=` thì vẫn theo đường dẫn; lỗi tải số đếm thì giữ "Chờ xét duyệt"
- [x] T017 `FE/pages/academic-posts/academic-posts.js`: tương tự với "Chờ duyệt" của bài đăng
- [x] T018 `index.html` của hai trang: đưa tab "Tất cả" lên đầu; thứ tự Tất cả → Chờ duyệt → Cần bổ sung → Đã duyệt → Bị từ chối
- [x] T019 Danh sách hiện đơn mới nhất trước: `academic-tutor-verifications/index.html` mặc định "Mới nhất trước" (vẫn chọn được "Cũ nhất trước"); `TutorPostRepository.search` sắp `updatedAt DESC`
- [x] T020 `academic-tutor-verifications/index.html`: đổi tên lựa chọn sắp xếp "Mới nhất trước / Cũ nhất trước" → "Mới nhất / Cũ nhất"
- [x] T021 Bộ lọc trang Duyệt bài đăng (giống trang hồ sơ): `academic-posts/index.html` + `academic-posts.js` (trình độ JLPT, Mới nhất / Cũ nhất, khoảng "Ngày gửi", Xóa bộ lọc, kiểm tra khoảng ngày); `PostReviewController` nhận `jlptLevel`, `submittedFrom`, `submittedTo`, `sort`; `TutorPostService.list(...)` kiểm tra và truyền; `TutorPostRepository.search` lọc trình độ + khoảng `updatedAt`, thứ tự qua `Sort`; thêm 3 test trong `TutorPostServiceTest`

## Phase 9: Điều chỉnh lần 4 (2026-11-30) — Phương án A

- [x] T022 `VER/service/impl/TutorVerificationServiceImpl.updateApprovedProfile`: đã phê duyệt chỉ lưu giới thiệu + kinh nghiệm; cập nhật 3 test trong `TutorVerificationServiceTest`
- [x] T023 `FE/js/verification-update-helpers.js`: `APPROVED_EDITABLE_FIELDS = ['experienceYears', 'bio']` + test
- [x] T024 `FE/js/verification-document-slots.js`: `profileStepErrors`, `missingRequiredSlots`, `UPDATE_UPLOAD_CHOICES`, `uploadTarget` + test
- [x] T025 `TV/index.html`, `TV/tutor-verification.js`: viết lại theo phương án A — 3 bước, chế độ xem có ảnh thu nhỏ giấy tờ, sửa chuyên môn tại chỗ, yêu cầu cập nhật giấy tờ / JLPT
- [x] T026 Kiểm tra: `node --test` 29/29; JUnit verification + tutor_post 0 lỗi; chụp 8 trạng thái trên trang thử ngoài repo (giả lập API)
- [x] T027 `TV/index.html`: bỏ giới hạn `max-w-6xl` để trang dùng hết bề ngang như các trang gia sư khác (Tổng quan, Gói hội viên, Bài đăng)
- [x] T028 Đổi JLPT chuyển về khối Chuyên môn: `TV/index.html` bỏ ô "Trình độ JLPT cao nhất" và "Ghi chú" khỏi "Cập nhật giấy tờ"; ô JLPT trong form sửa Chuyên môn chọn được (khóa khi đang có yêu cầu chờ). `TV/tutor-verification.js`: lưu Chuyên môn = PUT kinh nghiệm / giới thiệu (nếu đổi) + `POST /profile-update` với JLPT mới (nếu đổi, ghi chú rỗng); yêu cầu cập nhật giấy tờ gửi JLPT hiện tại, ghi chú rỗng; Chuyên môn hiện "đang chờ duyệt lên Nx" khi có yêu cầu chờ. Không đổi API.
- [x] T029 Giữ tiến trình các bước: `resumeStep(data, today)` trong `verification-document-slots.js` (+ test) — vào lại trang mở bước 1 nếu thông tin chưa đủ, bước 2 nếu thiếu giấy tờ bắt buộc, bước 3 nếu đủ; `tutor-verification.js` chọn bước này một lần khi tải trang
- [x] T030 Dùng sẵn thông tin đã nhập ở Hồ sơ cá nhân (FE-02, cùng cột DB): `normalizeProfileAddress` đọc địa chỉ dạng "Tỉnh - Khu vực" của FE-02 (+ test); `VerificationViewAssembler.profile` lấy số điện thoại tài khoản khi hồ sơ gia sư chưa có số (+ test)
- [x] T031 Sửa giữ tiến trình: nhớ bước gia sư đang đứng trên trình duyệt (`localStorage`, theo tài khoản) và mở lại đúng bước đó, không vượt quá bước dữ liệu cho phép (`startStep(remembered, resumeStep)` + test); xóa bước đã nhớ khi nộp hồ sơ. Lỗi trước: thông tin bước 1 đã đủ (lưu trước / lấy từ Hồ sơ cá nhân) nên vào lại bị nhảy sang bước 2
- [x] T032 Kiểm tra trùng (FR-027): `VerificationTutorRepository.existsOtherTutorWithPhone`; `TutorVerificationServiceImpl.validatePhone` (định dạng + trùng `users.phone` qua `PhoneNumbers` + trùng `tutors.phone`) khi lưu bước 1 và khi nộp (+ 5 test trong `TutorVerificationServiceTest`). Frontend: `duplicateDocumentMessage` trong `verification-document-slots.js` (+ test); `tutor-verification.js` tính SHA-256 tệp bằng `crypto.subtle`, chặn tải lên / thay tệp trùng nội dung; nộp bị lỗi số điện thoại thì về bước 1
- [x] T033 Kiểm tra hợp lý (FR-028): `VerificationViewAssembler` thêm `isLettersOnlyName`, `isTooOld` (`MAX_AGE = 80`), `experienceError` và áp vào `check` khi nộp; `TutorVerificationServiceImpl.updateProfile` / `updateApprovedProfile` chặn khi lưu (+ 7 test). Frontend: `profileStepErrors` + `experienceError` trong `verification-document-slots.js` (+ test); `saveExpertise` kiểm tra số năm kinh nghiệm theo ngày sinh
