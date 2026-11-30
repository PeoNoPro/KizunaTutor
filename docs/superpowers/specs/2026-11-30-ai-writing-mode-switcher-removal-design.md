# AI Writing Mode Switcher Removal Design

**Date:** 2026-11-30  
**Status:** Approved

## Intent & Why
- Loại bỏ cụm chuyển chế độ `#writingModeSwitcher` (`Viết & Chữa câu tự do` / `Luyện viết theo ngữ pháp`) trên `/ai-writing` vì không cần thiết, giúp phần đầu trang gọn gàng hơn.

## Changes
1. `frontend/pages/ai-writing/index.html`:
   - Xóa khối `<div id="writingModeSwitcher">...</div>` (bao gồm `#btnModeFree` và `#btnModeGrammar`).
2. `frontend/pages/ai-writing/ai-writing.js`:
   - Gỡ event listener của `#btnModeFree` và `#btnModeGrammar`.
   - Gỡ logic tìm và cập nhật `className` cho `#btnModeFree` / `#btnModeGrammar` trong `switchMode(mode)`, giữ nguyên `currentMode`, `#activeGrammarCompanionBanner`, và luồng nhận ngữ pháp từ `/grammar`.
