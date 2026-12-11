# Learning Support AI Quota Integration Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Tích hợp hạn mức lượt AI theo gói hội viên (FE-18 từ PR #70) vào hai tính năng AI Chữa câu và AI Đọc hiểu của học viên, hiển thị số lượt còn lại và thông báo hết lượt/giờ làm mới ngay trên giao diện.

**Architecture:** Backend inject `AiQuotaService` vào `AiWritingServiceImpl` và `ReadingAssistantServiceImpl`, lấy `User` từ `Authentication` ở hai controller và chỉ gọi `consumeOne(user)` khi thực sự chuẩn bị gọi AI (sau validation, guard bảo mật, kiểm tra cache HIT và kiểm tra `aiChoice()`), kèm `refundOne(...)` nếu gọi AI thất bại. Frontend dùng một module helper dùng chung gọi `GET /api/ai-quota/me` để hiển thị trạng thái lượt và khóa nút gửi trên cả `ai-writing` và `ai-reading`.

**Tech Stack:** Java 17 / Spring Boot, JUnit 5 + Mockito, Vanilla ES Modules, Node `node:test`.

**Spec:** [2026-12-09-learning-support-ai-quota-design.md](file:///c:/Users/Vuh26/Desktop/dev/KizunaTutor/docs/superpowers/specs/2026-12-09-learning-support-ai-quota-design.md)

## Global Constraints

- Chỉ trừ lượt **khi thực sự gọi AI**: đầu vào rỗng, vi phạm `AiInputSecurityGuard`, gibberish/không phải tiếng Nhật, chưa cấu hình API key AI (`settings.aiChoice()`), hoặc trúng `analysisCache` (ở AI Đọc hiểu) → **không trừ lượt**.
- Gọi AI lỗi, timeout, trả rỗng hoặc parse JSON thất bại → **hoàn lượt (`refundOne`)**.
- Dùng chung quỹ `used_today` và quy tắc làm mới 00:00 giờ Việt Nam từ `AiQuotaService` / `GET /api/ai-quota/me`; không tạo bảng hay bộ đếm riêng.
- Thông điệp hiển thị trên màn hình:
  - Còn lượt: `"Bạn còn X lần sử dụng chức năng này."` (`X = remaining`).
  - Hết lượt: khóa nút gửi và hiển thị `"Đã hết hạn mức sử dụng. Số lần sử dụng sẽ được làm mới vào lúc HH:mm."` (giờ lấy từ `resetAt` theo múi giờ Việt Nam `Asia/Ho_Chi_Minh`, mặc định `00:00`).
  - Chưa đủ điều kiện (`dailyLimit === 0` / không có gia sư còn gói): khóa nút gửi và hiển thị `reason` từ API.
  - Không giới hạn (`unlimited: true`): hiển thị `"Không giới hạn số lần sử dụng chức năng này."`, không khóa nút.

## Review Focus

- **Cache HIT ở AI Đọc hiểu:** Gửi lại đoạn văn + `targetJlpt` đã có trong `analysisCache` không được gọi `consumeOne` và không làm giảm số lượt.
- **Đầu vào không hợp lệ ở cả 2 màn:** Văn bản rỗng, không chứa tiếng Nhật, gibberish, hoặc vi phạm `AiInputSecurityGuard` không được gọi `consumeOne`.
- **Chưa cấu hình AI (`aiChoice()` rỗng):** Phải ném `ServiceUnavailableException` trước khi gọi `consumeOne` (không trừ oan lượt khi hệ thống chưa bật AI).
- **AI lỗi / trả rỗng / parse JSON lỗi:** Đã gọi `consumeOne` trước khi gọi AI thì bắt buộc phải gọi `refundOne(userId, chargedDate)` trước khi ném lỗi; nếu `consumeOne` trả `null` (tài khoản `unlimited`) thì `refundOne` vẫn an toàn không lỗi.
- **Đồng bộ UI sau khi gọi API bị 429 hoặc lỗi AI:** Dù `POST` trả `429` (vừa hết lượt ở tab khác) hay `503` (được hoàn lượt), frontend phải gọi lại `GET /api/ai-quota/me` để cập nhật đúng số lượt và trạng thái khóa nút.

---

### Task 1: Gắn `AiQuotaService` vào AI Chữa câu (`AiWriting`)

**Files:**
- Modify: `backend/src/main/java/com/kizuna/features/learning_support/service/AiWritingService.java`
- Modify: `backend/src/main/java/com/kizuna/features/learning_support/service/impl/AiWritingServiceImpl.java`
- Modify: `backend/src/main/java/com/kizuna/features/learning_support/controller/AiWritingController.java`
- Modify: `backend/src/test/java/com/kizuna/features/learning_support/AiWritingServiceTest.java`

**Interfaces:**
- Consumes: `AiQuotaService.consumeOne(User)` -> `LocalDate`, `AiQuotaService.refundOne(UUID, LocalDate)`
- Produces: `AiWritingService.checkWriting(AiWritingCheckRequest, User)` -> `AiWritingCheckResponse` (giữ `checkWriting(AiWritingCheckRequest)` default/delegate sang `checkWriting(request, null)` để không vỡ test/caller cũ).

- [ ] **Step 1: Viết unit test kiểm tra không trừ lượt khi input lỗi/thiếu key, và hoàn lượt khi AI lỗi trong `AiWritingServiceTest.java`**

Thêm mock `AiQuotaService` vào `AiWritingServiceTest` và viết 3 test:
- `checkWriting_whenNonJapaneseOrMissingKey_shouldNotConsumeQuota`: verify `never()` gọi `consumeOne(...)`.
- `checkWriting_whenQuotaExhausted_shouldThrowBusinessException429`: stub `consumeOne(user)` ném `new BusinessException(429, "...")`, assert `BusinessException` với status `429`.
- `checkWriting_whenAiCallFailsAfterConsume_shouldRefundQuota`: stub `settings.aiChoice()` có API key giả, `consumeOne(user)` trả `LocalDate.of(2026, 12, 9)`, gọi `checkWriting(req, user)` ném `ServiceUnavailableException` (do gọi HTTP lỗi/không kết nối được), verify `refundOne(user.getUserId(), LocalDate.of(2026, 12, 9))`.

- [ ] **Step 2: Chạy test để xác nhận fail trước khi sửa**

Run: `cd backend && ./mvnw test -Dtest=AiWritingServiceTest`
Expected: FAIL (chưa có overload `checkWriting(request, user)` / constructor nhận `AiQuotaService`).

- [ ] **Step 3: Cập nhật `AiWritingService`, `AiWritingServiceImpl`, `AiWritingController`**

- `AiWritingService`: thêm `AiWritingCheckResponse checkWriting(AiWritingCheckRequest request, User user);` (giữ `checkWriting(AiWritingCheckRequest)` gọi `checkWriting(request, null)`).
- `AiWritingServiceImpl`:
  - Thêm `@Autowired` constructor `(ObjectMapper, SystemSettingService, AiQuotaService)` và giữ constructor 2 tham số `(ObjectMapper, SystemSettingService)` truyền `null` cho `AiQuotaService`.
  - Trong `checkWriting(request, user)`: sau bước `settings.aiChoice()` hợp lệ, nếu `aiQuotaService != null && user != null`, gọi `LocalDate chargedDate = aiQuotaService.consumeOne(user);`.
  - Trong nhánh lỗi gọi AI / JSON rỗng / parse lỗi (`ServiceUnavailableException`, `HttpStatusCodeException`, `Exception`), gọi `if (aiQuotaService != null && user != null && chargedDate != null) aiQuotaService.refundOne(user.getUserId(), chargedDate);` trước khi ném `ServiceUnavailableException`.
- `AiWritingController`: nhận `Authentication authentication`, trích `User user = authentication != null && authentication.getPrincipal() instanceof User u ? u : null;` và gọi `aiWritingService.checkWriting(request, user)`.

- [ ] **Step 4: Chạy test để xác nhận pass**

Run: `cd backend && ./mvnw test -Dtest=AiWritingServiceTest,AiWritingControllerTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add backend/src/main/java/com/kizuna/features/learning_support/service/AiWritingService.java backend/src/main/java/com/kizuna/features/learning_support/service/impl/AiWritingServiceImpl.java backend/src/main/java/com/kizuna/features/learning_support/controller/AiWritingController.java backend/src/test/java/com/kizuna/features/learning_support/AiWritingServiceTest.java
git commit -m "feat(learning_support): enforce AI quota on AiWriting"
```

---

### Task 2: Gắn `AiQuotaService` vào AI Đọc hiểu (`ReadingAssistant`)

**Files:**
- Modify: `backend/src/main/java/com/kizuna/features/learning_support/service/ReadingAssistantService.java`
- Modify: `backend/src/main/java/com/kizuna/features/learning_support/service/impl/ReadingAssistantServiceImpl.java`
- Modify: `backend/src/main/java/com/kizuna/features/learning_support/controller/ReadingAssistantController.java`
- Modify: `backend/src/test/java/com/kizuna/features/learning_support/ReadingAssistantServiceTest.java`

**Interfaces:**
- Consumes: `AiQuotaService.consumeOne(User)` -> `LocalDate`, `AiQuotaService.refundOne(UUID, LocalDate)`
- Produces: `ReadingAssistantService.analyzeReading(ReadingAnalysisRequest, User)` -> `ReadingAnalysisResponse` (giữ `analyzeReading(ReadingAnalysisRequest)` delegate với `null`).

- [ ] **Step 1: Viết unit test cho `ReadingAssistantServiceTest.java`**

Thêm mock `AiQuotaService` và viết 4 test:
- `analyzeReading_whenInputInvalidOrMissingKey_shouldNotConsumeQuota`: verify `never()` gọi `consumeOne(...)`.
- `analyzeReading_whenCacheHit_shouldNotConsumeQuota`: đưa sẵn 1 kết quả vào `analysisCache` (hoặc gọi test helper/reflection nếu cache private, hoặc tách package-private `putCacheForTest` nếu cần), verify trả về kết quả cache và `never()` gọi `consumeOne(...)`.
- `analyzeReading_whenQuotaExhausted_shouldThrowBusinessException429`: stub `consumeOne(user)` ném `BusinessException(429, "...")`, assert status `429`.
- `analyzeReading_whenAiCallFailsAfterConsume_shouldRefundQuota`: stub `settings.aiChoice()` có key giả, `consumeOne(user)` trả `LocalDate.of(2026, 12, 9)`, gọi `analyzeReading(req, user)` ném `ServiceUnavailableException`, verify `refundOne(user.getUserId(), LocalDate.of(2026, 12, 9))`.

- [ ] **Step 2: Chạy test để xác nhận fail**

Run: `cd backend && ./mvnw test -Dtest=ReadingAssistantServiceTest`
Expected: FAIL.

- [ ] **Step 3: Cập nhật `ReadingAssistantService`, `ReadingAssistantServiceImpl`, `ReadingAssistantController`**

- `ReadingAssistantService`: thêm `ReadingAnalysisResponse analyzeReading(ReadingAnalysisRequest request, User user);` (giữ `analyzeReading(ReadingAnalysisRequest)` delegate với `null`).
- `ReadingAssistantServiceImpl`:
  - Thêm `@Autowired` constructor `(ObjectMapper, SystemSettingService, AiQuotaService)` và giữ constructor 2 tham số `(ObjectMapper, SystemSettingService)`.
  - Trong `analyzeReading(request, user)`: chỉ gọi `LocalDate chargedDate = aiQuotaService.consumeOne(user);` **sau** bước `analysisCache.get(cacheKey)` (cache miss) và **sau** khi kiểm tra `settings.aiChoice()` hợp lệ.
  - Khi gọi AI hoặc parse JSON lỗi (`ServiceUnavailableException`, `HttpStatusCodeException`, `Exception`), gọi `refundOne(user.getUserId(), chargedDate)` trước khi ném `ServiceUnavailableException`.
- `ReadingAssistantController`: nhận `Authentication authentication`, trích `User` và gọi `readingService.analyzeReading(request, user)`.

- [ ] **Step 4: Chạy test để xác nhận pass**

Run: `cd backend && ./mvnw test -Dtest=ReadingAssistantServiceTest,ReadingAssistantControllerTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add backend/src/main/java/com/kizuna/features/learning_support/service/ReadingAssistantService.java backend/src/main/java/com/kizuna/features/learning_support/service/impl/ReadingAssistantServiceImpl.java backend/src/main/java/com/kizuna/features/learning_support/controller/ReadingAssistantController.java backend/src/test/java/com/kizuna/features/learning_support/ReadingAssistantServiceTest.java
git commit -m "feat(learning_support): enforce AI quota on ReadingAssistant"
```

---

### Task 3: Tạo helper frontend dùng chung cho trạng thái lượt AI & test

**Files:**
- Create: `frontend/js/ai-quota-banner.js`
- Create: `frontend/tests/ai-quota-banner.test.mjs`

**Interfaces:**
- Produces:
  - `formatAiQuotaBannerState(quotaData)` -> `{ blocked: boolean, tone: 'info' | 'warning' | 'unlimited', text: string }`
  - `formatResetHourVn(resetAt)` -> `string` (ví dụ `'00:00'` theo múi giờ `Asia/Ho_Chi_Minh`)
  - `fetchMyAiQuota()` -> `Promise<object | null>` (gọi `GET /api/ai-quota/me` kèm Bearer token từ `localStorage`)
  - `syncAiQuotaUi({ bannerEl, textEl, submitBtn })` -> `Promise<object | null>` (cập nhật text, màu banner, và `disabled` cho nút gửi)

- [ ] **Step 1: Viết test trong `frontend/tests/ai-quota-banner.test.mjs`**

Test `formatAiQuotaBannerState(quotaData)`:
- `{ unlimited: true }` → `{ blocked: false, tone: 'unlimited', text: 'Không giới hạn số lần sử dụng chức năng này.' }`
- `{ unlimited: false, dailyLimit: 20, remaining: 7, resetAt: '2026-12-10T00:00:00+07:00' }` → `{ blocked: false, tone: 'info', text: 'Bạn còn 7 lần sử dụng chức năng này.' }`
- `{ unlimited: false, dailyLimit: 20, remaining: 0, resetAt: '2026-12-10T00:00:00+07:00' }` → `{ blocked: true, tone: 'warning', text: 'Đã hết hạn mức sử dụng. Số lần sử dụng sẽ được làm mới vào lúc 00:00.' }`
- `{ unlimited: false, dailyLimit: 0, remaining: 0, reason: 'Bạn cần tham gia lớp học với gia sư có gói hội viên còn hạn để sử dụng AI.' }` → `{ blocked: true, tone: 'warning', text: 'Bạn cần tham gia lớp học với gia sư có gói hội viên còn hạn để sử dụng AI.' }`

- [ ] **Step 2: Chạy test để xác nhận fail**

Run: `node --test frontend/tests/ai-quota-banner.test.mjs`
Expected: FAIL (`Cannot find module '../js/ai-quota-banner.js'`).

- [ ] **Step 3: Viết `frontend/js/ai-quota-banner.js`**

Cài đặt `formatResetHourVn`, `formatAiQuotaBannerState`, `fetchMyAiQuota`, và `syncAiQuotaUi` (chỉ thao tác DOM khi `bannerEl` / `submitBtn` được truyền vào, để pure helper chạy được trong Node test không cần DOM).

- [ ] **Step 4: Chạy test để xác nhận pass**

Run: `node --test frontend/tests/ai-quota-banner.test.mjs`
Expected: PASS (4/4 test cases pass).

- [ ] **Step 5: Commit**

```bash
git add frontend/js/ai-quota-banner.js frontend/tests/ai-quota-banner.test.mjs
git commit -m "feat(frontend): add shared AI quota banner helper"
```

---

### Task 4: Tích hợp banner lượt AI & khóa nút khi hết lượt ở trang `ai-writing` và `ai-reading`

**Files:**
- Modify: `frontend/pages/ai-writing/index.html`
- Modify: `frontend/pages/ai-writing/ai-writing.js`
- Modify: `frontend/pages/ai-reading/index.html`
- Modify: `frontend/pages/ai-reading/ai-reading.js`

**Interfaces:**
- Consumes: `syncAiQuotaUi` từ `/js/ai-quota-banner.js`

- [ ] **Step 1: Thêm khối banner lượt AI vào `frontend/pages/ai-writing/index.html` và `frontend/pages/ai-reading/index.html`**

- Ở `ai-writing/index.html`: thêm `<div id="aiQuotaBanner" ...><span id="aiQuotaText"></span></div>` ngay phía trên/dưới thanh chứa `#btnSubmitCheck`.
- Ở `ai-reading/index.html`: thêm `<div id="aiQuotaBanner" ...><span id="aiQuotaText"></span></div>` ngay phía trên thanh công cụ chứa `#btnAnalyzeReading`.

- [ ] **Step 2: Nối `syncAiQuotaUi` vào `ai-writing.js` và `ai-reading.js`**

- Import `{ syncAiQuotaUi }` từ `/js/ai-quota-banner.js`.
- Gọi `syncAiQuotaUi({ bannerEl, textEl, submitBtn })` khi khởi tạo trang.
- Trong hàm gửi kiểm tra/phân tích:
  - Khi `finally` (hoặc sau khi có kết quả / bắt lỗi 429, 403, 503), gọi lại `syncAiQuotaUi(...)` để cập nhật số lượt mới nhất và khóa nút nếu vừa hết lượt.
  - Lưu ý với `btnAnalyzeReading` / `btnSubmitCheck`: không tự mở khóa nút nếu `syncAiQuotaUi` đang khóa do hết lượt.

- [ ] **Step 3: Chạy toàn bộ test liên quan ở frontend & backend**

Run:
- `node --test frontend/tests/ai-quota-banner.test.mjs frontend/tests/learning-tools-access.test.mjs`
- `cd backend && ./mvnw test -Dtest=AiWritingServiceTest,AiWritingControllerTest,ReadingAssistantServiceTest,ReadingAssistantControllerTest`

Expected: Tất cả PASS, không lỗi syntax hay regression.

- [ ] **Step 4: Commit**

```bash
git add frontend/pages/ai-writing/index.html frontend/pages/ai-writing/ai-writing.js frontend/pages/ai-reading/index.html frontend/pages/ai-reading/ai-reading.js
git commit -m "feat(frontend): show AI quota status and out-of-quota notice on ai-writing and ai-reading"
```

---

## Self-Review Check
- **Spec coverage:** Đầy đủ: trừ/hoàn lượt ở `AiWritingServiceImpl` và `ReadingAssistantServiceImpl`, giữ cache HIT & invalid input không trừ lượt, dùng `GET /api/ai-quota/me` + reset 00:00 VN, đúng 2 câu chữ yêu cầu trên UI, khóa nút khi hết lượt.
- **Type & signature consistency:** `checkWriting(request, user)`, `analyzeReading(request, user)`, `syncAiQuotaUi({ bannerEl, textEl, submitBtn })` nhất quán xuyên suốt các task.
- **Scope:** Chỉ chạm `learning_support` + helper frontend dùng chung, không đụng vào `payment` hay `exercise-ai-review`.
