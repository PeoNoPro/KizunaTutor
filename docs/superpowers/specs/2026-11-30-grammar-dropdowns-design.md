# Grammar Page Dropdown Filters Design

**Date:** 2026-11-30  
**Status:** Approved

## Intent & Why
- Chuyển 3 dải button lọc trên `/grammar` (`#jlptLevelTabs`, `#domainTabs`, `#domainJlptTabs`) sang các `<select>` dropdown gọn gàng, đồng bộ với `/vocabulary` và `/kanji-dictionary`.

## Changes
1. `frontend/pages/grammar/index.html`:
   - Thay 5 nút trong `#jlptLevelTabs` bằng `<select id="grammarJlptSelect">` (mặc định `""` — `-- Chọn cấp độ JLPT --`).
   - Gộp `#domainTabs` và `#domainJlptSubFilter` thành 2 dropdown cạnh nhau: `<select id="grammarDomainSelect">` (mặc định `""` — `-- Chọn chủ đề --`) và `<select id="grammarDomainLevelSelect">` (`Tất cả`, `N5` → `N1`).
2. `frontend/pages/grammar/grammar.js`:
   - Đồng bộ `grammarJlptSelect.value`, `grammarDomainSelect.value`, `grammarDomainLevelSelect.value` khi khởi tạo, khi đổi `change` trên từng `<select>`, và khi bấm quick-chip hoặc điều hướng từ chi tiết.
   - Cập nhật `updateDomainSubLevelCounts()` để cập nhật text số lượng mẫu câu trên từng `<option>` của `#grammarDomainLevelSelect`.
