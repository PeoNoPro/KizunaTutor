# Thiết kế: Sửa tìm kiếm Kanji theo bộ thủ (Phương án 2)

- **Ngày:** 2026-12-03
- **Phạm vi / Quy mô:** Thay đổi nhỏ (Small change) — không thay đổi schema DB, chỉ cập nhật FE trang từ điển Kanji, luồng Controller → Service → Repository ở BE và unit test tương ứng.

## 1. Bối cảnh & Mục tiêu (Intent & Why)

Hiện tại trên trang `/kanji-dictionary`, khi người dùng chọn một bộ thủ từ `#dictRadicalSelect`:
1. Frontend ([kanji-dictionary.js](file:///c:/Users/Vuh26/Desktop/dev/KizunaTutor/frontend/pages/kanji-dictionary/kanji-dictionary.js#L295)) gộp `currentDictRadical` vào tham số `keyword` thay vì gửi một tham số riêng (`&radical=...`), và khi có cả từ khóa tìm kiếm thì nối chuỗi `"${inputVal} ${currentDictRadical}"`.
2. Backend ([`KanjiDictionaryServiceImpl.searchKanji`](file:///c:/Users/Vuh26/Desktop/dev/KizunaTutor/backend/src/main/java/com/kizuna/features/learning_support/service/impl/KanjiDictionaryServiceImpl.java#L32-L37)) ưu tiên bắt mọi `keyword` dài đúng 1 ký tự Hán tự (`[\u4E00-\u9FAF]`) bằng `searchByExactCharacter(...)`. Do cả 23 bộ thủ trong `commonRadicals` đều tồn tại như một dòng `kanji_character` trong bảng `kanji_dictionary`, backend trả về duy nhất chính ký tự bộ thủ đó rồi dừng.

**Mục tiêu (Goals):**
- Khi chọn bộ thủ ở `#dictRadicalSelect`, hiển thị **tất cả các chữ Kanji có chứa bộ thủ đó** (bao gồm cả bộ thủ chính lẫn thành phần cấu tạo trong KanjiVG `svg_data`).
- Kết hợp mượt với tất cả bộ lọc khác trên trang: từ khóa (`keyword`), cấp độ (`jlpt`), số nét (`strokeCount` / `minStroke`–`maxStroke`), và đồng bộ URL `?radical=...`.
- Giữ nguyên tối ưu `searchByExactCharacter` khi người dùng chỉ gõ 1 ký tự Hán tự vào ô tìm kiếm (không bật bộ lọc `radical`).

**Ngoài phạm vi (Non-goals / Anti-goals):**
- Không tạo bảng mới, không thêm cột hay thay đổi DDL bảng `kanji_dictionary` (tuân thủ [database/seeds/README.md](file:///c:/Users/Vuh26/Desktop/dev/KizunaTutor/database/seeds/README.md#L7-L8)).
- Không thay đổi danh sách 23 bộ thủ trong `commonRadicals` trên giao diện hoặc các endpoint không liên quan (`/detail`, `/{character}`, `/search-by-strokes`).
- Không tự ý chạy backfill dữ liệu hoặc sửa nội dung SVG đang lưu trong DB.

## 2. Ràng buộc kỹ thuật (Constraints)

- Bảng `kanji_dictionary` hiện có **6.612** bản ghi: **6.606** dòng có cột `radical` (1 bộ thủ chính), **6.611** dòng có `svg_data` theo chuẩn KanjiVG (`kvg:element="..."`, `kvg:original="..."`, `kvg:radical="..."`).
- Một số bộ bị tách mã Unicode trong cột `radical`: ví dụ bộ Sước lưu cả `辶` (`U+8FB6`: 58 dòng) và `⻌` (`U+2ECC`: 53 dòng, gồm `道`, `近`; trong SVG mang `kvg:element="⻌" kvg:original="辶"`).
- Thực nghiệm `EXPLAIN ANALYZE` trực tiếp trên PostgreSQL Supabase với điều kiện kết hợp `k.radical` và `k.svg_data LIKE '%kvg:element="..."%' OR '%kvg:original="..."%'` cho kết quả **~247 ms** (`LIMIT 18`).
- Các caller hiện tại của [`KanjiDictionaryController.searchDictionary`](file:///c:/Users/Vuh26/Desktop/dev/KizunaTutor/backend/src/main/java/com/kizuna/features/learning_support/controller/KanjiDictionaryController.java#L30) (bao gồm [KanjiDictionaryControllerTest.java](file:///c:/Users/Vuh26/Desktop/dev/KizunaTutor/backend/src/test/java/com/kizuna/features/learning_support/KanjiDictionaryControllerTest.java)) và các caller khác của `kanjiService.searchKanji(...)` (như `searchByStrokes`) không được gãy chữ ký khi không truyền `radical`.

## 3. Các phương án đã cân nhắc (Approaches)

| Phương án | Mô tả | Ưu điểm | Nhược điểm |
| :--- | :--- | :--- | :--- |
| **Phương án 1** (Chỉ lọc cột `radical`) | Tách `&radical=...`, chỉ truy vấn `k.radical IN (...)` (kèm chuẩn hóa `辶`/`⻌`). | Nhanh nhất, luôn khớp 1-1 với nhãn `Bộ:` trên thẻ. | Bỏ sót các chữ mà bộ cần tìm chỉ là thành phần phụ (vd chọn `心` không ra `思` vì DB lưu `radical = 田`; chọn `木` chỉ ra 357/750 chữ). |
| **Phương án 2 (Đã chọn)** (`radical` + thành phần KanjiVG `svg_data`) | Tách `&radical=...`, truy vấn kết hợp cột `k.radical` và thuộc tính `kvg:element` / `kvg:original` trong `k.svg_data`, không sửa schema DB. | Đúng kỳ vọng học Kanji (lọc `木` ra ~750 chữ, lọc `心` ra cả `思`, lọc `辶` ra cả `道`, `近`), vẫn bắt được chữ mới thiếu SVG qua `k.radical`, không cần migration DB. | Chấp nhận quét chuỗi `svg_data` (~247 ms trên 6.612 dòng); một số kết quả phụ có nhãn `Bộ:` trên thẻ là bộ chính khác với bộ đang lọc. |

**Lý do chọn Phương án 2:** Người dùng chọn phương án này để đảm bảo tra cứu bộ thủ tìm được đầy đủ các chữ Kanji có chứa bộ đó thay vì bị giới hạn bởi 1 bộ thủ chính trong từ điển Kangxi.

## 4. Thiết kế chi tiết (How It Works)

### 4.1. Hợp đồng API & Frontend
- File [frontend/pages/kanji-dictionary/kanji-dictionary.js](file:///c:/Users/Vuh26/Desktop/dev/KizunaTutor/frontend/pages/kanji-dictionary/kanji-dictionary.js):
  - Tại `loadLearnerDictionary` (~dòng 295): giữ `const kw = inputVal;` (không nối `currentDictRadical` vào `kw`).
  - Khi build URL gọi `/api/learner/kanji/search` (~dòng 342–346) và fallback `/api/kanji/search` (~dòng 404–408): truyền thêm `&radical=${encodeURIComponent(currentDictRadical)}` khi `currentDictRadical` khác rỗng.
  - Giữ nguyên `searchParams.set('radical', currentDictRadical)` và `getNormalizedFilterParams()` hiện có để đồng bộ URL/Back-Forward.

### 4.2. Backend Controller & Service
- [KanjiDictionaryController.java](file:///c:/Users/Vuh26/Desktop/dev/KizunaTutor/backend/src/main/java/com/kizuna/features/learning_support/controller/KanjiDictionaryController.java):
  - Thêm `@RequestParam(required = false) String radical` vào `searchDictionary(...)` và chuyển xuống `kanjiService.searchKanji(keyword, radical, jlpt, strokeCount, minStroke, maxStroke, PageRequest.of(page, size))`.
- [KanjiDictionaryService.java](file:///c:/Users/Vuh26/Desktop/dev/KizunaTutor/backend/src/main/java/com/kizuna/features/learning_support/service/KanjiDictionaryService.java):
  - Thêm overload 7 tham số `searchKanji(String keyword, String radical, String jlpt, Short strokeCount, Short minStroke, Short maxStroke, Pageable pageable)` và giữ overload 6 tham số cũ (default delegate `radical = null`) để tương thích ngược với `searchByStrokes` và các test hiện hữu.
- [KanjiDictionaryServiceImpl.java](file:///c:/Users/Vuh26/Desktop/dev/KizunaTutor/backend/src/main/java/com/kizuna/features/learning_support/service/impl/KanjiDictionaryServiceImpl.java):
  - Chuẩn hóa `radParam` (`trim`, rỗng thành `null`).
  - Nhánh tối ưu `searchByExactCharacter` chỉ chạy khi **`radParam == null`** (tránh việc bộ lọc bộ thủ bị short-circuit bởi dòng Kanji trùng tên bộ).
  - Map quy tắc chuẩn hóa/biến thể bộ thủ:
    - Với `辶` (`U+8FB6`) hoặc `⻌` (`U+2ECC`): chuẩn hóa thành danh sách tương đương `['辶', '⻌']` (khớp cả hai mã ở `k.radical`, `kvg:element`, và `kvg:original`).
    - Với các bộ còn lại: khớp theo ký tự được chọn (an toàn ký tự đặc biệt tránh wildcard/quote injection khi tạo pattern tìm trong `svg_data`).
    - Quy ước mặc định (đã thống nhất):
      - `人`, `火`, `心` khớp cả `kvg:element` và `kvg:original` (nên chọn `人` tự bao gồm `亻` qua `kvg:original="人"`, tương tự `火` gồm `灬`, `心` gồm `忄`; trong khi chọn riêng `亻`, `灬`, `忄` chỉ lọc đúng biến thể đó).
      - `氵`, `艹`, `扌` lọc chặt theo đúng hình biến thể đang chọn (`氵`, `艹`, `扌`), không tự trộn với chữ gốc độc lập (`水`, `艸`, `手`).

### 4.3. Backend Repository & Thứ tự sắp xếp
- [KanjiDictionaryRepository.java](file:///c:/Users/Vuh26/Desktop/dev/KizunaTutor/backend/src/main/java/com/kizuna/features/learning_support/repository/KanjiDictionaryRepository.java):
  - Cập nhật `searchKanjiPaginated` và `searchKanjiByStrokeRange` (hoặc tách nhánh query sạch sẽ) để hỗ trợ điều kiện lọc `:radical` độc lập cùng với `:keyword`, `:jlpt`, `strokeCount` / `minStroke`–`maxStroke`:
    - Điều kiện khớp bộ thủ: `k.radical` khớp giá trị bộ thủ chuẩn hóa, **HOẶC** `k.svg_data` chứa `kvg:element="<rad>"` hay `kvg:original="<rad>"` (với cặp `辶`/`⻌` kiểm tra cả hai mã).
  - **Thứ tự sắp xếp (Ordering):**
    - Nếu có `keyword` khớp chính xác `kanji_character` / `han_viet`: vẫn giữ ưu tiên khớp `keyword`.
    - Khi lọc theo `radical`: ưu tiên chữ có **bộ thủ chính `k.radical` trùng bộ đang chọn** lên trước (`0`), sau đó tới các chữ chứa bộ đó ở vị trí thành phần phụ trong `svg_data` (`1`), bên trong từng nhóm sắp theo `k.stroke_count ASC, k.unicode_hex ASC`.

### 4.4. Kiểm thử (Verification)
- Cập nhật các lời gọi trong [KanjiDictionaryControllerTest.java](file:///c:/Users/Vuh26/Desktop/dev/KizunaTutor/backend/src/test/java/com/kizuna/features/learning_support/KanjiDictionaryControllerTest.java) cho chữ ký mới của `searchDictionary` và bổ sung test cho tham số `radical`.
- Bổ sung unit test cho `KanjiDictionaryServiceImpl` kiểm chứng:
  1. Tìm `keyword = "木"` không có `radical` vẫn đi vào `searchByExactCharacter`.
  2. Tìm `radical = "木"` (kể cả `keyword = null`) **bỏ qua** `searchByExactCharacter` và truyền điều kiện lọc bộ thủ xuống repository.
  3. Tìm `radical = "辶"` hoặc `"⻌"` mở rộng đủ cả cặp `辶`/`⻌`.
  4. Tìm kết hợp `keyword` + `radical` + `jlpt` + `strokeCount` hoạt động đồng thời.
- Kiểm tra thực tế bằng `.\mvnw.cmd test` trên module `learning_support` (và test truy vấn thực tế với DB sau khi implement).

## 5. Phần để ngỏ cho bước lập kế hoạch / cài đặt (Left to the Builder)
- Quyết định cụ thể cách truyền danh sách mã bộ thủ (`List<String>` / hai tham số `:radPrimary`, `:radAlt` hoặc điều kiện SQL native tối ưu cho PostgreSQL) để tránh lỗi cast `text`/`bytea` của JPA/Hibernate khi tham số `NULL`.
- Giữ logic chung giữa `searchKanjiPaginated` và `searchKanjiByStrokeRange` gọn gàng, tránh trùng lặp query không cần thiết.
