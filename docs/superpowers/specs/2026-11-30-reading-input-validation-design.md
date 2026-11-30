# AI Reading Input Formatting & Validation Design

**Date:** 2026-11-30  
**Status:** Approved

## Intent & Why
- Chuẩn hóa và kiểm tra đầu vào cho trang `/reading` (`ai-reading`) tương tự `/ai-writing`, tránh gửi nội dung rỗng, quá dài (> 3000 ký tự), vô nghĩa hoặc không phải tiếng Nhật lên API phân tích AI.

## Changes
1. `frontend/js/japanese-input-validation.js`:
   - `normalizeJapaneseInput(text)`: chuẩn hóa `\r\n` → `\n`, gom nhiều dòng trống liên tiếp (≥ 3 xuống còn 2), xóa khoảng trắng cuối dòng và trim đầu/cuối.
   - `validateJapaneseInput(text, { maxLength = 3000 })`: kiểm tra rỗng, độ dài tối đa `maxLength`, chặn chuỗi vô nghĩa (chỉ số/dấu câu, lặp ký tự `aaaa`, `asdfgh`, `あいうえお`...), và bắt buộc có ký tự tiếng Nhật (Hiragana / Katakana / Kanji).
2. `frontend/pages/ai-reading/index.html`:
   - Thêm `maxlength="3000"` cho `#readingInputText`.
3. `frontend/pages/ai-reading/ai-reading.js`:
   - Import `normalizeJapaneseInput`, `validateJapaneseInput` và kiểm tra trong `executeReadingAnalysis()` trước khi gọi `/api/learner/reading/analyze`.
4. `frontend/tests/japanese-input-validation.test.mjs`:
   - Unit test cho các trường hợp hợp lệ, quá dài, vô nghĩa và không phải tiếng Nhật.
