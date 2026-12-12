---
description: "Danh sách công việc FE-13 — Luyện đề JLPT (lập theo hiện trạng mã, 2026-11-22)"
---

# Tasks: FE-13 — Luyện đề JLPT

**Input**: [plan.md](plan.md), [spec.md](spec.md), [data-model.md](data-model.md), [contracts/practice-api.md](contracts/practice-api.md), [quickstart.md](quickstart.md).

**Ghi chú quy trình**: Mã được viết trước đặc tả (như FE-13 Kho học liệu). Dấu `[X]` dưới đây nghĩa là **mã tương ứng đã có trong repo** (đã đối chiếu tên file/lớp), **chưa** nghĩa là đã nghiệm thu. Việc nghiệm thu nằm ở Phase 6 và để mở.

`BE` = `backend/src/main/java/com/kizuna`, `PR` = `BE/features/practice`, `FE` = `frontend`.

## Phase 1: Dữ liệu & cấu hình

- [X] T001 Bảng `practice_*` và ràng buộc: `database/seeds/fe13_jlpt_practice.sql`
- [X] T002 Bỏ chế độ trộn (`mode='EXAM'`, NOT VALID): `database/migrations/032_practice_exam_mode_only.sql`
- [X] T003 Phân quyền `/api/academic/practice/**` → học vụ, `/api/learner/practice/**` → học viên: `BE/core/security/SecurityConfig.java`
- [X] T004 Đưa `/api/learner/practice/**` vào cổng mở khóa công cụ học: `LearningToolAccessWebConfig.java`
- [X] T005 Lưu trữ file qua `PracticeFileStorage` (`LocalPracticeFileStorage`, `R2PracticeFileStorage`), cấu hình `app.practice.*`

## Phase 2: Backend — Ngân hàng đề (US1, US2)

- [X] T006 Đọc/tạo Excel mẫu, gom lỗi theo dòng: `PR/service/PracticeExcel.java`
- [X] T007 Tạo/nhập lại đề, ảnh, dọn file khi hủy giao dịch: `PracticeAdminService`
- [X] T008 Sửa thông tin đề (version) và từng câu; chặn đổi đáp án khi đã có người làm
- [X] T009 Tải file nghe theo luồng, kiểm chữ ký tệp: `PracticeFileTypes`
- [X] T010 Đăng / Ẩn / Xóa nháp theo quy tắc FR-005, FR-008
- [X] T011 Controller học vụ + xử lý lỗi tệp theo dòng: `PracticeAdminController`

## Phase 3: Backend — Luyện đề (US3, US4)

- [X] T012 Hộp chọn `options`, bắt đầu bài (bài mới / câu sai), hạn giờ: `PracticeLearnerService` *("câu sai" chỉ có ở backend; giao diện chưa dùng, xem spec US3.2)*
- [X] T013 Lưu đáp án/cờ, tự nộp khi quá hạn (+120 giây), chấm điểm, điểm từng phần
- [X] T014 Lịch sử phân trang; kiểm chủ bài (404)
- [X] T015 Nội dung câu hỏi, ẩn đáp án khi chưa nộp: `PracticeQuestionMapper`
- [X] T016 Phát media qua đường dẫn ký, 302 sang R2 khi có: `PracticeMediaController`, `PracticeMediaTokens`

## Phase 4: Frontend

- [X] T017 Trang học vụ: `FE/pages/academic-practice`, `academic-practice-detail`; mục "Ngân hàng đề" trong `academic-layout.js`; route trong `server.js`
- [X] T018 Trang học viên: `FE/pages/practice`, `practice-attempt`, `practice-history`; mục "Luyện đề" trong `learner-layout.js`
- [X] T019 Giao diện làm bài `FE/pages/practice-attempt/practice-attempt.js` (đã đối chiếu code 2026-11-22): đồng hồ riêng từng phần (`buildPhases`/`finishPhase`, khóa phần cũ khi nộp hoặc hết giờ), N1/N2 gộp phần có 0 phút vào phần trước, bật/tắt furigana, thanh âm thanh phần Nghe, bảng số câu, cờ đánh dấu. **Hạn chế**: trạng thái phần (phase, mốc bắt đầu) lưu phía trình duyệt (`read()/write()`), máy chủ chỉ giữ một hạn giờ tổng; học viên xóa dữ liệu trình duyệt thì mất khóa phần (chấp nhận được với luyện tập, không dùng thi chính thức).

## Phase 5: Test tự động

- [X] T020 `PracticeExcelTest`, `PracticeSampleFilesTest` (mẫu N5/N4 T7-2024 hợp lệ)
- [X] T021 `PracticeReviewFixesTest`: quá hạn vẫn giữ kết quả chấm, media link sau khởi động lại, chữ ký tệp, chặn sửa đáp án
- [X] T022 `R2PracticeFileStorageTest`
- [ ] T023 [P] Test tích hợp API học viên: bắt đầu → trả lời → nộp → điểm từng phần; "làm lại câu sai" chỉ lấy lần gần nhất; truy cập chéo bài → 404; chưa nộp không lộ đáp án (SC-003, SC-005)
- [ ] T024 [P] Test tích hợp API học vụ: vòng đời Nháp/Đăng/Ẩn/Xóa; đăng thiếu file nghe; xung đột `version`; đề đã có người làm bị khóa sửa

## Phase 6: Nghiệm thu & tài liệu

- [ ] T025 Chạy `quickstart.md` mục 1–3 trên DB kiểm thử; ghi kết quả vào `validation.md` (chưa tạo — chưa chạy thì ghi "chưa chạy", không tự đánh đạt)
- [ ] T026 Chép tiếp đề N3, N2, N1 sang Excel khi có file (kế hoạch `plan.md` mục 4) và ghi nguồn đề trong báo cáo đồ án
- [ ] T027 Bổ sung UC-P1..P3 vào SRS (bảng UC, sơ đồ, đặc tả) khi nhóm ghép tài liệu
- [ ] T028 Đồng bộ `plan.md` (trạng thái "đang triển khai" → "đã triển khai, chờ nghiệm thu") và `docs/danh-sach-module.md` mục 32 sau khi T025 xong
- [X] T029 Quyết định (người phụ trách, 2026-11-22): học viên chưa được gia sư thêm vào lớp **bị khóa** Luyện đề, đúng như các công cụ học tập khác. Giữ nguyên cấu hình hiện tại.
- [ ] T030 Quyết định với nhóm: thêm lựa chọn "Làm lại câu sai" vào hộp chọn của `practice.js` (backend đã sẵn sàng) hay bỏ hẳn tính năng này khỏi tài liệu và API.
