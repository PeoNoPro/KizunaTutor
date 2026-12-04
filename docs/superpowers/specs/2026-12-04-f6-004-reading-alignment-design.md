# Thiết kế: Nâng cấp đối chiếu `rubyHtml` theo từng câu (LCS) và chuẩn hóa `evidenceQuote` cho F6-004

**Ngày**: 2026-12-04  
**Trạng thái**: Chờ phê duyệt

---

## 1. Mục tiêu & Lý do
Khắc phục 4 hạn chế của bộ đối chiếu `lookahead = 16` hiện tại trong [ReadingAssistantServiceImpl.java](../../../backend/src/main/java/com/kizuna/features/learning_support/service/impl/ReadingAssistantServiceImpl.java):
1. Khi AI tự đổi nhiều chữ liên tiếp (>16 token) hoặc bịa chữ Kanji trùng với một Kanji khác nằm ở cuối đoạn (`こと -> 事` ở đầu bài vs `食事` ở cuối bài), con trỏ greedy toàn bài có thể gán nhầm Furigana hoặc mất Furigana phần sau.
2. Khi AI đổi chính tả một từ vốn chứa Kanji (ví dụ bản gốc là `子ども`, AI viết `<ruby>子供<rt>こども</rt></ruby>`), chữ gốc vẫn giữ đúng nhưng bị mất Furigana cho chữ `子`.
3. Khi AI viết sai chữ trong `evidenceQuote` của câu hỏi Dokkai (`"如何..."` thay vì `"しかし..."`), chức năng "Xem dẫn chứng" ở giao diện có thể highlight trượt.

## 2. Phương án lựa chọn
- **Phương án 1 (Đã chọn)**: Giữ nguyên cấu trúc JSON `rubyHtml` hiện tại; nâng cấp hậu kiểm trong [ReadingAssistantServiceImpl.java](../../../backend/src/main/java/com/kizuna/features/learning_support/service/impl/ReadingAssistantServiceImpl.java) sang đối chiếu theo từng câu kết hợp DP/LCS theo ký tự, phục hồi Furigana phần Kanji chung, và chuẩn hóa `evidenceQuote` về nguyên văn `originalText`.
- **Phương án 2 (Không chọn)**: Bỏ `rubyHtml`, đổi hợp đồng sang danh sách `furiganaTokens` rồi Java tự tra gắn. Không chọn vì model nhẹ dễ liệt kê sót hoặc lệch vị trí từ lặp nhiều lần.

## 3. Thiết kế chi tiết

### 3.1. Đối chiếu `rubyHtml` theo từng câu + DP/LCS (`reconcileRubyHtmlWithOriginal`)
1. **Chia phạm vi theo câu**:
   - Tách `originalText` theo ranh giới câu (`。`, `！`, `？`, `\n`), bảo toàn nguyên vẹn toàn bộ khoảng trắng và dấu xuống dòng khi ghép lại.
   - Tách `sanitizedRubyHtml` theo ranh giới câu tương ứng (không cắt ngang bên trong cặp `<ruby>...</ruby>`).
   - Nếu số đoạn câu khớp nhau (`N == M`), đối chiếu từng cặp câu `(i, i)` độc lập để một token bịa ở câu trước không bao giờ nhảy sang câu sau. Nếu số đoạn câu lệch do AI gộp/tách câu, đối chiếu toàn bài bằng DP/LCS trên cùng thuật toán dưới đây.
2. **DP/LCS theo ký tự trong từng câu**:
   - Giải phẳng đoạn HTML thành danh sách ký tự nền kèm tham chiếu về `RubySpan(id, base, rt)` (chỉ giữ `RubySpan` có ít nhất một chữ Kanji `\p{IsHan}` và `rt` khác rỗng).
   - Dùng bảng quy hoạch động căn chỉnh chuỗi (weighted LCS) giữa `origSegment` và chuỗi ký tự nền của `rubySegment`.
   - Một `RubySpan` được gắn `<ruby>base<rt>rt</rt></ruby>` khi mọi ký tự trong `base` khớp 1:1 liên tiếp trên `origSegment`.
   - **Phục hồi tiền tố Kanji khi AI đổi okurigana/Kanji đuôi** (ví dụ `origSegment` là `子ども` và AI trả `<ruby>子供<rt>こども</rt></ruby>`): nếu phần đầu của `base` là tiền tố Kanji khớp với `origSegment` và phần kana liền sau trong `origSegment` (`ども`) khớp đúng hậu tố của `rt` (`こども`), cắt hậu tố kana khỏi `rt` để gắn `<ruby>子<rt>こ</rt></ruby>ども`; nếu không rõ ràng thì giữ nguyên ký tự gốc không gắn `<rt>` sai.
   - **Bất biến bảo toàn**: Mọi ký tự bên ngoài thẻ `<rt>...</rt>` đều được xuất trực tiếp theo chỉ số `0 .. originalText.length()-1` từ `originalText`, đảm bảo 100% không thể đổi chữ hay mất khoảng trắng/xuống dòng.

### 3.2. Chuẩn hóa `evidenceQuote` (`reconcileEvidenceQuote`)
- Với mỗi câu hỏi trong `comprehensionQuestions`, nếu `evidenceQuote` khác rỗng:
  - Nếu đã là chuỗi con chính xác trong `originalText` (sau chuẩn hóa ngoặc/dấu câu hai đầu) -> giữ nguyên.
  - Nếu AI viết lệch chữ (ví dụ chứa `如何` thay vì `しかし`) -> chọn câu trong `originalText` có độ tương đồng ký tự (bigram Dice / LCS ratio) cao nhất (`>= 0.45`) để khôi phục đúng nguyên văn từ bài đọc gốc.

### 3.3. Cache & Kiểm thử
- Cập nhật tiền tố khóa cache từ `v2::` lên `v3::`.
- Bổ sung unit test trong [ReadingAssistantServiceTest.java](../../../backend/src/test/java/com/kizuna/features/learning_support/ReadingAssistantServiceTest.java) cho: >16 token bịa liên tiếp, `事` trùng lặp khác câu (`こと` câu 1 vs `食事` câu 3), `子ども` vs `子供`, bảo toàn xuống dòng, và `reconcileEvidenceQuote`.
