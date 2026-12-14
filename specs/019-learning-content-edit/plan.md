# Implementation Plan: FE-19 — Sửa / xóa mục trong kho học liệu

**Branch**: `han` | **Date**: 2026-12-12 | **Spec**: [spec.md](spec.md)

## Summary

Thêm sửa / xóa từng mục Kanji, từ vựng, ngữ pháp cho cán bộ học vụ, ở tab Danh sách và trong chi tiết lần nhập của trang Kho học liệu (FE-13). Backend thêm 3 endpoint vào `ContentImportController` của FE-13; không đổi schema.

## Technical Context

- Backend: Java 17, Spring Boot 3.3, `JdbcTemplate` như FE-13 (bảng học liệu không có entity JPA trong feature `learning_content`).
- Frontend: HTML + Tailwind CDN + JS module thuần; trang `frontend/pages/academic-content-import/`, helper `frontend/js/content-import-helpers.js`.
- DB: Supabase PostgreSQL, không migration.
- Test: JUnit 5 + Mockito (service), `node --test` (helper giao diện).

## Constitution Check

| Nguyên tắc | Đáp ứng |
| --- | --- |
| I. Tiếng Việt, không lộ mã | Thông điệp tiếng Việt theo hợp đồng; nhãn trường lấy từ tiêu đề cột FE-13 |
| II. Dữ liệu thật, trạng thái rỗng, skeleton | Bảng mục của lần nhập có skeleton, rỗng, lỗi + "Thử lại"; không dữ liệu giả |
| II.5 Kanji chỉ từ KanjiVG | Không cho xóa / đổi số nét Kanji có nét viết |
| III. Feature độc lập | Chỉ sửa `features/learning_content` (của Hân); không gọi repository feature khác, không sửa `core/`, không sửa FE-08 |
| IV. Giao diện | Dùng lại hộp thoại, nút, bảng sẵn có của trang |
| V. Test, Git | Test service + helper; không commit / push |

## Project Structure

```text
backend/src/main/java/com/kizuna/features/learning_content/
├── controller/ContentImportController.java        # + PUT/DELETE /{type}/items/{id}, GET /history/{id}/items
├── dto/UpdateContentItemRequest.java              # mới: { fields }
├── repository/ContentImportHistoryRepository.java # + truy vấn mục theo id / theo lần nhập, nhật ký sửa / xóa; Kanji thêm id, hasStrokeData
├── repository/LearningContentRepository.java      # + khóa dòng, cập nhật, xóa, kiểm tra trùng
├── service/ContentWorkbookReader.java             # validate/clean mở public để dùng chung
├── service/LearningContentService.java            # + updateItem, deleteItem, historyItems
└── service/impl/LearningContentServiceImpl.java
backend/src/test/java/com/kizuna/features/learning_content/service/LearningContentEditTest.java
frontend/js/api.js                                  # + updateItem, deleteItem, getHistoryItems
frontend/js/content-import-helpers.js               # + EDIT_FIELDS, validateEditForm, canDeleteItem, itemLabel
frontend/pages/academic-content-import/{index.html, academic-content-import.js}
frontend/tests/content-import-helpers.test.mjs
```

## Complexity Tracking

| Điểm lệch | Lý do | Cách đơn giản hơn bị loại vì |
| --- | --- | --- |
| FE-13 ghi sửa / xóa là "Ngoài phạm vi" | Người phụ trách yêu cầu 2026-12-12 | — (yêu cầu mới, ghi thành FE-19 thay vì sửa spec FE-13) |
| Không có kiểm tra phiên bản khi hai người cùng sửa | Không đổi schema; ghi nhật ký trước / sau | Thêm cột version cần migration và đổi bảng FE-08 đang dùng |
| **Cho xóa Kanji có dữ liệu nét viết KanjiVG** (lệch constitution II.5 — cần nhóm trưởng xác nhận) | Người phụ trách chốt 2026-12-12 sau khi được giải thích rủi ro | Khóa xóa (bản đầu) — người phụ trách không chọn; bù lại bằng cảnh báo riêng + nhật ký `hadStrokeData`, khôi phục từ bản sao lưu |

## Ghi chú triển khai

- Sửa và nhập cùng loại dùng chung khóa `pg_advisory_xact_lock(hashtext('content-import:<TYPE>'))` của FE-13.
- Mục của lần nhập lấy theo `created_at` trùng lịch sử (research R-1).
