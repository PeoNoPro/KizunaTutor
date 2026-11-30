# Vocabulary Page & Sidebar UI Cleanup Design

**Date:** 2026-11-30  
**Status:** Approved

## Intent & Why
- Trên `/vocabulary` (`learning-support`), khi chưa chọn chủ đề nào (`Tất cả JLPT`), không tô màu nền sẵn cho nút `JLPT N5` để tránh gây hiểu nhầm đang lọc theo N5.
- Tinh giản danh sách chủ đề từ vựng chỉ còn 5 cấp độ `JLPT N5` → `JLPT N1` (chữ thuần, không emoji), bỏ `Giao tiếp hàng ngày`, `Tiếng Nhật công sở`, và bỏ dòng `"7 chủ đề tuyển chọn"`.
- Đổi nhãn menu sidebar `"Tra cứu Hán tự & Bút thuận"` thành `"Tra cứu chữ Hán"`.

## Changes
1. `frontend/pages/learning-support/learning-support.js`:
   - Khởi tạo `activeTopic = ''` thay vì `'JLPT_N5'`. Khi ở `isStandbyMode = true` và `!activeTopic`, không gọi `/api/learner/vocabularies?topic=...` mà chỉ `renderVocabPage()`.
   - Lọc `currentTopics` chỉ giữ lại `JLPT_N5`, `JLPT_N4`, `JLPT_N3`, `JLPT_N2`, `JLPT_N1` và chuẩn hóa `titleVn` thành `JLPT N5`, `JLPT N4`, `JLPT N3`, `JLPT N2`, `JLPT N1` (không hiển thị icon emoji trên pill).
   - Bỏ cập nhật `#topicCountSummary` (`"${currentTopics.length} chủ đề tuyển chọn"`).
2. `frontend/pages/learning-support/index.html`:
   - Xóa `<span id="topicCountSummary">...</span>`.
   - Xóa 2 nút gợi ý nhanh `LIFE_DAILY` (`☕ Giao tiếp hàng ngày`) và `WORKPLACE` (`💼 Tiếng Nhật công sở`) trong `#vocabStandbyState`.
3. `frontend/components/learner-layout/learner-layout.js`:
   - Đổi `title: 'Tra cứu Hán tự & Bút thuận'` thành `title: 'Tra cứu chữ Hán'`.
