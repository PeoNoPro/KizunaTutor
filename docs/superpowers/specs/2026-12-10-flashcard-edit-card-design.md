# Thiết kế: Chỉnh sửa thẻ học trong modal Chỉnh sửa bộ thẻ Flashcards

**Ngày:** 2026-12-10  
**Quy mô:** Thay đổi nhỏ (Small change)

## Mục tiêu & Lý do
- Cho phép học viên chỉnh sửa nội dung (`Mặt trước` / `Mặt sau`) của các thẻ đã có sẵn trong phần **"Danh sách thẻ học hiện có:"** tại `/flashcards` mà không phải xóa thẻ đi tạo lại.
- Tận dụng khung nhập liệu phía trên (`#quickAddFrontInput`, `#quickAddBackInput`) làm vùng thêm/sửa thẻ để giao diện gọn, dễ nhìn trên cả desktop và mobile.

## Không nằm trong phạm vi (Non-goals)
- Không sửa API Backend (`PUT /api/learner/decks/{id}` đã hỗ trợ lưu danh sách `cards`).
- Không mở sửa các trường phụ (`hanViet`, `onyomi`, `kunyomi`, `jlpt`) — các trường này được giữ nguyên từ thẻ cũ.

## Ràng buộc (Constraints)
- `Mặt trước` (`char`) không được để trống khi lưu thẻ; nếu để trống thì báo cảnh báo và focus lại `#quickAddFrontInput`.
- Nếu `Mặt sau` (`meaning`) để trống thì đặt `'—'` giống hành vi thêm thẻ hiện tại.
- Khi đang sửa 1 thẻ (chỉ số `editingCardIndex !== null`) mà bấm **Xóa** thẻ hoặc **Đóng** modal, phải reset trạng thái sửa về mặc định (`+ Thêm thẻ`) để tránh lệch chỉ số mảng.
- Chỉ ghi xuống server khi người dùng bấm **"Lưu Thay Đổi"** (hoặc giữ nguyên cơ chế lưu của `#btnSaveDeckChanges`).

## Thiết kế đề xuất
1. **UI trong `#editDeckModal` ([flashcards/index.html](file:///c:/Users/Vuh26/Desktop/dev/KizunaTutor/frontend/pages/flashcards/index.html)):**
   - Thêm id cho tiêu đề khung trên (`#quickAddCardTitle`), thêm nút `#btnCancelEditCard` (mặc định `hidden`) cạnh `#btnQuickAddCard`.
   - Trong `renderEditingCardsList()` ([flashcards.js](file:///c:/Users/Vuh26/Desktop/dev/KizunaTutor/frontend/pages/flashcards/flashcards.js)): thêm nút **Sửa (`edit`)** (`data-action="edit-editing-card"`) bên cạnh nút Xóa (`close`) trên mỗi dòng thẻ; tô viền nổi bật cho thẻ đang được chọn sửa.
2. **Logic trạng thái sửa thẻ (`editingCardIndex`) trong `flashcards.js`:**
   - `startEditCard(idx)`: gán `editingCardIndex = idx`, điền `char` vào `#quickAddFrontInput` và `meaning` (nếu là `'—'` thì để trống cho dễ nhập) vào `#quickAddBackInput`, đổi tiêu đề thành `"Đang sửa thẻ #..."`, nút thành `"Cập nhật thẻ"`, hiện `#btnCancelEditCard`, focus vào `#quickAddFrontInput`.
   - `quickAddCardToEditList()`: khi `editingCardIndex !== null`, cập nhật `char` và `meaning` của `editingCards[editingCardIndex]` (giữ nguyên `hanViet`, `onyomi`, `kunyomi`, `jlpt` và các thuộc tính khác), reset form sửa về chế độ `+ Thêm thẻ`, và render lại danh sách.
   - `cancelCardEditMode()`: reset `editingCardIndex = null`, xóa input, trả nút về `+ Thêm thẻ`, ẩn `#btnCancelEditCard` (được gọi khi bấm Hủy, khi mở/đóng modal, hoặc khi xóa thẻ).

## Kiểm thử
- Bổ sung unit test kiểm tra logic cập nhật thẻ giữ nguyên `hanViet`/`onyomi`/`kunyomi`/`jlpt`, xử lý `meaning` rỗng thành `'—'`, và validate `front` rỗng.
