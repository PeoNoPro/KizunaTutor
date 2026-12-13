# API Contract: FE-19 — Sửa / xóa mục trong kho học liệu

Mở rộng hợp đồng FE-13 (`specs/013-academic-content-import/contracts/content-import-api.md`): cùng tiền tố `/api/academic/content-imports`, chỉ `ROLE_ACADEMIC_OFFICER`, phản hồi bọc `ApiResponse`, `{type}` ∈ `kanji` | `vocabulary` | `grammar` (sai → `400` "Loại học liệu không hợp lệ.").

`{id}`: `id` của mục trong danh sách — UUID với Kanji, số với từ vựng / ngữ pháp. Sai định dạng hoặc không tồn tại → `404` "Không tìm thấy mục học liệu này. Có thể mục đã bị xóa.".

## Thay đổi ở FE-13 §2 `GET /{type}/items`

Thêm 2 trường cho Kanji (bổ sung, không đổi trường cũ): `id` (UUID) và `hasStrokeData` (boolean — có dữ liệu nét viết KanjiVG).

## Thay đổi ở FE-13 §4, §5 (lịch sử nhập)

`ImportHistoryResponse` thêm `remaining` (số): số mục do lần nhập thêm và **hiện còn trong kho**; các số khác vẫn là số liệu lúc nhập. Giao diện: ô "Đã thêm mới" của chi tiết lần nhập và dòng tóm tắt ở bảng lịch sử dùng `remaining` ("Thêm 5 mục mới (đã xóa 2, còn 3)"); khi có bảng mục còn trong kho thì không hiện danh sách tên ghi lúc nhập (`addedItems` vẫn trả về).

## 1. `PUT /{type}/items/{id}`

Body: `{ "fields": { "<tên trường>": "<giá trị>" | null } }` — tên trường như `Item` của FE-13 §2 (trừ `id`, `createdAt`, `hasStrokeData`). Trường thiếu hoặc rỗng = để trống. Trường không thuộc loại bị bỏ qua. Kanji: `character` nếu gửi phải trùng chữ hiện tại.

`data`: `Item` sau khi lưu (cùng dạng một phần tử của §2). `message`: "Đã lưu thay đổi.".

Lỗi:

| Mã | Khi nào | Thông điệp |
| --- | --- | --- |
| 400 | Thiếu trường bắt buộc | "Thiếu <tên cột>." |
| 400 | Quá độ dài, JLPT sai, số nét sai | như kiểm tra khi nhập Excel (FE-13) |
| 400 | Kanji gửi chữ khác | "Không đổi được chữ Kanji. Hãy xóa và nhập lại chữ đúng." |
| 400 | Kanji không có số nét | "Thiếu Số nét." |
| 400 | Kanji có nét viết mà đổi số nét | "Chữ này có dữ liệu nét viết nên không đổi được số nét." |
| 409 | Trùng từ vựng | "Từ <từ> (<cách đọc>) đã có trong kho học liệu." |
| 409 | Trùng mã ngữ pháp | "Mã ngữ pháp <mã> đã có trong kho học liệu." |
| 404 | Không tìm thấy | (như trên) |

## 2. `DELETE /{type}/items/{id}`

`data`: `null`. `message`: "Đã xóa <mục> khỏi kho học liệu." (`<mục>`: chữ Kanji; "từ (cách đọc)"; "mã · mẫu").

Lỗi: `404` không tìm thấy. Kanji có dữ liệu nét viết **xóa được** (2026-12-12); giao diện cảnh báo trước, nhật ký `details.hadStrokeData = true`.

## 3. `GET /history/{id}/items`

Query: `page` (từ 0), `size` (10 | 20 | 50, khác → 10).

`data`: `Page<Item>` (dạng `PageResponse`) — các mục do lần nhập `{id}` thêm và **còn trong kho**, theo thứ tự cấp độ như §2 `sort=LEVEL`. `{id}` không phải lần nhập → `404` "Không tìm thấy nội dung bạn yêu cầu.".
