# Auth & Learning Support Dead Code Cleanup Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Remove verified dead/risky backend code in `features/auth`, `core`, and `features/learning_support` (Phương án 2) while hardening 5 data-flow safeguards identified via systematic debugging and keeping all active UI flows and tests green.

**Architecture:** Perform strictly scoped backend deletions and surgical edits across 4 independent, testable tasks (Auth & OAuth2 cleanup, Learning Support stubs/utils/AgentMemory cleanup, AI Writing cleanup, AI Reading & Vocabulary cleanup). Preserve every active REST endpoint contract used by `frontend/` and all pre-existing uncommitted fixes in the working tree.

**Tech Stack:** Java 17, Spring Boot 3.3.4, Spring Security OAuth2, Jackson, JUnit 5, Mockito, Maven (`./mvnw.cmd`).

**Spec:** `docs/superpowers/specs/2026-12-03-auth-learning-support-dead-code-cleanup-design.md`

## Global Constraints
- Do NOT modify any file under `frontend/` or run DB schema migrations.
- Preserve pre-existing uncommitted fixes in `GoogleOAuth2SuccessHandler.java`, `GoogleOAuth2HandlersTest.java`, `VocabularyController.java` (`safeLimit`), `VocabularyAndGrammarControllerTest.java` (`safeLimit` boundary test), and `frontend/pages/login/login.js`.
- Keep `GoogleOAuthController.PLACEHOLDER_CLIENT_ID` (shared by `GoogleOAuth2AuthorizationRequestResolver`, `GoogleOAuthConfigService`, and OAuth2 tests).
- Keep `MASTER_LEXICON` in `ReadingAssistantServiceImpl` to support `generateComprehensiveRubyHtml(...)`.
- Keep `OperationsDevLoginSettings`, `POST /memory/append`, `KanjiGameController`, `targetJlpt`, `UserSummaryDto` fields, and backward-compatible URL aliases untouched.
- Do NOT auto-commit unless requested by the user (working tree contains unrelated uncommitted fixes).

## Review Focus
1. **LLM returns removed or extra JSON keys (`suggestedVocabulary`, `nativeAlternatives`, `detectedGrammars`, `vocabularies`, `translations`)** — `AiWritingCheckResponse` and `ReadingAnalysisResponse` must deserialize cleanly via `new ObjectMapper()` without throwing `UnrecognizedPropertyException` (pinned in Task 3 and Task 4 tests).
2. **`GOOGLE_CLIENT_ID=""` (blank env var) with empty DB config** — `DatabaseGoogleClientRegistrationRepository.findByRegistrationId("google")` must not throw `IllegalArgumentException: clientId cannot be empty`; instead `GoogleOAuth2AuthorizationRequestResolver` must return `null` so `GoogleOAuthController` redirects to `/login?error=oauth2_not_configured` (pinned in Task 1 test).
3. **Hiragana `こ` in Kanji readings (e.g. `こども`, `こころ`)** — `KanjiReadingNormalizer.toRomaji` and `extractNormalizedReadings` must map `こ` → `ko` rather than leaving `こ` unconverted (pinned in Task 2 test).
4. **Fallback Ruby HTML for `少し`** — `ReadingAssistantServiceImpl` must render `<ruby>少<rt>すこ</rt></ruby>し` (pure Hiragana), never `<ruby>少<rt>すko</rt></ruby>し` (pinned in Task 4 test).
5. **Non-OpenAI compatible providers (Groq/DeepSeek/Ollama/OpenRouter) in `ReadingAssistantServiceImpl`** — `callOpenAiCompatible` must only include `response_format` when `isOpenAiOfficial == true`, matching `AiWritingServiceImpl` (pinned in Task 4 review/verification).

---

### Task 1: Authentication Dead Endpoints, OAuth Fallback Hardening & Core Cleanup

**Files:**
- Modify: `backend/src/main/java/com/kizuna/features/auth/controller/AuthController.java:1-63,150-220`
- Modify: `backend/src/main/java/com/kizuna/features/auth/service/AuthService.java:19`
- Modify: `backend/src/main/java/com/kizuna/features/auth/service/impl/AuthServiceImpl.java:463-502`
- Modify: `backend/src/main/java/com/kizuna/features/auth/controller/GoogleOAuthController.java:1-48`
- Modify: `backend/src/main/java/com/kizuna/features/auth/security/DatabaseGoogleClientRegistrationRepository.java:22-42`
- Modify: `backend/src/main/java/com/kizuna/core/repository/UserRepository.java:17-18`
- Modify: `backend/src/main/java/com/kizuna/core/entity/RoleEnum.java:10-74`
- Delete: `backend/src/main/java/com/kizuna/features/auth/seeder/.gitkeep`
- Delete: `backend/src/test/java/com/kizuna/features/auth/ProvisionTestUsersTest.java`
- Modify Test: `backend/src/test/java/com/kizuna/features/auth/controller/GoogleOAuthControllerTest.java`
- Modify Test: `backend/src/test/java/com/kizuna/features/auth/security/GoogleOAuth2HandlersTest.java`
- Modify Test: `backend/src/test/java/com/kizuna/features/learning_support/Pr20SecurityRegressionTest.java:62-98`

**Interfaces:**
- Consumes: `GoogleOAuthConfigService.currentConfig()`
- Produces:
  - `GoogleOAuthController.PLACEHOLDER_CLIENT_ID` (unchanged constant)
  - `GoogleOAuthController.authorizeGoogle(HttpServletResponse)` (always redirects to `/login?error=oauth2_not_configured`)
  - `AuthController(AuthService, OtpService, EmailService, UserRepository, JwtTokenProvider)` (5-arg constructor)
  - `RoleEnum(String roleName, String dashboardRoute, String badgeText)`

- [ ] **Step 1: Add failing test for blank `clientId` in `DatabaseGoogleClientRegistrationRepository`**

In `GoogleOAuth2HandlersTest.java`, add a test verifying that when `GoogleOAuthConfigService.currentConfig()` returns `new GoogleOAuthConfig("", "", "http://localhost:3000/login/oauth2/code/google")`, `DatabaseGoogleClientRegistrationRepository.findByRegistrationId("google")` succeeds (normalizing `clientId` to `GoogleOAuthController.PLACEHOLDER_CLIENT_ID`) and `GoogleOAuth2AuthorizationRequestResolver.resolve(request)` returns `null`.

- [ ] **Step 2: Run the new test to verify it fails**

Run: `.\mvnw.cmd -pl backend test "-Dtest=GoogleOAuth2HandlersTest"`
Expected: FAIL with `IllegalArgumentException: clientId cannot be empty`.

- [ ] **Step 3: Harden `DatabaseGoogleClientRegistrationRepository` and simplify `GoogleOAuthController`**

- In `DatabaseGoogleClientRegistrationRepository.findByRegistrationId`: if `cfg.clientId()` is null/blank, pass `GoogleOAuthController.PLACEHOLDER_CLIENT_ID`; if `cfg.clientSecret()` is null/blank, pass `"placeholder-secret"`.
- In `GoogleOAuthController`: keep `PLACEHOLDER_CLIENT_ID`, remove `googleClientId`, `redirectUri`, unused imports, and lines 37–46; `authorizeGoogle` logs warning and redirects to `/login?error=oauth2_not_configured`.

- [ ] **Step 4: Remove dead auth endpoints, unused repo/enum members, empty `.gitkeep`, and `ProvisionTestUsersTest.java`**

- Remove `register(...)` from `AuthController`, `AuthService`, and `AuthServiceImpl`.
- Remove `mockGoogleLogin(...)`, fields `roleRepository`, `learnerRepository`, `tutorRepository`, `passwordEncoder`, `loginActivity`, `mockGoogleEnabled`, and unused imports from `AuthController`.
- Remove `existsByEmail` and `countByAccountStatus` from `UserRepository`.
- Remove `badgeClass`, `brandColor`, `roleDescription` from `RoleEnum` (keep `roleName`, `dashboardRoute`, `badgeText` and `fromString`).
- Delete `backend/src/main/java/com/kizuna/features/auth/seeder/.gitkeep` and `backend/src/test/java/com/kizuna/features/auth/ProvisionTestUsersTest.java`.

- [ ] **Step 5: Update `GoogleOAuthControllerTest` and `Pr20SecurityRegressionTest` (auth section)**

- Update `GoogleOAuthControllerTest`: replace `UTCID01–03` with test asserting `authorizeGoogle(response)` redirects to `/login?error=oauth2_not_configured` (no `ReflectionTestUtils`).
- Update `Pr20SecurityRegressionTest`: remove `ReflectionTestUtils` on `GoogleOAuthController` in `shouldRedirectToNotConfiguredInsteadOfMockLogin`, and delete `shouldBlockMockGoogleLoginByDefault` (along with unused auth imports in that test file).

- [ ] **Step 6: Run Auth & Security tests to verify all pass**

Run: `.\mvnw.cmd -pl backend test "-Dtest=com.kizuna.features.auth.**Test,com.kizuna.core.security.**Test,com.kizuna.features.learning_support.Pr20SecurityRegressionTest"`
Expected: BUILD SUCCESS, 0 failures, `ProvisionTestUsersTest` no longer runs.

---

### Task 2: Learning Support Empty Stubs, Repo/Util Cleanup, `KanjiReadingNormalizer` Fix & `AgentMemoryController`

**Files:**
- Delete: `backend/src/main/java/com/kizuna/features/learning_support/entity/AiFeatureQuota.java`
- Delete: `backend/src/main/java/com/kizuna/features/learning_support/entity/KanjiPracticeSubmission.java`
- Delete: `backend/src/main/java/com/kizuna/features/learning_support/entity/PracticeSubmissionStatus.java`
- Delete: `backend/src/main/java/com/kizuna/features/learning_support/mapper/.gitkeep`
- Delete: `backend/src/main/java/com/kizuna/features/learning_support/service/kanji/.gitkeep`
- Delete: `backend/src/main/java/com/kizuna/features/learning_support/seeder/.gitkeep`
- Modify: `backend/src/main/java/com/kizuna/features/learning_support/entity/JlptLevel.java`, `KanjiDictionary.java`, `MinigameMistakeLog.java`, `MinigameSession.java` (remove unused imports only)
- Modify: `backend/src/main/java/com/kizuna/features/learning_support/repository/KanjiDictionaryRepository.java:19-23`
- Modify: `backend/src/main/java/com/kizuna/features/learning_support/util/KanjiReadingNormalizer.java:17-56`
- Modify: `backend/src/main/java/com/kizuna/features/learning_support/controller/AgentMemoryController.java:89-108`
- Create Test: `backend/src/test/java/com/kizuna/features/learning_support/KanjiReadingNormalizerTest.java`
- Modify Test: `backend/src/test/java/com/kizuna/features/learning_support/Pr20SecurityRegressionTest.java:153-191`

**Interfaces:**
- Produces:
  - `KanjiReadingNormalizer.toRomaji(String)` (fixes `こ` → `ko`)
  - `AgentMemoryController` (retains only `POST /memory/append`)

- [ ] **Step 1: Write failing regression test in `KanjiReadingNormalizerTest.java`**

Assert `KanjiReadingNormalizer.toRomaji("こども")` equals `"kodomo"`, `KanjiReadingNormalizer.toRomaji("こころ")` equals `"kokoro"`, and `KanjiReadingNormalizer.extractNormalizedReadings("こども", "コ", "TỬ")` contains `"kodomo"` and `"ko"`.

- [ ] **Step 2: Run the new test to verify it fails**

Run: `.\mvnw.cmd -pl backend test "-Dtest=KanjiReadingNormalizerTest"`
Expected: FAIL (`expected: <kodomo> but was: <こdomo>`).

- [ ] **Step 3: Fix `KanjiReadingNormalizer.java`, clean dead stubs/imports/repo methods, and remove `GET /memory/recent`**

- In `KanjiReadingNormalizer.java`: remove unused `ROMAJI_TO_HIRAGANA` field and `ROMAJI_TO_HIRAGANA.putIfAbsent(...)` line; change `addMapping("ko", "ko")` to `addMapping("こ", "ko")`.
- Delete `AiFeatureQuota.java`, `KanjiPracticeSubmission.java`, `PracticeSubmissionStatus.java`, and the 3 `.gitkeep` files.
- Remove unused imports in `JlptLevel.java`, `KanjiDictionary.java`, `MinigameMistakeLog.java`, `MinigameSession.java`.
- Remove `findByUnicodeHex`, `existsByUnicodeHex`, `existsByKanjiCharacter` from `KanjiDictionaryRepository.java`.
- Remove `getRecent(...)` (`GET /memory/recent`) from `AgentMemoryController.java` and update `Pr20SecurityRegressionTest.shouldBindAgentMemoryToJwtAndIgnoreSpoofedUserId` to remove `getRecent` assertions while keeping `appendMemory` 401 & anti-spoof assertions.

- [ ] **Step 4: Run tests to verify all pass**

Run: `.\mvnw.cmd -pl backend test "-Dtest=KanjiReadingNormalizerTest,KanjiDictionaryControllerTest,KanjiGameControllerTest,KanjiGameServiceTest,Pr20SecurityRegressionTest"`
Expected: BUILD SUCCESS, 0 failures.

---

### Task 3: AI Writing Orphaned Prompts & Token-Bloating Fields Cleanup

**Files:**
- Delete: `backend/src/main/java/com/kizuna/features/learning_support/dto/AiWritingPromptDto.java`
- Delete: `backend/src/main/java/com/kizuna/features/learning_support/dto/AiWritingVocabularyDto.java`
- Modify: `backend/src/main/java/com/kizuna/features/learning_support/dto/AiWritingCheckResponse.java`
- Modify: `backend/src/main/java/com/kizuna/features/learning_support/controller/AiWritingController.java:5,32-37`
- Modify: `backend/src/main/java/com/kizuna/features/learning_support/service/AiWritingService.java:3-12`
- Modify: `backend/src/main/java/com/kizuna/features/learning_support/service/impl/AiWritingServiceImpl.java`
- Modify Test: `backend/src/test/java/com/kizuna/features/learning_support/AiWritingControllerTest.java`
- Modify Test: `backend/src/test/java/com/kizuna/features/learning_support/AiWritingServiceTest.java`
- Modify Test: `backend/src/test/java/com/kizuna/features/learning_support/LearningToolAccessWebTest.java:52,82`

**Interfaces:**
- Produces:
  - `AiWritingCheckResponse` annotated with `@JsonIgnoreProperties(ignoreUnknown = true)`, without `suggestedVocabulary` and `nativeAlternatives`.
  - `AiWritingService` / `AiWritingController` retaining only `checkWriting` (`POST /api/learner/ai-writing/check`).

- [ ] **Step 1: Add failing test in `AiWritingServiceTest.java` for ignoring unknown JSON properties**

Add a test deserializing a sample LLM JSON payload containing `"suggestedVocabulary": [...]` and `"nativeAlternatives": [...]` into `AiWritingCheckResponse` with `new ObjectMapper()` (verifying it does NOT throw `UnrecognizedPropertyException` once fields are removed and `@JsonIgnoreProperties(ignoreUnknown = true)` is present).

- [ ] **Step 2: Delete dead DTOs and clean `AiWritingCheckResponse`, `AiWritingController`, `AiWritingService`, `AiWritingServiceImpl`**

- Delete `AiWritingPromptDto.java` and `AiWritingVocabularyDto.java`.
- In `AiWritingCheckResponse.java`: add `@JsonIgnoreProperties(ignoreUnknown = true)`, remove `suggestedVocabulary` and `nativeAlternatives`.
- In `AiWritingController.java` & `AiWritingService.java`: remove `getPrompts` / `getGrammarChallengePrompts` and unused imports.
- In `AiWritingServiceImpl.java`: remove `getGrammarChallengePrompts`, unused imports (`@Value`, `Duration`, `AiWritingPromptDto`, `AiWritingVocabularyDto`), and all `suggestedVocabulary`/`nativeAlternatives` references in `checkWriting`, `buildPrompt`, `buildGibberishWarningResponse`, `buildNonJapaneseReminderResponse`, and `generateFallbackEvaluation`.

- [ ] **Step 3: Update `AiWritingControllerTest`, `AiWritingServiceTest`, and `LearningToolAccessWebTest`**

- Remove `getPrompts` tests from `AiWritingControllerTest` and `AiWritingServiceTest`.
- Remove `getSuggestedVocabulary()` / `getNativeAlternatives()` assertions from `AiWritingServiceTest`.
- In `LearningToolAccessWebTest`: replace `"/api/learner/ai-writing/prompts"` with `"/api/learner/ai-writing/check"` in `StubToolController` and `@ValueSource` so the `/api/learner/ai-writing/**` interceptor rule remains verified.

- [ ] **Step 4: Run AI Writing & Interceptor tests**

Run: `.\mvnw.cmd -pl backend test "-Dtest=AiWritingControllerTest,AiWritingServiceTest,LearningToolAccessWebTest"`
Expected: BUILD SUCCESS, 0 failures.

---

### Task 4: AI Reading Dead Grammar/Vocab Cleanup, `VocabularyController` Topic Cleanup & Full Verification

**Files:**
- Delete: `backend/src/main/java/com/kizuna/features/learning_support/dto/ReadingGrammarItemDto.java`
- Delete: `backend/src/main/java/com/kizuna/features/learning_support/dto/ReadingVocabularyItemDto.java`
- Modify: `backend/src/main/java/com/kizuna/features/learning_support/dto/ReadingAnalysisResponse.java`
- Modify: `backend/src/main/java/com/kizuna/features/learning_support/service/impl/ReadingAssistantServiceImpl.java`
- Modify: `backend/src/main/java/com/kizuna/features/learning_support/controller/VocabularyController.java:50-51,89-94`
- Modify Test: `backend/src/test/java/com/kizuna/features/learning_support/ReadingAssistantControllerTest.java`
- Modify Test: `backend/src/test/java/com/kizuna/features/learning_support/ReadingAssistantServiceTest.java`
- Modify Test: `backend/src/test/java/com/kizuna/features/learning_support/VocabularyAndGrammarControllerTest.java:52-80`

**Interfaces:**
- Produces:
  - `ReadingAnalysisResponse` annotated with `@JsonIgnoreProperties(ignoreUnknown = true)`, without `detectedGrammars` and `vocabularies`.
  - `VocabularyController.getTopics()` returning 5 JLPT topics (`JLPT_N5`–`JLPT_N1`).

- [ ] **Step 1: Add failing test in `ReadingAssistantServiceTest.java` for fallback `少し` ruby and unknown JSON properties**

- Assert `response.getRubyHtml()` on the Tokyo text contains `"<ruby>少<rt>すこ</rt></ruby>し"` and does NOT contain `"すko"`.
- Assert `new ObjectMapper().readValue(jsonWithExtraDetectedGrammarsAndTranslations, ReadingAnalysisResponse.class)` succeeds without throwing `UnrecognizedPropertyException`.

- [ ] **Step 2: Run `ReadingAssistantServiceTest` to verify the new ruby test fails**

Run: `.\mvnw.cmd -pl backend test "-Dtest=ReadingAssistantServiceTest"`
Expected: FAIL because current fallback produces `<ruby>少<rt>すko</rt></ruby>し`.

- [ ] **Step 3: Clean `ReadingAnalysisResponse`, `ReadingAssistantServiceImpl`, and `VocabularyController`**

- Delete `ReadingGrammarItemDto.java` and `ReadingVocabularyItemDto.java`.
- In `ReadingAnalysisResponse.java`: add `@JsonIgnoreProperties(ignoreUnknown = true)`, remove `detectedGrammars` and `vocabularies`.
- In `ReadingAssistantServiceImpl.java`:
  - Remove imports `ReadingGrammarItemDto`, `ReadingVocabularyItemDto`, `Matcher`, `Pattern` (if unused after removing `scanGrammarPatterns`).
  - Remove empty-text builder calls `.detectedGrammars(...)` / `.vocabularies(...)` (L69–70) and post-processing loops (L196–218).
  - Fix `callOpenAiCompatible` L421 to `if (isOpenAiOfficial) reqBody.put("response_format", Map.of("type", "json_object"));`.
  - In `generateFallbackReadingAnalysis`: remove `detectedGrammars` & `vocabularies` lists, all preset `detectedGrammars.add(...)` blocks, `scanGrammarPatterns(...)` method and its call, and the `MASTER_LEXICON` → `vocabularies` loop (keep `MASTER_LEXICON` used by `generateComprehensiveRubyHtml`).
  - Fix L1122 to `new String[]{"少し", "<ruby>少<rt>すこ</rt></ruby>し"}`.
- In `VocabularyController.java`: remove `LIFE_DAILY` and `WORKPLACE` from `getTopics()` (L50–51) and from `getVocabularies()` (L89–94), preserving the existing `safeLimit` fix intact.

- [ ] **Step 4: Update `ReadingAssistantControllerTest`, `ReadingAssistantServiceTest`, and `VocabularyAndGrammarControllerTest`**

- Remove `ReadingGrammarItemDto`, `ReadingVocabularyItemDto`, `detectedGrammars`, and `vocabularies` usage/assertions from `ReadingAssistantControllerTest` and `ReadingAssistantServiceTest` (keeping Pure Dokkai assertions: `estimatedLevel`, `overallSummary`, `rubyHtml`, `fullTranslation`, `sentenceTranslations`, `comprehensionQuestions`, cache HIT).
- Update `VocabularyAndGrammarControllerTest.getTopics_happyPath_shouldReturnTopicsWithCounts`: expect 5 topics (`JLPT_N5`..`JLPT_N1`, last item `JLPT_N1`) and preserve the `safeLimit` boundary test untouched.

- [ ] **Step 5: Run full backend compile + all affected module tests**

Run: `.\mvnw.cmd -pl backend test-compile`
Run: `.\mvnw.cmd -pl backend test "-Dtest=com.kizuna.features.auth.**Test,com.kizuna.features.learning_support.**Test,com.kizuna.core.security.**Test"`
Expected: BUILD SUCCESS, 0 compilation errors across all modules, 0 test failures.
