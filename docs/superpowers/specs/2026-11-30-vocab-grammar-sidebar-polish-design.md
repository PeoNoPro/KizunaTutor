# Vocabulary Row Layout, Grammar Active State & Sidebar Polish Design

**Date:** 2026-11-30  
**Status:** Approved

## Intent & Why
- Loại bỏ khoảng trống thừa trên `/vocabulary` bằng cách đặt dải cấp độ JLPT và cụm chế độ hiển thị trên cùng 1 hàng.
- Sửa lỗi tự tô nền nút `JLPT N5` / `Đời thường` trên `/grammar` khi người dùng chưa chọn lọc (giống `/vocabulary`).
- Gỡ `/kanji-game` khỏi sidebar vì chỉ là một chế độ trong Flashcards.

## Changes
1. `frontend/pages/learning-support/index.html`:
   - Gộp `#topicPillsContainer` (trái) và cụm nút `btnModeJlpt` / `btnModeKanji` / `btnModeKana` (phải) vào chung 1 hàng `flex items-center justify-between flex-wrap gap-2`.
2. `frontend/pages/grammar/index.html` & `frontend/pages/grammar/grammar.js`:
   - Bỏ class active (`bg-[#E0F2FE] text-[#0369A1] border-[#BAE6FD]`) khỏi nút `JLPT N5` mặc định trong HTML.
   - Khởi tạo `currentLevel = ''`, `currentDomain = ''` khi vào chế độ chờ; chỉ tô active cho tab khi `currentLevel` / `currentDomain` khác rỗng và khớp giá trị.
   - Khi chuyển chế độ ở `#filterModeSwitcher`, nếu chế độ mới chưa có lựa chọn (`!currentLevel` hoặc `!currentDomain`), giữ nguyên trạng thái chờ (`isStandbyMode = true`) thay vì tự lọc.
3. `frontend/components/learner-layout/learner-layout.js`:
   - Xóa mục `key: 'kanji-game'` khỏi danh sách `children` của `group-practice` trong sidebar.
