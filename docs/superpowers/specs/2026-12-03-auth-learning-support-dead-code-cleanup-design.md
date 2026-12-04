# Auth & Learning Support Dead Code Cleanup Design

**Date:** 2026-12-03  
**Status:** Approved

## Intent & Why
- Trong quá trình phát triển và tinh giản giao diện `frontend/`, nhiều tính năng cũ đã bị gỡ ở UI nhưng vẫn còn tồn tại ở backend trong hai phân hệ **Authentication** (`features/auth`, `core/security`) và **Learning Support** (`features/learning_support`).
- Dọn sạch các đoạn mã chắc chắn đã chết, các lỗ hổng bảo mật do endpoint cũ còn mở (`POST /api/auth/register` bỏ qua OTP, `mock-google-login`), phần prompt AI vẫn sinh dữ liệu không hiển thị gây tốn token (`AiWriting`), và ~250 dòng fallback ngữ pháp/từ vựng cũ (`ReadingAssistant`).

## Goals, Non-Goals & Anti-Goals
- **Goals:**
  - Đóng các endpoint auth đã bỏ (`POST /api/auth/register`, `GET /api/auth/mock-google-login`) và nhánh redirect thủ công không thể chạy tới trong `GoogleOAuthController`.
  - Xóa các entity/enum rỗng, endpoint mồ côi (`GET /api/learner/ai-writing/prompts`, `GET /memory/recent`), repository method/field/import/file `.gitkeep` hoàn toàn không được dùng.
  - Cắt phần AI thừa gây tốn token ở `AiWriting` (`suggestedVocabulary`, `nativeAlternatives`), gỡ `detectedGrammars` & `vocabularies` thừa ở `ReadingAssistant`, và bỏ 2 chủ đề `LIFE_DAILY`/`WORKPLACE` ở `VocabularyController`.
  - Xóa test seeder nguy hiểm `ProvisionTestUsersTest.java` và cập nhật toàn bộ unit test bị ảnh hưởng để chạy xanh 100%.
- **Non-Goals:**
  - Không chỉnh sửa bất kỳ tệp nào trong `frontend/`.
  - Không xóa `OperationsDevLoginSettings` / dev-login fallback (vẫn dùng cho `scripts/start-admin-dev.ps1`, `scripts/start-support-dev.ps1`).
  - Không xóa `POST /memory/append` (vẫn được `pages/ai-writing/ai-writing.js` gọi), `KanjiGameController` (vẫn có link từ Dashboard & Flashcards), `targetJlpt`, `UserSummaryDto` fields, hay các route alias tương thích ngược.
  - Không chạy migration xóa bảng database.
- **Anti-Goals:**
  - Không làm hỏng các chức năng đang chạy ở UI (đặc biệt luồng đăng nhập/đăng ký OTP, Google OAuth2 thật, AI Writing, Pure Dokkai Reading, Từ vựng JLPT N5–N1, Flashcards).
  - Không ghi đè hoặc hoàn tác các thay đổi uncommitted hiện đang có trong working tree (ví dụ bản sửa `safeLimit` trong `VocabularyController` & `VocabularyAndGrammarControllerTest`, bản sửa URL encoding trong `GoogleOAuth2SuccessHandler` & `login.js`).

## Constraints
- Giữ nguyên hằng số `GoogleOAuthController.PLACEHOLDER_CLIENT_ID` vì đang được `GoogleOAuth2AuthorizationRequestResolver`, `GoogleOAuthConfigService` và các test OAuth2 tham chiếu.
- Trong `ReadingAssistantServiceImpl`, giữ nguyên `MASTER_LEXICON` (hoặc danh sách cặp chữ Hán) phục vụ `generateComprehensiveRubyHtml(...)` để fallback `<ruby>` vẫn hoạt động đầy đủ khi không có AI key.
- Gắn `@JsonIgnoreProperties(ignoreUnknown = true)` cho cả `AiWritingCheckResponse` và `ReadingAnalysisResponse` để tránh lỗi `UnrecognizedPropertyException` khi LLM vẫn trả thêm trường dư (hoặc sau khi chuẩn hóa alias trên `ObjectNode` ở `ReadingAssistantServiceImpl`) đặc biệt khi deserialize bằng `new ObjectMapper()`.
- Mọi thay đổi đều phải kèm xác minh qua Maven test cho cả hai phân hệ `auth` và `learning_support`.

## Data-Flow Safeguards (Phát hiện qua Systematic Debugging)
1. **Deserialization an toàn cho AI DTOs:** Thêm `@JsonIgnoreProperties(ignoreUnknown = true)` vào `AiWritingCheckResponse` và `ReadingAnalysisResponse` + thêm unit test xác minh JSON chứa trường cũ (`suggestedVocabulary`, `nativeAlternatives`, `detectedGrammars`, `vocabularies`, `translations`) vẫn parse thành công không rơi vào fallback.
2. **Sửa lỗi `isOpenAiOfficial` bị bỏ quên trong `ReadingAssistantServiceImpl.callOpenAiCompatible`:** Thay vì xóa tham số `boolean isOpenAiOfficial`, áp dụng đúng điều kiện `if (isOpenAiOfficial) reqBody.put("response_format", Map.of("type", "json_object"));` đồng bộ với `AiWritingServiceImpl.java:271` để không làm lỗi các nhà cung cấp OpenAI-compatible (Groq, DeepSeek, Ollama, OpenRouter).
3. **Sửa lỗi gõ nhầm Hiragana `こ` trong `KanjiReadingNormalizer.java:22`:** Đổi `addMapping("ko", "ko")` thành `addMapping("こ", "ko")` khi dọn `ROMAJI_TO_HIRAGANA`, khôi phục chuẩn hóa Romaji cho mọi chữ Hán có âm `こ` (ví dụ `こども` → `kodomo`) + thêm unit test hồi quy.
4. **Sửa lỗi Ruby lẫn Romaji trong `ReadingAssistantServiceImpl.java:1122`:** Đổi `"<ruby>少<rt>すco</rt></ruby>し".replace("co", "ko")` (đang sinh `すko`) thành `"<ruby>少<rt>すこ</rt></ruby>し"`.
5. **Chặn crash `IllegalArgumentException` ở `DatabaseGoogleClientRegistrationRepository` khi `GOOGLE_CLIENT_ID=""`:** Nếu `cfg.clientId()` rỗng, chuẩn hóa về `GoogleOAuthController.PLACEHOLDER_CLIENT_ID` để `ClientRegistration.build()` không ném lỗi trước khi `GoogleOAuth2AuthorizationRequestResolver` trả `null` và chuyển sạch về `GoogleOAuthController` (`/login?error=oauth2_not_configured`).

## Approaches
- **Phương án 1 — Dọn tối giản tuyệt đối:** Chỉ xóa code chết 100% và rủi ro bảo mật ở Auth/Learning Support, giữ nguyên toàn bộ JSON response của `AiWriting`, `ReadingAssistant` và giữ `LIFE_DAILY`/`WORKPLACE` ở `VocabularyController`. *Đánh đổi:* Rủi ro bằng 0, ít sửa test nhất, nhưng vẫn còn tốn token AI cho các trường không hiển thị và còn ~250 dòng fallback thừa.
- **Phương án 2 *(Được chọn)* — Phương án 1 + cắt phần AI thừa & chủ đề từ vựng đã gỡ khỏi UI:** Bao gồm toàn bộ Phương án 1 cộng với việc gỡ `suggestedVocabulary`/`nativeAlternatives` ở `AiWriting`, gỡ `detectedGrammars`/`vocabularies` ở `ReadingAssistant`, và bỏ `LIFE_DAILY`/`WORKPLACE` ở `VocabularyController`, vẫn không cần sửa `frontend/`. *Lý do chọn:* Vừa đóng rủi ro bảo mật, vừa loại bỏ trực tiếp phần tốn token AI và khối code cũ phình to nhất trong cùng một đợt dọn gọn mà vẫn an toàn tuyệt đối với UI hiện tại (frontend đã gỡ hiển thị hoặc kiểm tra null an toàn).

## Decided Changes

### 1. Authentication (`features/auth`, `core`)
1. **`AuthController.java` / `AuthService.java` / `AuthServiceImpl.java`:**
   - Xóa endpoint `POST /api/auth/register` (`AuthController.register`, `AuthService.register`, `AuthServiceImpl.register`).
   - Xóa endpoint `GET /api/auth/mock-google-login` (`AuthController.mockGoogleLogin`) cùng 6 field chỉ phục vụ nó (`roleRepository`, `learnerRepository`, `tutorRepository`, `passwordEncoder`, `loginActivity`, `mockGoogleEnabled`) và các import thừa.
2. **`GoogleOAuthController.java`:**
   - Giữ `PLACEHOLDER_CLIENT_ID`.
   - Xóa `googleClientId`, `redirectUri` và nhánh redirect thủ công tới `accounts.google.com` (dòng 37–46); giữ `GET /oauth2/authorization/google` làm fallback handler duy nhất chuyển hướng về `/login?error=oauth2_not_configured` khi Spring Security OAuth2 không được cấu hình.
3. **`UserRepository.java`, `RoleEnum.java`, thư mục rỗng:**
   - Xóa `existsByEmail(String)` và `countByAccountStatus(UserAccountStatus)` khỏi `UserRepository`.
   - Xóa 3 trường không dùng (`badgeClass`, `brandColor`, `roleDescription`) khỏi `RoleEnum` và cập nhật constructor của enum.
   - Xóa tệp rỗng `backend/src/main/java/com/kizuna/features/auth/seeder/.gitkeep`.
4. **Test nguy hiểm:**
   - Xóa `backend/src/test/java/com/kizuna/features/auth/ProvisionTestUsersTest.java`.

### 2. Learning Support (`features/learning_support`)
1. **Xóa 3 Entity/Enum rỗng & file thừa:**
   - Xóa `entity/AiFeatureQuota.java`, `entity/KanjiPracticeSubmission.java`, `entity/PracticeSubmissionStatus.java`.
   - Xóa `mapper/.gitkeep`, `service/kanji/.gitkeep`, `seeder/.gitkeep`.
   - Xóa 3 method thừa trong `KanjiDictionaryRepository.java` (`findByUnicodeHex`, `existsByUnicodeHex`, `existsByKanjiCharacter`).
   - Xóa map `ROMAJI_TO_HIRAGANA` chưa từng được đọc trong `KanjiReadingNormalizer.java`.
   - Dọn import thừa ở `AiWritingServiceImpl.java` (`@Value`, `Duration`) và các entity còn lại trong `learning_support/entity/`.
2. **Agent Memory (`AgentMemoryController.java`):**
   - Xóa `GET /memory/recent` (`getRecent`). Giữ nguyên `POST /memory/append`.
3. **AI Writing (`AiWritingController`, `AiWritingService*`, DTOs):**
   - Xóa `GET /api/learner/ai-writing/prompts`, `getGrammarChallengePrompts(String)` và tệp `dto/AiWritingPromptDto.java`.
   - Xóa tệp `dto/AiWritingVocabularyDto.java`; gỡ `suggestedVocabulary` và `nativeAlternatives` khỏi `AiWritingCheckResponse.java`, khỏi prompt LLM và khỏi nhánh fallback trong `AiWritingServiceImpl.java`.
4. **AI Reading (`ReadingAnalysisResponse`, `ReadingAssistantServiceImpl`, DTOs):**
   - Xóa tệp `dto/ReadingGrammarItemDto.java` và `dto/ReadingVocabularyItemDto.java`.
   - Gỡ `detectedGrammars` và `vocabularies` khỏi `ReadingAnalysisResponse.java`, đồng thời thêm `@JsonIgnoreProperties(ignoreUnknown = true)`.
   - Trong `ReadingAssistantServiceImpl.java`: gỡ các đoạn post-processing `vocabularies`/`detectedGrammars`, gỡ `scanGrammarPatterns(...)`, gỡ phần build `detectedGrammars`/`vocabularies` trong fallback, sửa `callOpenAiCompatible(...)` để dùng đúng `if (isOpenAiOfficial)` cho `response_format` (đồng bộ với `AiWritingServiceImpl`), và sửa chuỗi Ruby lỗi dòng 1122 (`すko` → `すこ`) (giữ lại `MASTER_LEXICON` dùng cho `generateComprehensiveRubyHtml`).
5. **Vocabulary (`VocabularyController.java`):**
   - Bỏ 2 chủ đề `LIFE_DAILY` và `WORKPLACE` khỏi `getTopics()` và khỏi nhánh lọc `if/else` trong `getVocabularies()` (giữ nguyên toàn bộ logic lọc `JLPT_N5–N1` và bản sửa `safeLimit` đang có).

### 3. Cập nhật Unit Tests bị ảnh hưởng
- `Pr20SecurityRegressionTest.java`: bỏ test `mockGoogleLogin`, bỏ phần gọi `getRecent(...)`, bỏ `ReflectionTestUtils` cho field đã xóa trên `GoogleOAuthController`.
- `GoogleOAuthControllerTest.java`: cập nhật để kiểm tra hành vi fallback redirect `/login?error=oauth2_not_configured`.
- `AiWritingControllerTest.java` & `AiWritingServiceTest.java`: bỏ các test case của `/prompts`, `suggestedVocabulary`, `nativeAlternatives`.
- `ReadingAssistantControllerTest.java` & `ReadingAssistantServiceTest.java`: bỏ import/assertion của `detectedGrammars`, `vocabularies`, `ReadingGrammarItemDto`, `ReadingVocabularyItemDto`.
- `VocabularyAndGrammarControllerTest.java`: cập nhật test `getTopics()` từ 7 chủ đề thành 5 chủ đề JLPT (`N5–N1`) và giữ nguyên test boundary `safeLimit`.
- `LearningToolAccessWebTest.java`: thay route kiểm thử `/api/learner/ai-writing/prompts` bằng một route `learning_support` đang hoạt động (ví dụ `/api/learner/grammar` hoặc `/api/learner/topics`).

## What's Left to the Builder
- Giữ nguyên mọi thay đổi uncommitted không nằm trong phạm vi xóa ở working tree.
- Sau khi hoàn tất dọn mã và cập nhật test, chạy kiểm thử Maven trên toàn bộ test của `auth`, `learning_support` (và compile toàn project) để xác nhận không có lỗi biên dịch hay hồi quy.
