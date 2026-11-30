# Vocabulary Topic Dropdown Design

**Date:** 2026-11-30  
**Status:** Approved

## Intent & Why
- Chuyển dải 5 nút `JLPT N5` → `JLPT N1` trên `/vocabulary` thành một `<select>` dropdown gọn gàng, ban đầu ở trạng thái chưa chọn (`""`).

## Changes
1. `frontend/pages/learning-support/index.html`:
   - Đổi `#activeTopicBadge` ban đầu từ `"Tất cả JLPT"` thành `"Chưa chọn"`.
   - Thay `#topicPillsContainer` bằng `<select id="topicSelect">` (mặc định `<option value="">-- Chọn cấp độ JLPT --</option>`) nằm cùng hàng bên trái cụm nút chế độ xem (`🎯 Chuẩn JLPT`, `🈸 Chữ Hán`, `🔤 Chữ Kana`).
2. `frontend/pages/learning-support/learning-support.js`:
   - Đổi `renderTopicPills()` thành `renderTopicSelect()` để đổ các `<option>` `JLPT N5` → `JLPT N1` vào `#topicSelect` và đồng bộ `select.value = activeTopic`.
   - Lắng nghe sự kiện `change` trên `#topicSelect`: nếu chọn `""` thì quay về `isStandbyMode = true` và đặt `#activeTopicBadge` về `"Chưa chọn"`; nếu chọn cấp độ (`JLPT_N5`..`JLPT_N1`) thì tắt standby, cập nhật `#activeTopicBadge` và gọi `loadVocabularies()`.
   - Khi bấm chip gợi ý nhanh (`.btn-vocab-quick-chip`), đồng bộ luôn `topicSelect.value = activeTopic`.
