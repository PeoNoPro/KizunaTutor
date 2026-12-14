# Feature Specification: FE-19 — Sửa / xóa mục trong kho học liệu (mở rộng FE-13)

**Feature Branch**: `han` (thư mục đặc tả `specs/019-learning-content-edit`)

**Created**: 2026-12-12

**Status**: Draft — đã quyết định với người phụ trách (phiên 2026-12-12)

**Input**: Yêu cầu người phụ trách (Hân), 2026-12-12: "phần kho nhập liệu khi bấm vào lịch sử để xem các mục như từ vựng, kanji, ngữ pháp thì cho phép academic xoá hoặc sửa các từ vừa thêm và trong phần danh sách cũng vậy cho thêm sửa xoá nữa".

**Nguồn nghiệp vụ**: SRS không có UC cho kho học liệu; FE-13 (`specs/013-academic-content-import`) là phần bổ sung ngoài SRS và ghi "sửa hoặc xóa từng mục học liệu" ở **Ngoài phạm vi**. Feature này đưa hai thao tác đó vào phạm vi theo yêu cầu người phụ trách; nhóm cần bổ sung 2 UC vào SRS (xem "Phạm vi").

## Phạm vi

**Trong phạm vi** (UC đề xuất bổ sung vào SRS, số do nhóm cấp):

| UC đề xuất | Tên | Tác nhân |
| --- | --- | --- |
| UC-D | Sửa mục học liệu (Update Learning Content Item) | Cán bộ học vụ |
| UC-E | Xóa mục học liệu (Delete Learning Content Item) | Cán bộ học vụ |

Hai thao tác có ở **hai nơi**: tab "Danh sách" của trang Kho học liệu, và hộp thoại chi tiết một lần nhập ở tab "Lịch sử nhập" (các mục do lần nhập đó thêm và hiện còn trong kho).

**Ngoài phạm vi**: thêm mục lẻ bằng biểu mẫu (vẫn thêm qua Excel); sửa / xóa hàng loạt; hoàn tác (khôi phục mục đã xóa); đổi chữ Kanji của một mục; sửa dữ liệu nét viết KanjiVG; sửa mã phân hệ "Hỗ trợ học tập" (FE-08) — học viên đọc thẳng bảng nên thấy dữ liệu mới ngay.

## Clarifications

### Session 2026-12-12 (người phụ trách không muốn hỏi lại — quyết định theo nguyên tắc giữ chức năng hiện có)

- Q: Xóa Kanji có dữ liệu nét viết KanjiVG (6.611/6.614 chữ hiện có) thì sao? → A (người phụ trách, 2026-12-12, đổi từ quyết định ban đầu "không cho xóa"): **Cho xóa, kèm cảnh báo riêng** trong hộp xác nhận: chữ có dữ liệu nét viết dùng cho luyện viết, minigame; xóa là mất dữ liệu nét viết, chỉ khôi phục được từ bản sao lưu. Nhật ký xóa ghi `hadStrokeData`. Lệch constitution II.5 — ghi ở plan.md (Complexity Tracking).
- Q: Có đổi được chữ Kanji không? → A: Không. Chữ là khóa nhận diện và gắn với dữ liệu nét viết; muốn đổi thì xóa chữ (nếu được) rồi nhập chữ đúng.
- Q: Số nét của Kanji có nét viết? → A: Không đổi được (phải khớp dữ liệu nét viết). Kanji không có nét viết thì sửa được (1–84).
- Q: Từ vựng / ngữ pháp có đổi được khóa (từ + cách đọc, mã ngữ pháp)? → A: Có, nhưng không được trùng mục khác (cùng quy tắc trùng của FE-13).
- Q: Lịch sử nhập lấy "các mục vừa thêm" thế nào? → A: Các mục có thời điểm thêm trùng đúng thời điểm của lần nhập (cùng một giao dịch). Mục đã sửa vẫn thuộc lần nhập đó; mục đã xóa không còn hiện. Danh sách tên mục ghi lúc nhập (`addedItems`) giữ nguyên làm bằng chứng.
- Q: Hai cán bộ sửa cùng một mục cùng lúc? → A: Lần lưu sau ghi đè lần trước (khóa dòng khi lưu, không chặn theo phiên bản); mỗi lần sửa / xóa ghi nhật ký kèm giá trị trước và sau.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Sửa một mục học liệu (Priority: P1)

Cán bộ học vụ thấy một mục sai (nghĩa, cách đọc, cấp độ JLPT…), bấm "Sửa" trên dòng đó ở tab Danh sách hoặc trong chi tiết lần nhập, sửa trong biểu mẫu và bấm "Lưu thay đổi".

**Why this priority**: Dữ liệu nhập từ Excel có thể sai; trước đây không có cách sửa ngoài sửa thẳng DB.

**Independent Test**: Sửa nghĩa một từ vựng vừa nhập, tìm lại từ đó trong Danh sách thấy nghĩa mới; trang tra từ của học viên cũng thấy nghĩa mới.

**Acceptance Scenarios**:

1. **Given** đang xem Danh sách, **When** bấm "Sửa" ở một dòng, **Then** hộp thoại hiện biểu mẫu điền sẵn giá trị hiện tại; ô bắt buộc có dấu *; Kanji hiện chữ ở dạng chỉ đọc.
2. **Given** biểu mẫu hợp lệ, **When** bấm "Lưu thay đổi", **Then** hệ thống lưu, báo "Đã lưu thay đổi." và dòng trong bảng hiện giá trị mới.
3. **Given** để trống ô bắt buộc, quá độ dài, JLPT ngoài N1–N5 hoặc số nét ngoài 1–84, **When** lưu, **Then** báo lỗi tiếng Việt cạnh ô (giao diện) hoặc thông báo lỗi (máy chủ), không lưu.
4. **Given** đổi từ vựng thành (từ, cách đọc) đã có, hoặc mã ngữ pháp đã có, **When** lưu, **Then** báo "… đã có trong kho học liệu.", không lưu.
5. **Given** Kanji có dữ liệu nét viết, **When** đổi số nét, **Then** báo không đổi được số nét, không lưu.
6. **Given** mục đã bị người khác xóa, **When** lưu, **Then** báo "Không tìm thấy mục học liệu này. Có thể mục đã bị xóa." và tải lại danh sách.

---

### User Story 2 - Xóa một mục học liệu (Priority: P1)

Cán bộ học vụ bấm "Xóa" trên một dòng, xác nhận, mục biến mất khỏi kho.

**Independent Test**: Nhập một tệp có 1 từ thử, xóa từ đó, số mục của loại giảm 1 và tìm không thấy nữa.

**Acceptance Scenarios**:

1. **Given** một mục, **When** bấm "Xóa", **Then** hệ thống hỏi xác nhận, nêu rõ mục sẽ bị xóa và học viên không tra được nữa.
2. **Given** đã xác nhận, **When** xóa xong, **Then** báo "Đã xóa … khỏi kho học liệu.", bảng và số mục của loại cập nhật.
3. **Given** Kanji có dữ liệu nét viết, **When** bấm "Xóa", **Then** hộp xác nhận có thêm cảnh báo mất dữ liệu nét viết (chỉ khôi phục từ bản sao lưu); đồng ý thì xóa như mục khác.
4. **Given** mục đã bị xóa trước đó, **When** xóa, **Then** báo không tìm thấy, tải lại danh sách.

---

### User Story 3 - Sửa / xóa ngay trong chi tiết lần nhập (Priority: P2)

Ở tab Lịch sử nhập, cán bộ học vụ mở "Xem chi tiết" một lần nhập; ngoài số liệu và danh sách tên đã ghi, hộp thoại có bảng "Các mục của lần nhập này còn trong kho" (phân trang) với nút Sửa / Xóa như tab Danh sách.

**Acceptance Scenarios**:

1. **Given** lần nhập đã thêm N mục, **When** mở chi tiết, **Then** bảng hiện các mục đó (đã sửa vẫn hiện, đã xóa không hiện) và dòng "Còn X / N mục trong kho".
2. **Given** sửa hoặc xóa một mục trong bảng này, **When** xong, **Then** bảng của lần nhập tải lại, tab Danh sách cũng thấy thay đổi.
3. **Given** mọi mục của lần nhập đã bị xóa (hoặc lần nhập không thêm mục nào), **When** mở chi tiết, **Then** hiện trạng thái rỗng thân thiện.

### Edge Cases

- Lần nhập Kanji chỉ điền ô trống của chữ đã có: các chữ đó không được tính là "mục vừa thêm".
- Người dùng không phải cán bộ học vụ gọi API: `403`.
- Mã mục sai định dạng (không phải số / UUID): báo không tìm thấy.
- Gửi trường không thuộc loại học liệu: bị bỏ qua; gửi chữ Kanji khác chữ hiện tại: báo không đổi được chữ.
- Sửa không thay đổi gì: vẫn lưu và báo thành công (không lỗi).

## Requirements *(mandatory)*

- **FR-001**: Hệ thống MUST cho cán bộ học vụ sửa các trường của một mục theo đúng danh sách cột của loại đó trong FE-13 (trừ chữ Kanji), dùng chung quy tắc kiểm tra với lúc nhập Excel (bắt buộc, độ dài, JLPT N1–N5, số nét 1–84, cách đọc trống thì lấy bằng từ).
- **FR-002**: Hệ thống MUST chặn trùng khi sửa: từ vựng theo (từ, cách đọc), ngữ pháp theo mã định danh (không phân biệt hoa thường), loại trừ chính mục đang sửa.
- **FR-003**: Hệ thống MUST không cho đổi chữ Kanji và không cho đổi số nét của Kanji có dữ liệu nét viết; xóa Kanji có dữ liệu nét viết MUST có cảnh báo riêng trước khi xác nhận và được đánh dấu trong nhật ký.
- **FR-004**: Hệ thống MUST cho xóa mọi mục sau khi người dùng xác nhận. Lịch sử minigame giữ nguyên (chỉ bỏ liên kết tới chữ đã xóa).
- **FR-005**: Danh sách học liệu MUST trả thêm mã mục cho Kanji và cờ "có dữ liệu nét viết" để giao diện cảnh báo khi xóa và khóa ô số nét.
- **FR-006**: Hệ thống MUST cung cấp danh sách có phân trang các mục do một lần nhập thêm vào và còn trong kho.
- **FR-007**: Mỗi lần sửa / xóa MUST ghi nhật ký (người làm, thời điểm, loại, mục, giá trị trước / sau) vào nhật ký hệ thống dùng chung.
- **FR-008**: Sửa và nhập Excel cùng loại MUST không chạy chồng (dùng chung khóa của FE-13) để không tạo trùng.
- **FR-009**: Mọi thông báo MUST bằng tiếng Việt, không lộ mã kỹ thuật; bảng có khung chờ tải, trạng thái rỗng và lỗi kèm "Thử lại".

### Key Entities

- **Mục học liệu**: một dòng của `kanji_dictionary` / `vocabularies` / `grammars` (đã có, không đổi cấu trúc).
- **Lần nhập**: một dòng `system_audit_logs` loại `LEARNING_CONTENT_IMPORT` (FE-13).
- **Nhật ký sửa / xóa**: dòng `system_audit_logs` loại `LEARNING_CONTENT_UPDATE` / `LEARNING_CONTENT_DELETE`.

## Success Criteria *(mandatory)*

- **SC-001**: Cán bộ học vụ sửa xong một mục trong dưới 30 giây, không cần công cụ DB.
- **SC-002**: 100% lần sửa / xóa có nhật ký kèm giá trị trước / sau.
- **SC-003**: 100% lần xóa Kanji có dữ liệu nét viết đi qua hộp xác nhận có cảnh báo và có nhật ký đánh dấu `hadStrokeData`.
- **SC-004**: Không tạo được hai từ vựng cùng (từ, cách đọc) hoặc hai ngữ pháp cùng mã qua chức năng sửa.

## Assumptions

- Học viên (FE-08, Hoàng) đọc thẳng các bảng học liệu, nên thay đổi có hiệu lực ngay, không cần sửa mã FE-08.
- Thời điểm thêm (`created_at`) của mục mới trùng đúng thời điểm ghi lịch sử của lần nhập vì cùng một giao dịch (đã đối chiếu dữ liệu thật: 4/4 lần nhập khớp đủ số mục).
- Không thêm bảng, cột hay migration.
