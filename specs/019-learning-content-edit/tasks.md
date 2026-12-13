# Tasks: FE-19 — Sửa / xóa mục trong kho học liệu

**Input**: [spec.md](spec.md), [plan.md](plan.md), [contracts/content-edit-api.md](contracts/content-edit-api.md)

## Phase 1: Hợp đồng, dữ liệu

- [x] T001 Kanji trong danh sách trả thêm `id`, `hasStrokeData` (`ContentImportHistoryRepository`)
- [x] T002 Mở `ContentWorkbookReader.validate` / `clean` cho dịch vụ dùng chung
- [x] T003 `UpdateContentItemRequest` (`dto/`)

## Phase 2: Backend (US1, US2, US3)

- [x] T004 Repository: khóa dòng đọc mục, cập nhật, xóa, kiểm tra trùng từ vựng / mã ngữ pháp, mục theo lần nhập, ghi nhật ký
- [x] T005 [US1] `LearningContentService.updateItem` + cài đặt (FR-001, 002, 003, 007, 008)
- [x] T006 [US2] `deleteItem` (FR-003, 004, 007)
- [x] T007 [US3] `historyItems` (FR-006)
- [x] T008 Controller: `PUT /{type}/items/{id}`, `DELETE /{type}/items/{id}`, `GET /history/{id}/items`
- [x] T009 Test `LearningContentEditTest` (sửa hợp lệ, thiếu bắt buộc, trùng, Kanji đổi chữ / số nét, xóa Kanji có nét viết, không tìm thấy, mục theo lần nhập)

## Phase 3: Frontend

- [x] T010 `api.js`: `updateItem`, `deleteItem`, `getHistoryItems`
- [x] T011 Helper: `EDIT_FIELDS`, `validateEditForm`, `canDeleteItem`, `itemLabel` + test
- [x] T012 [US1, US2] Tab Danh sách: cột "Thao tác" (Sửa / Xóa), hộp thoại sửa, xác nhận xóa
- [x] T013 [US3] Chi tiết lần nhập: bảng mục còn trong kho (phân trang, skeleton, rỗng, lỗi) với Sửa / Xóa

## Phase 4: Hoàn tất

- [ ] T014 Chạy test backend liên quan + `node --test` (đã xanh: learning_content 46/46, frontend 314/314); **còn**: người phụ trách mở trang kiểm tra chữ, viết hoa, rỗng, lỗi và thử sửa / xóa thật
- [x] T015 Ghi chú FE-13 (`contracts/content-import-api.md`) trỏ sang FE-19 cho trường mới của Kanji
