# Research: FE-19 — Sửa / xóa mục trong kho học liệu

## R-1. Lấy "các mục vừa thêm" của một lần nhập

- **Decision**: mục của lần nhập = các dòng của bảng tương ứng có `created_at` **bằng đúng** `system_audit_logs.created_at` của lần nhập (`action_type = 'LEARNING_CONTENT_IMPORT'`).
- **Rationale**: FE-13 thêm mục và ghi lịch sử trong cùng một giao dịch; cả hai cột lấy mặc định `now()` (thời điểm bắt đầu giao dịch) nên trùng tới micro giây. Đối chiếu dữ liệu thật ngày 2026-12-12: 4/4 lần nhập khớp đủ (5/5, 5/5, 20/20, 1/1). Áp dụng được cho cả các lần nhập cũ, không cần migration.
- **Alternatives**: (a) đọc lại `details.addedItems` (chuỗi hiển thị) rồi đoán khóa — dễ sai với từ có dấu ngoặc, giới hạn 2.000 mục; (b) lưu thêm danh sách id vào lịch sử — chỉ đúng cho lần nhập mới, các lần cũ vẫn phải đoán.

## R-2. Kanji có dữ liệu nét viết

- **Decision**: "có nét viết" = `svg_data IS NOT NULL OR stroke_order_svg_url IS NOT NULL`. Không cho đổi số nét; vẫn sửa được Hán Việt, âm đọc, nghĩa, JLPT. **Xóa được** kèm cảnh báo riêng (người phụ trách chốt 2026-12-12, ban đầu đề xuất khóa).
- **Rationale**: 6.611/6.617 chữ có nét viết từ KanjiVG (constitution II.5: dữ liệu Kanji chỉ từ KanjiVG qua seeder). Xóa là mất dữ liệu luyện viết, không khôi phục được qua giao diện.

## R-3. Tham chiếu tới mục học liệu

- **Decision**: cho xóa thẳng (DELETE). Chỉ `minigame_sessions.failed_kanji_id` và `minigame_mistake_logs.kanji_id` tham chiếu `kanji_dictionary` với `ON DELETE SET NULL`, và hai bảng đó còn giữ chữ dạng văn bản. `vocabularies`, `grammars` không bị bảng nào tham chiếu (kiểm tra `information_schema` ngày 2026-12-12).

## R-4. Chặn trùng khi sửa

- **Decision**: dùng đúng khóa của FE-13 (`ContentType.keyOf`): từ vựng (từ, cách đọc) phân biệt hoa thường như lúc nhập; ngữ pháp theo mã không phân biệt hoa thường. Kiểm tra trong DB loại trừ chính mục đang sửa, sau khi lấy khóa giao dịch `content-import:<TYPE>` của FE-13 để không chạy chồng với lượt nhập.
- **Note**: `vocabularies` không có unique index cho (word, reading) nên phải chặn ở tầng ứng dụng như FE-13.

## R-5. Hai người sửa cùng lúc

- **Decision**: khóa dòng (`SELECT … FOR UPDATE`) khi lưu; lần sau ghi đè lần trước. Không thêm cột phiên bản (ràng buộc không đổi schema). Nhật ký trước / sau đủ để truy lại.

## R-6. Nhật ký

- **Decision**: ghi vào `system_audit_logs` (bảng nhật ký dùng chung sau migration 048): `action_type` = `LEARNING_CONTENT_UPDATE` | `LEARNING_CONTENT_DELETE`, `target_entity` = tên bảng, `target_id` = `kanji_id` (Kanji) hoặc trống (từ vựng, ngữ pháp có khóa số), `details` = `{type, id, item, before, after}`.
