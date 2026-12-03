# Kanji Radical Search Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Sửa chức năng lọc Kanji theo bộ thủ ở `/kanji-dictionary` để hiển thị đầy đủ các chữ Kanji chứa bộ thủ đó (cả bộ thủ chính trong cột `radical` lẫn thành phần cấu tạo trong `svg_data`), đồng thời kết hợp được với tìm kiếm từ khóa, JLPT và số nét.

**Architecture:** Tách `radical` thành tham số riêng từ Frontend (`&radical=...`) qua `KanjiDictionaryController` → `KanjiDictionaryService` → `KanjiDictionaryRepository`. Bỏ qua shortcut `searchByExactCharacter` khi có `radical`, chuẩn hóa cặp mã trùng `辶`/`⻌` và quy tắc biến thể KanjiVG (`kvg:element` / `kvg:original`) ở tầng Service, rồi truy vấn lọc + xếp hạng ưu tiên bộ thủ chính lên trước ở tầng Repository mà không cần thay đổi schema DB.

**Tech Stack:** Spring Boot (Java 17), Spring Data JPA (PostgreSQL Native Query), JUnit 5 + Mockito, Vanilla JS (`frontend/pages/kanji-dictionary/kanji-dictionary.js`).

**Spec:** [docs/superpowers/specs/2026-12-03-kanji-radical-search-design.md](file:///c:/Users/Vuh26/Desktop/dev/KizunaTutor/docs/superpowers/specs/2026-12-03-kanji-radical-search-design.md)

## Global Constraints

- Không tạo bảng mới, không thêm cột hoặc thay đổi DDL bảng `kanji_dictionary` (theo `database/seeds/README.md`).
- Không thay đổi danh sách 23 bộ thủ trong `commonRadicals` trên UI và không làm gãy các endpoint `/detail`, `/{character}`, `/search-by-strokes`.
- Giữ nguyên tối ưu `searchByExactCharacter` khi người dùng chỉ truyền `keyword` là 1 ký tự Hán tự mà không chọn `radical`.
- Không để tham số `radical` gây wildcard/LIKE injection hoặc lỗi PostgreSQL JDBC unknown parameter type khi param rỗng/null.
- Giữ tương thích ngược chữ ký 6 tham số của `KanjiDictionaryService.searchKanji(...)` cho các caller cũ (`searchByStrokes`).

## Review Focus

- `radical` không hợp lệ hoặc chứa ký tự wildcard (`"%"`, `"_"`, `"\""`, nhiều hơn 1 ký tự): Service phải trả về `Page.empty(pageable)` thay vì biến thành `LIKE '%%%'` hoặc trả về toàn bộ từ điển.
- Tìm kiếm kết hợp (`keyword` 1 chữ Kanji hoặc Hán Việt + `radical` + `jlpt` + `strokeCount`/`minStroke`–`maxStroke`): không nối `radical` vào `keyword`, không chạy `searchByExactCharacter`, áp dụng đồng thời mọi điều kiện lọc.
- Bộ Sước tách mã Unicode (`辶` `U+8FB6` và `⻌` `U+2ECC`): truyền một trong hai mã phải mở rộng tìm cả hai (`道`, `近`).
- Biến thể tách riêng vs dạng gốc (`人`/`亻`, `火`/`灬`, `心`/`忄`, `氵`, `艹`, `扌`): `人`/`火`/`心` kèm `kvg:original`; `亻`/`灬`/`忄`/`氵`/`艹`/`扌` chỉ lọc `kvg:element` (không kèm `kvg:original` để tránh trộn `水`/`艸`/`手`).
- Truy vấn fallback `/api/kanji/search` ở Frontend: khi `/api/learner/kanji/search` không trả về `ok`, URL fallback vẫn phải truyền đầy đủ `&radical=...` tách biệt khỏi `keyword`.

---

### Task 1: Backend Repository & Service — Tách `radical`, chuẩn hóa biến thể và truy vấn KanjiVG `svg_data`

**Files:**
- Modify: `backend/src/main/java/com/kizuna/features/learning_support/repository/KanjiDictionaryRepository.java`
- Modify: `backend/src/main/java/com/kizuna/features/learning_support/service/KanjiDictionaryService.java`
- Modify: `backend/src/main/java/com/kizuna/features/learning_support/service/impl/KanjiDictionaryServiceImpl.java`
- Create: `backend/src/test/java/com/kizuna/features/learning_support/KanjiDictionaryServiceImplTest.java`

**Interfaces:**
- Consumes: `KanjiDictionaryRepository`, `KanjiDictionary`, `KanjiCardDto`
- Produces:
  - `KanjiDictionaryService.searchKanji(String keyword, String jlpt, Short strokeCount, Short minStroke, Short maxStroke, Pageable pageable)` (default/overload giữ tương thích)
  - `KanjiDictionaryService.searchKanji(String keyword, String radical, String jlpt, Short strokeCount, Short minStroke, Short maxStroke, Pageable pageable)`
  - `KanjiDictionaryRepository.searchKanjiWithFilters(String keyword, String radPrimary, String radAlt, String elemPattern1, String origPattern1, String elemPattern2, String origPattern2, String jlpt, Short strokeCount, Short minStroke, Short maxStroke, Pageable pageable)`

- [ ] **Step 1: Tạo test `KanjiDictionaryServiceImplTest.java` với các test case TDD bị fail ban đầu**

Tạo `backend/src/test/java/com/kizuna/features/learning_support/KanjiDictionaryServiceImplTest.java` dùng Mockito mock `KanjiDictionaryRepository` để kiểm chứng:
1. `searchKanji_exactKeywordWithoutRadical_shouldUseExactCharacterShortcut`: gọi `searchKanji("木", null, null, null, null, null, pageable)` -> `searchByExactCharacter` được gọi với `"木"`, không gọi `searchKanjiWithFilters`.
2. `searchKanji_withRadicalAndNoKeyword_shouldBypassExactShortcutAndQueryComponents`: gọi `searchKanji(null, "木", null, null, null, null, pageable)` -> `searchByExactCharacter` không bao giờ được gọi; `searchKanjiWithFilters` được gọi với `radPrimary="木"`, `radAlt=""`, `elemPattern1="%kvg:element=\"木\"%"`, `origPattern1="%kvg:original=\"木\"%"`.
3. `searchKanji_withVariantOnlyRadical_shouldNotIncludeOriginalAttribute`: gọi `searchKanji(null, "氵", null, null, null, null, pageable)` (và kiểm tra tương tự `"亻"`) -> `elemPattern1="%kvg:element=\"氵\"%"`, `origPattern1=""`.
4. `searchKanji_withSuocRadical_shouldExpandBothUnicodeForms`: gọi `searchKanji(null, "辶", null, null, null, null, pageable)` -> `radPrimary="辶"`, `radAlt="⻌"`, `elemPattern1="%kvg:element=\"辶\"%"`, `origPattern1="%kvg:original=\"辶\"%"`, `elemPattern2="%kvg:element=\"⻌\"%"`, `origPattern2="%kvg:original=\"⻌\"%"`.
5. `searchKanji_withInvalidOrWildcardRadical_shouldReturnEmptyPageWithoutQueryingDb`: gọi `searchKanji(null, "%_ab", null, null, null, null, pageable)` -> trả về trang rỗng (`0` phần tử) và `verifyNoInteractions(kanjiRepository)`.
6. `searchKanji_withKeywordAndRadicalAndStrokeRange_shouldPassAllFiltersSeparately`: gọi `searchKanji("hải", "氵", "N5", null, (short) 5, (short) 12, pageable)` -> `searchKanjiWithFilters` nhận `keyword="hải"`, `radPrimary="氵"`, `jlpt="N5"`, `minStroke=5`, `maxStroke=12`.

- [ ] **Step 2: Chạy test mới để xác nhận fail (do method/overload chưa tồn tại)**

Run: `cd backend && .\mvnw.cmd test -Dtest=KanjiDictionaryServiceImplTest`
Expected: FAIL biên dịch vì thiếu `searchKanji(..., radical, ...)` và `searchKanjiWithFilters(...)`.

- [ ] **Step 3: Cập nhật `KanjiDictionaryRepository.java` với query thống nhất `searchKanjiWithFilters`**

Trong `backend/src/main/java/com/kizuna/features/learning_support/repository/KanjiDictionaryRepository.java`:
- Hợp nhất logic lọc từ `searchKanjiPaginated` và `searchKanjiByStrokeRange` thành `searchKanjiWithFilters(...)` (hoặc giữ lại hai method cũ nếu muốn tham chiếu, không trùng lặp query ở đường chính) với:
  - Điều kiện `jlpt`, `strokeCount`, `minStroke`, `maxStroke`, `keyword` (giữ nguyên hành vi hiện tại).
  - Điều kiện `radical`:
    ```sql
    (:radPrimary = '' OR
     k.radical = :radPrimary OR
     (:radAlt <> '' AND k.radical = :radAlt) OR
     k.svg_data LIKE :elemPattern1 OR
     (:origPattern1 <> '' AND k.svg_data LIKE :origPattern1) OR
     (:elemPattern2 <> '' AND k.svg_data LIKE :elemPattern2) OR
     (:origPattern2 <> '' AND k.svg_data LIKE :origPattern2))
    ```
  - `ORDER BY`:
    ```sql
    ORDER BY
      (CASE WHEN k.kanji_character = :keyword THEN 0 WHEN k.han_viet ILIKE :keyword THEN 1 ELSE 2 END),
      (CASE WHEN :radPrimary <> '' AND (k.radical = :radPrimary OR (:radAlt <> '' AND k.radical = :radAlt)) THEN 0 ELSE 1 END),
      k.stroke_count ASC, k.unicode_hex ASC
    ```
  - Đảm bảo mọi tham số String không-null hoặc cast an toàn cho PostgreSQL (`''` thay cho `null` với các tham số bộ thủ, giữ `:keyword` & `:jlpt` như hiện tại).

- [ ] **Step 4: Cập nhật `KanjiDictionaryService.java` và `KanjiDictionaryServiceImpl.java`**

1. Trong `KanjiDictionaryService.java`:
   - Thêm `Page<KanjiCardDto> searchKanji(String keyword, String radical, String jlpt, Short strokeCount, Short minStroke, Short maxStroke, Pageable pageable);`
   - Chuyển method 6 tham số cũ thành `default Page<KanjiCardDto> searchKanji(...)` gọi sang overload 7 tham số với `radical = null`.
2. Trong `KanjiDictionaryServiceImpl.java`:
   - Implement `searchKanji(keyword, radical, jlpt, strokeCount, minStroke, maxStroke, pageable)`:
     - Chuẩn hóa `kwParam`, `jlptParam`, `radParam`.
     - Nếu `radParam != null`:
       - Kiểm tra hợp lệ: đúng 1 Unicode code point (`radParam.codePointCount(0, radParam.length()) == 1`) và thuộc dải ký tự CJK/Radical (CJK Unified Ideographs `0x4E00..0x9FFF`, Ext A `0x3400..0x4DBF`, Radicals Supplement `0x2E80..0x2EFF`, Kangxi Radicals `0x2F00..0x2FDF`); nếu không hợp lệ -> `return Page.empty(pageable);`.
       - Build bộ pattern qua helper `resolveRadicalCriteria(String rad)`:
         - Nếu là `辶` (`\u8FB6`) hoặc `⻌` (`\u2ECC`): trả về cặp `("辶", "⻌")` kèm đủ `elemPattern1/2` và `origPattern1/2`.
         - Với bộ chỉ có hình biến thể (`亻`, `灬`, `忄`, `氵`, `艹`, `扌` hoặc `Set.of("亻", "灬", "忄", "氵", "艹", "扌")`): đặt `origPattern1 = ""`, `elemPattern1 = "%kvg:element=\"" + rad + "\"%"`.
         - Với các bộ còn lại (`木`, `人`, `火`, `心`, ...): đặt cả `elemPattern1 = "%kvg:element=\"" + rad + "\"%"` và `origPattern1 = "%kvg:original=\"" + rad + "\"%"`.
     - Chỉ chạy `kanjiRepository.searchByExactCharacter(...)` khi `radParam == null` và `kwParam` là 1 ký tự `[\u4E00-\u9FAF]`.
     - Gọi `kanjiRepository.searchKanjiWithFilters(...)` và map `this::toDto`.

- [ ] **Step 5: Chạy unit test Task 1 và xác nhận PASS**

Run: `cd backend && .\mvnw.cmd test -Dtest=KanjiDictionaryServiceImplTest`
Expected: PASS (6/6 test cases passed, 0 errors, 0 skipped).

- [ ] **Step 6: Commit Task 1**

```bash
git add backend/src/main/java/com/kizuna/features/learning_support/repository/KanjiDictionaryRepository.java \
        backend/src/main/java/com/kizuna/features/learning_support/service/KanjiDictionaryService.java \
        backend/src/main/java/com/kizuna/features/learning_support/service/impl/KanjiDictionaryServiceImpl.java \
        backend/src/test/java/com/kizuna/features/learning_support/KanjiDictionaryServiceImplTest.java
git commit -m "feat(kanji): support component-based radical search in service and repository"
```

---

### Task 2: Backend Controller — Tiếp nhận `@RequestParam(required = false) String radical`

**Files:**
- Modify: `backend/src/main/java/com/kizuna/features/learning_support/controller/KanjiDictionaryController.java:29-42`
- Modify: `backend/src/test/java/com/kizuna/features/learning_support/KanjiDictionaryControllerTest.java:36-58`

**Interfaces:**
- Consumes: `KanjiDictionaryService.searchKanji(String keyword, String radical, String jlpt, Short strokeCount, Short minStroke, Short maxStroke, Pageable pageable)`
- Produces: `GET /api/learner/kanji/search` & `GET /api/kanji/search` nhận thêm query param `radical` (optional).

- [ ] **Step 1: Cập nhật `KanjiDictionaryControllerTest.java` (TDD fail trước)**

Trong `backend/src/test/java/com/kizuna/features/learning_support/KanjiDictionaryControllerTest.java`:
- Cập nhật `UTCID01` (`searchDictionary_validParams_shouldReturn200AndPage`) để truyền thêm tham số `radical` (`null`) cho `controller.searchDictionary("日", null, "N5", null, null, null, 0, 20)` và mock `kanjiService.searchKanji(eq("日"), isNull(), eq("N5"), isNull(), isNull(), isNull(), any())`.
- Thêm `UTCID08`: `searchDictionary_withRadical_shouldForwardRadicalParam()`: gọi `controller.searchDictionary(null, "氵", "N4", null, null, null, 0, 18)` và kiểm tra `verify(kanjiService).searchKanji(isNull(), eq("氵"), eq("N4"), isNull(), isNull(), isNull(), eq(PageRequest.of(0, 18)))`, trả về HTTP 200 kèm `items`.

- [ ] **Step 2: Chạy test Controller để xác nhận fail trước khi sửa Controller**

Run: `cd backend && .\mvnw.cmd test -Dtest=KanjiDictionaryControllerTest`
Expected: FAIL biên dịch vì `searchDictionary` chưa nhận `radical`.

- [ ] **Step 3: Cập nhật `KanjiDictionaryController.searchDictionary`**

Trong `backend/src/main/java/com/kizuna/features/learning_support/controller/KanjiDictionaryController.java`:
- Thêm `@RequestParam(required = false) String radical` vào signature `searchDictionary(...)` (giữ `keyword`, `radical`, `jlpt`, `strokeCount`, `minStroke`, `maxStroke`, `page`, `size`).
- Truyền `radical` vào `kanjiService.searchKanji(keyword, radical, jlpt, strokeCount, minStroke, maxStroke, PageRequest.of(page, size))`.

- [ ] **Step 4: Chạy toàn bộ test Controller & Service**

Run: `cd backend && .\mvnw.cmd test -Dtest="KanjiDictionaryControllerTest,KanjiDictionaryServiceImplTest"`
Expected: PASS tất cả test cases.

- [ ] **Step 5: Commit Task 2**

```bash
git add backend/src/main/java/com/kizuna/features/learning_support/controller/KanjiDictionaryController.java \
        backend/src/test/java/com/kizuna/features/learning_support/KanjiDictionaryControllerTest.java
git commit -m "feat(kanji): accept radical query param in KanjiDictionaryController"
```

---

### Task 3: Frontend Kanji Dictionary — Truyền `&radical=...` tách biệt & Kiểm thử đầu-cuối

**Files:**
- Modify: `frontend/pages/kanji-dictionary/kanji-dictionary.js:290-350,400-415`

**Interfaces:**
- Consumes: `GET /api/learner/kanji/search?...&radical=...` và fallback `GET /api/kanji/search?...&radical=...`

- [ ] **Step 1: Kiểm tra tất cả chỗ build query search trong `kanji-dictionary.js`**

Xác nhận lại dòng 295 (`kw`), 342–346 (`url`), 404–408 (`fallbackUrl`) trong `frontend/pages/kanji-dictionary/kanji-dictionary.js` và kiểm tra không còn chỗ nào khác trong `kanji-dictionary.js` trộn `currentDictRadical` vào `keyword`.

- [ ] **Step 2: Sửa `loadLearnerDictionary` trong `kanji-dictionary.js`**

- Sửa dòng ~295: `const kw = inputVal;` (không ghép `currentDictRadical` vào `kw`).
- Sửa dòng ~342–346 (primary endpoint `/api/learner/kanji/search`):
  - Nếu `kw`: `&keyword=${encodeURIComponent(kw)}`
  - Nếu `currentDictRadical`: `&radical=${encodeURIComponent(currentDictRadical)}`
- Sửa dòng ~404–408 (fallback endpoint `/api/kanji/search`):
  - Nếu `kw`: `&keyword=${encodeURIComponent(kw)}`
  - Nếu `currentDictRadical`: `&radical=${encodeURIComponent(currentDictRadical)}`
- Xác nhận đồng bộ URL (`searchParams.set('radical', currentDictRadical)`) và trạng thái `hasRadical` không bị ảnh hưởng.

- [ ] **Step 3: Chạy toàn bộ test module `learning_support` + kiểm tra query thực tế trên DB**

1. Chạy unit test backend:
   `cd backend && .\mvnw.cmd test -Dtest="com.kizuna.features.learning_support.**"`
   Expected: PASS toàn bộ test trong `learning_support` (0 failures, 0 errors).
2. Chạy truy vấn read-only kiểm chứng câu SQL mới trên DB Supabase với các bộ tiêu biểu (`木`, `人`, `亻`, `氵`, `艹`, `辶`, `心`) và kiểm tra tổ hợp (`keyword = "hải"` + `radical = "氵"`, `radical = "心"` phải chứa `思`, `radical = "辶"` phải chứa `道` và `近`, `radical = "木"` xếp `木` và các chữ `radical='木'` lên trước `休`...) cũng như test thực tế qua API nếu khởi động app hoặc MockMvc/DB integration check.

- [ ] **Step 4: Commit Task 3**

```bash
git add frontend/pages/kanji-dictionary/kanji-dictionary.js
git commit -m "fix(kanji-ui): send radical parameter separately from keyword search"
```
