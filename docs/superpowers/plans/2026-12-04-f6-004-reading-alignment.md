# F6-004 Sentence-level `rubyHtml` Alignment & `evidenceQuote` Reconciliation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Nâng cấp hậu kiểm `rubyHtml` trong `ReadingAssistantServiceImpl` từ `lookahead = 16` lên đối chiếu theo từng câu bằng quy hoạch động (LCS theo ký tự), hỗ trợ phục hồi Furigana tiền tố Kanji (`子ども` vs `子供`), và chuẩn hóa `evidenceQuote` về nguyên văn `originalText`.

**Architecture:** `ReadingAssistantServiceImpl.reconcileRubyHtmlWithOriginal` tách cặp câu gốc và `rubyHtml` theo ranh giới câu (`。`, `！`, `？`, `\n`) khi khớp số câu (hoặc xử lý an toàn theo đoạn khi lệch số câu), giải phẳng ký tự nền kèm `RubySpan` có chứa chữ Hán, chạy LCS để gắn `<ruby>` đúng vị trí 1:1 lên `originalText`. Song song, `reconcileEvidenceQuote` kiểm tra từng `evidenceQuote` trong `comprehensionQuestions` và khôi phục câu nguyên văn nếu AI tự đổi chữ.

**Tech Stack:** Java 17, Spring Boot 3, JUnit 5.

**Spec:** `docs/superpowers/specs/2026-12-04-f6-004-reading-alignment-design.md`

## Global Constraints

- Luôn xuất toàn bộ ký tự ngoài thẻ `<rt>...</rt>` trực tiếp từ `originalText` theo đúng thứ tự `0 .. originalText.length()-1`, bảo toàn 100% chữ Kana, dấu câu, khoảng trắng và xuống dòng.
- Không chặn hoặc làm hỏng hành vi fallback khi `rubyHtml` rỗng hoặc không chứa `<ruby>`.
- Bộ nhớ DP giới hạn an toàn (fallback chia đoạn nếu `A * B > 400_000`).

## Review Focus

- Nếu AI bịa >16 token liên tiếp hoặc bịa `<ruby>事<rt>こと</rt></ruby>` ở câu 1 còn câu 3 có `食事`, token câu 1 không được nhảy sang câu 3.
- `子ども` khi AI viết `<ruby>子供<rt>こども</rt></ruby>` phải giữ nguyên chữ `子ども` và khôi phục `<ruby>子<rt>こ</rt></ruby>ども`.
- `evidenceQuote` chứa `"如何..."` trên bài gốc `"しかし..."` phải tự khớp về câu gốc chứa `"しかし..."`.
- Ký tự HTML đặc biệt (`<`, `>`, `&`) và `<script>` trong `rubyHtml` vẫn phải được escape/loại bỏ an toàn.

---

### Task 1: Thêm unit tests cho alignment theo câu, phục hồi tiền tố Kanji và `evidenceQuote`

**Files:**
- Modify: `backend/src/test/java/com/kizuna/features/learning_support/ReadingAssistantServiceTest.java`

- [ ] **Step 1: Bổ sung 4 test case mới** kiểm chứng >16 token bịa + `事` khác câu, `子ども` vs `子供`, lệch số câu xuống dòng, và `reconcileEvidenceQuote`.
- [ ] **Step 2: Chạy test xác nhận các case mới fail (hoặc xác nhận baseline trước khi đổi code)** với `.\mvnw.cmd test '-Dtest=ReadingAssistantServiceTest'`.

### Task 2: Cài đặt Sentence-level LCS Alignment & `reconcileEvidenceQuote` trong `ReadingAssistantServiceImpl`

**Files:**
- Modify: `backend/src/main/java/com/kizuna/features/learning_support/service/impl/ReadingAssistantServiceImpl.java`

- [ ] **Step 1: Cập nhật cache prefix `v3::` và gọi `reconcileEvidenceQuote`** trong `analyzeReading` vòng lặp chuẩn hóa `comprehensionQuestions`.
- [ ] **Step 2: Thay thế phần greedy lookahead trong `reconcileRubyHtmlWithOriginal`** bằng tách câu thông minh (`splitOriginalSegments`, `splitRubyHtmlSegments`) + `alignSegmentWithDp` (DP LCS + contiguous span matching + longest-suffix Hiragana prefix recovery) + `reconcileEvidenceQuote`.
- [ ] **Step 3: Chạy `.\mvnw.cmd test '-Dtest=ReadingAssistantServiceTest,ReadingAssistantControllerTest,AiInputSecurityGuardTest'`** và xác nhận 100% pass.
