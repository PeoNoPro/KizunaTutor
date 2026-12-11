# Data Model: FE-19 — Sửa / xóa mục trong kho học liệu

Không thêm bảng, cột, migration. Dùng lại bảng của FE-13.

## Bảng học liệu (đã có)

| Loại | Bảng | Khóa chính | Khóa nhận diện (chặn trùng) | Trường sửa được |
| --- | --- | --- | --- | --- |
| Kanji | `kanji_dictionary` | `kanji_id` (UUID) | `kanji_character` (unique) — **không sửa** | `han_viet`, `onyomi`, `kunyomi`, `meaning` (bắt buộc), `jlpt_level`, `stroke_count` (chỉ khi không có nét viết) |
| Từ vựng | `vocabularies` | `id` (bigint) | (`word`, `reading`) — kiểm tra ở ứng dụng | `word` (bắt buộc), `reading` (trống = bằng từ), `romaji`, `han_viet`, `part_of_speech`, `meaning` (bắt buộc), `example_sentence`, `example_furigana`, `example_meaning`, `jmdict_id`, `jlpt_level` |
| Ngữ pháp | `grammars` | `id` (bigint) | `grammar_code` (unique; chặn trùng không phân biệt hoa thường) | `grammar_code` (bắt buộc), `pattern` (bắt buộc), `romaji`, `meaning` (bắt buộc), `formation`, `notes`, `example_sentence`, `example_furigana`, `example_meaning`, `extended_examples`, `tags`, `jlpt_level` |

Mỗi lần sửa đặt `updated_at = now()`; `created_at` giữ nguyên (để mục vẫn thuộc lần nhập cũ).

**Kanji có nét viết**: `svg_data IS NOT NULL OR stroke_order_svg_url IS NOT NULL` → không đổi số nét; xóa được kèm cảnh báo, nhật ký có `hadStrokeData: true`.

## Lần nhập (đã có, FE-13)

`system_audit_logs` với `action_type = 'LEARNING_CONTENT_IMPORT'`. Mục của lần nhập: `<bảng>.created_at = log.created_at` (xem research R-1).

## Nhật ký sửa / xóa (mới, cùng bảng `system_audit_logs`)

| Cột | Giá trị |
| --- | --- |
| `actor_user_id` | cán bộ học vụ |
| `action_type` | `LEARNING_CONTENT_UPDATE` \| `LEARNING_CONTENT_DELETE` |
| `target_entity` | `kanji_dictionary` \| `vocabularies` \| `grammars` |
| `target_id` | `kanji_id` với Kanji; trống với từ vựng, ngữ pháp |
| `details` | `{ "type": "VOCABULARY", "id": "123", "item": "会う (あう)", "before": {…}, "after": {…} }` (xóa: không có `after`) |

## Tham chiếu bị ảnh hưởng khi xóa

- `minigame_sessions.failed_kanji_id`, `minigame_mistake_logs.kanji_id` → `ON DELETE SET NULL` (còn cột chữ dạng văn bản).
