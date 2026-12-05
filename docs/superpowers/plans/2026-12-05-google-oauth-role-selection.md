# Google OAuth2 Role Selection Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Require first-time Google OAuth2 users (from `/login`, `/register`, or header modal) to explicitly choose `Học viên` (`ROLE_LEARNER`) or `Gia sư` (`ROLE_TUTOR`) via a minimal `"Tôi là ?"` modal before creating their account, while keeping one-click login unchanged for existing Google users.

**Architecture:** Split Google OAuth2 authentication into existing-user direct login vs. new-user pending registration stored in an in-memory `GoogleOAuthPendingStore` (32-byte `SecureRandom` Base64URL opaque token, 10-minute TTL, one-time consume). `GoogleOAuth2SuccessHandler` redirects new Gmail users to `/login?oauthPending=<token>` without creating a user or issuing an `access_token` cookie; `/login` validates the pending token via `GET /api/auth/oauth2/pending` and opens the minimal `"Tôi là ?"` modal, then completes registration via `POST /api/auth/oauth2/complete`.

**Tech Stack:** Java 17+, Spring Boot 3, Spring Security OAuth2 Client, JUnit 5 + Mockito + AssertJ + MockMvc, Vanilla ES Modules JS + Tailwind CSS, Node `node:test`.

**Spec:** [2026-12-05-google-oauth-role-selection-design.md](file:///C:/Users/Vuh26/Desktop/dev/KizunaTutor/docs/superpowers/specs/2026-12-05-google-oauth-role-selection-design.md)

## Global Constraints

- Only `ROLE_LEARNER` and `ROLE_TUTOR` are selectable via Google OAuth2 completion; any other role (e.g., `ROLE_ADMIN`, `ROLE_MANAGER`, blank, null) MUST be rejected with HTTP `400` (`BadRequestException`), never silently defaulted to `ROLE_LEARNER`.
- Pending OAuth2 token MUST be an opaque random server-side token (never a valid JWT access token), TTL 10 minutes, one-time consume.
- No `User`, `Learner`, `Tutor`, JWT, or `access_token` cookie may be created for a new Gmail until `POST /api/auth/oauth2/complete` succeeds.
- Existing Gmail accounts MUST bypass the role modal and keep their existing role (or redirect to `/login?error=account_blocked` if locked/banned/soft-deleted).
- Role modal UI copy on `/login`: heading strictly `"Tôi là ?"`, no user name/email or subtitle line, two choices strictly `"Học viên"` and `"Gia sư"` with no description text underneath.
- Follow strict TDD (Red → Green → Refactor) for every task.

## Review Focus

- **Double-submit / replay of `pendingToken`**: Submitting `POST /api/auth/oauth2/complete` twice with the same token must succeed once and fail with `400` on the second attempt (atomic one-time consume, tested in Task 1 & Task 2).
- **Invalid role does not burn a valid pending token**: Submitting `role=ROLE_ADMIN` or empty role must fail with `400` and leave the pending token usable for a subsequent valid `ROLE_TUTOR`/`ROLE_LEARNER` submission (tested in Task 2).
- **Concurrent / prior registration race**: If the same Gmail was registered via password+OTP between Google redirect and modal submit, `completeGoogleRegistration` must reject with `400` instead of creating a duplicate user or overwriting the role (tested in Task 2).
- **Stale `OAUTH2_SELECTED_ROLE` session attribute**: If a user previously visited `/oauth2/authorization/google?role=ROLE_TUTOR`, cancelled, and later clicked `/oauth2/authorization/google` from `/login` (no `role` param), the resolver must clear `SESSION_SELECTED_ROLE` so `suggestedRole` is `null` instead of leaking stale `ROLE_TUTOR` (tested in Task 3).
- **Expired/tampered `oauthPending` query param on `/login`**: Loading `/login?oauthPending=invalid` must NOT open the modal, must clear the query param from URL, and must display a clear Vietnamese error message (tested in Task 4).

---

### Task 1: `GoogleOAuthPendingStore` — One-time TTL Store for New Google Signups

**Files:**
- Create: `backend/src/main/java/com/kizuna/features/auth/service/GoogleOAuthPendingStore.java`
- Test: `backend/src/test/java/com/kizuna/features/auth/GoogleOAuthPendingStoreTest.java`

**Interfaces:**
- Produces:
  - `public record PendingGoogleOAuthUser(String email, String fullName, String avatarUrl, String suggestedRole, Instant expiresAt)`
  - `public class GoogleOAuthPendingStore` (`@Component`, default constructor using `Clock.systemUTC()` + package-private constructor `GoogleOAuthPendingStore(Clock clock)`)
  - `public String create(String email, String fullName, String avatarUrl, String suggestedRole)`
  - `public Optional<PendingGoogleOAuthUser> peek(String token)`
  - `public Optional<PendingGoogleOAuthUser> consume(String token)`

- [ ] **Step 1: Write failing tests in `GoogleOAuthPendingStoreTest.java`**
  Cover:
  - `create_andPeek_returnsNormalizedUserWithoutConsuming`: normalizes email (`trim().toLowerCase()`), preserves `ROLE_TUTOR` / `ROLE_LEARNER` `suggestedRole`, calling `peek` twice returns the entry both times.
  - `create_withDisallowedOrNullSuggestedRole_storesNullSuggestedRole`: `ROLE_ADMIN`, `""`, `null` become `null`.
  - `consume_returnsEntryOnceAndRemovesIt`: first `consume` returns entry, second `consume` and subsequent `peek` return `Optional.empty()`.
  - `peekAndConsume_afterTenMinutesTtl_returnsEmpty`: using mutable test `Clock`, advancing `+601s` causes both `peek` and `consume` to return `Optional.empty()`.
  - `peekAndConsume_withNullOrBlankToken_returnsEmpty`.
  - `create_generatesDistinctUrlSafeTokens`: two calls for same email yield distinct non-blank URL-safe tokens (`^[A-Za-z0-9_-]{32,}$`).

- [ ] **Step 2: Run test to verify it fails**
  Run: `.\mvnw.cmd -pl backend test -Dtest=GoogleOAuthPendingStoreTest`
  Expected: FAIL (compilation error: `GoogleOAuthPendingStore` does not exist).

- [ ] **Step 3: Implement `GoogleOAuthPendingStore.java`**
  - `ConcurrentHashMap<String, PendingGoogleOAuthUser>`, `SecureRandom` (32 bytes -> `Base64.getUrlEncoder().withoutPadding().encodeToString`), `TTL = Duration.ofMinutes(10)`.
  - Evict expired entries when map size > 1000.
  - `create` rejects null/blank email with `IllegalArgumentException`, trims/lowercases email, keeps `suggestedRole` only if `ROLE_LEARNER` or `ROLE_TUTOR`, else `null`.
  - `peek` checks `Instant.now(clock).isAfter(entry.expiresAt())` (removing expired entry).
  - `consume` atomically removes via `store.remove(token)` and checks expiry.

- [ ] **Step 4: Run test to verify it passes**
  Run: `.\mvnw.cmd -pl backend test -Dtest=GoogleOAuthPendingStoreTest`
  Expected: PASS (all 6 tests green).

---

### Task 2: `AuthService` & DTOs — Split Existing Google Login from Pending Role Completion

**Files:**
- Create: `backend/src/main/java/com/kizuna/features/auth/dto/request/CompleteGoogleOAuthRequest.java`
- Create: `backend/src/main/java/com/kizuna/features/auth/dto/response/GoogleOAuthPendingInfoResponse.java`
- Modify: `backend/src/main/java/com/kizuna/features/auth/service/AuthService.java`
- Modify: `backend/src/main/java/com/kizuna/features/auth/service/impl/AuthServiceImpl.java`
- Test: `backend/src/test/java/com/kizuna/features/auth/AuthServiceImplTest.java`

**Interfaces:**
- Consumes: `GoogleOAuthPendingStore` (`PendingGoogleOAuthUser`, `peek`, `consume`) from Task 1.
- Produces:
  - `CompleteGoogleOAuthRequest` (`@NotBlank String pendingToken`, `@NotBlank String role`)
  - `GoogleOAuthPendingInfoResponse` (`boolean valid`, `String suggestedRole`)
  - `AuthService.authenticateExistingGoogleUser(String email, String avatarUrl)` → `Optional<LoginResponse>`
  - `AuthService.getPendingGoogleRegistration(String pendingToken)` → `GoogleOAuthPendingInfoResponse`
  - `AuthService.completeGoogleRegistration(String pendingToken, String role)` → `LoginResponse`

- [ ] **Step 1: Write failing tests in `AuthServiceImplTest.java`**
  Add nested test class covering:
  - `authenticateExistingGoogleUser_whenUserMissing_returnsEmptyWithoutCreatingUser`: verifies `Optional.empty()`, `userRepository.save` never called, `learnerRepository`/`tutorRepository` never called.
  - `authenticateExistingGoogleUser_whenExistingTutorActive_returnsLoginResponseAndFillsBlankAvatar`: keeps `ROLE_TUTOR`, sets avatar if blank, returns `Optional.of(LoginResponse)`.
  - `authenticateExistingGoogleUser_whenBlockedOrDeleted_throws403BusinessException`.
  - `getPendingGoogleRegistration_whenValid_returnsSuggestedRole` (both `ROLE_TUTOR` and `null`).
  - `getPendingGoogleRegistration_whenExpiredOrUnknown_throwsBadRequestException`.
  - `completeGoogleRegistration_withRoleTutor_createsUserAndTutorProfileAndConsumesToken`: creates `User` + `Tutor` (`UNVERIFIED`, `FREE`), redirects `/tutor/dashboard`; second call with same token throws `BadRequestException`.
  - `completeGoogleRegistration_withRoleLearner_createsUserAndLearnerProfile`: creates `User` + `Learner`, redirects `/pages/home/`.
  - `completeGoogleRegistration_withDisallowedRole_throwsBadRequestWithoutConsumingToken`: passing `ROLE_ADMIN` or `""` throws `BadRequestException`, and `pendingStore.peek(token)` is STILL present.
  - `completeGoogleRegistration_whenEmailAlreadyRegisteredConcurrently_throwsBadRequestException`.

- [ ] **Step 2: Run test to verify it fails**
  Run: `.\mvnw.cmd -pl backend test -Dtest=AuthServiceImplTest`
  Expected: FAIL (missing DTOs & methods).

- [ ] **Step 3: Create DTOs and implement methods in `AuthService` / `AuthServiceImpl`**
  - Add `@Autowired` 10-arg constructor on `AuthServiceImpl` taking `GoogleOAuthPendingStore` AND keep the existing 9-arg constructor delegating to `new GoogleOAuthPendingStore()` so `ForgotPasswordSecurityTest` and `SuspendedUserSecurityTest` remain unaffected.
  - Implement `authenticateExistingGoogleUser`, `getPendingGoogleRegistration`, `completeGoogleRegistration` reusing `createUserWithProfile`, `sanitizeFullName`, `sanitizeAvatarUrl`, `recordLogin`, `buildUserSummaryDto`.
  - Strictly validate `role` in `completeGoogleRegistration`: only `RoleEnum.ROLE_LEARNER.name()` or `RoleEnum.ROLE_TUTOR.name()`, else throw `BadRequestException("Vui lòng chọn vai trò Học viên hoặc Gia sư.")` before consuming token.

- [ ] **Step 4: Run tests to verify they pass**
  Run: `.\mvnw.cmd -pl backend test -Dtest=AuthServiceImplTest,ForgotPasswordSecurityTest,SuspendedUserSecurityTest`
  Expected: PASS.

---

### Task 3: OAuth2 Resolver, SuccessHandler & `AuthController` Endpoints

**Files:**
- Modify: `backend/src/main/java/com/kizuna/features/auth/security/GoogleOAuth2AuthorizationRequestResolver.java`
- Modify: `backend/src/main/java/com/kizuna/features/auth/security/GoogleOAuth2SuccessHandler.java`
- Modify: `backend/src/main/java/com/kizuna/features/auth/controller/AuthController.java`
- Test: `backend/src/test/java/com/kizuna/features/auth/security/GoogleOAuth2HandlersTest.java`
- Test: `backend/src/test/java/com/kizuna/features/auth/security/SecurityConfigOAuth2Test.java`
- Create Test: `backend/src/test/java/com/kizuna/features/auth/controller/AuthControllerOAuthTest.java`

**Interfaces:**
- Consumes:
  - `GoogleOAuthPendingStore.create(email, fullName, avatarUrl, suggestedRole)` from Task 1.
  - `AuthService.authenticateExistingGoogleUser`, `AuthService.getPendingGoogleRegistration`, `AuthService.completeGoogleRegistration` from Task 2.
- Produces:
  - `GET /api/auth/oauth2/pending?token=<token>` → `200 OK` `GoogleOAuthPendingInfoResponse` (or `400`)
  - `POST /api/auth/oauth2/complete` (`{ pendingToken, role }`) → `200 OK` `LoginResponse` + `Set-Cookie: access_token=<jwt>; Path=/; HttpOnly; Max-Age=86400` (or `400`)
  - Redirect for new Google user from `GoogleOAuth2SuccessHandler`: `302 /login?oauthPending=<token>` (no `access_token` cookie).

- [ ] **Step 1: Write/update failing tests**
  - In `GoogleOAuth2HandlersTest.java`:
    - `resolver_whenNoRoleOrAdminRole_clearsSessionSelectedRole`: verifies stale `ROLE_TUTOR` in session is removed when `?role` is missing or `ROLE_ADMIN`.
    - `resolver_whenValidLearnerOrTutorRole_storesExactRoleInSession`.
    - `successHandler_whenExistingUser_setsCookieAndRedirectsWithToken`: mocks `authService.authenticateExistingGoogleUser(...)` returning `Optional.of(loginResponse)`, verifies cookie & `/login?token=...`.
    - `successHandler_whenNewUser_storesPendingAndRedirectsOAuthPendingWithoutCookie`: mocks `authService.authenticateExistingGoogleUser(...)` returning `Optional.empty()`, verifies `pendingStore.create(email, name, picture, suggestedRole)` called, response redirects `302 /login?oauthPending=<token>`, NO `access_token` cookie, session attribute cleared.
    - `successHandler_whenUserBlocked_redirectsAccountBlocked`: `authenticateExistingGoogleUser` throws `BusinessException(403, ...)`.
  - In `SecurityConfigOAuth2Test.java`:
    - Import `GoogleOAuthPendingStore.class` and verify `GET /oauth2/authorization/google` without `role` does NOT set `SESSION_SELECTED_ROLE` to `ROLE_LEARNER`.
  - Create `AuthControllerOAuthTest.java` (MockMvc / standalone unit test):
    - `getPendingOAuth_returns200WithSuggestedRole`
    - `completeOAuth_setsHttpOnlyAccessTokenCookieAndReturnsLoginResponse`
    - `completeOAuth_whenMissingFields_returns400`

- [ ] **Step 2: Run tests to verify they fail**
  Run: `.\mvnw.cmd -pl backend test -Dtest=GoogleOAuth2HandlersTest,SecurityConfigOAuth2Test,AuthControllerOAuthTest`
  Expected: FAIL.

- [ ] **Step 3: Implement changes in Resolver, SuccessHandler, and `AuthController`**
  - `GoogleOAuth2AuthorizationRequestResolver`: store `SESSION_SELECTED_ROLE` only if `requestedRole` equals `ROLE_TUTOR` or `ROLE_LEARNER`; otherwise remove `SESSION_SELECTED_ROLE` from existing session (do not force `ROLE_LEARNER`).
  - `GoogleOAuth2SuccessHandler`: inject `GoogleOAuthPendingStore`; `consumeSuggestedRole` returns `"ROLE_TUTOR"`, `"ROLE_LEARNER"`, or `null`; call `authService.authenticateExistingGoogleUser(email, picture)`; if empty, call `pendingStore.create(email, fullName, picture, suggestedRole)` and redirect `/login?oauthPending=<token>`.
  - `AuthController`: add `GET /api/auth/oauth2/pending` and `POST /api/auth/oauth2/complete` (setting HttpOnly `access_token` cookie matching `/register/verify-otp`).

- [ ] **Step 4: Run tests to verify they pass**
  Run: `.\mvnw.cmd -pl backend test -Dtest=GoogleOAuth2HandlersTest,SecurityConfigOAuth2Test,AuthControllerOAuthTest`
  Expected: PASS.

---

### Task 4: Frontend Minimal `"Tôi là ?"` Role Modal & Helpers on `/login`

**Files:**
- Modify: `frontend/js/auth-oauth-helpers.js`
- Modify: `frontend/pages/login/index.html`
- Modify: `frontend/pages/login/login.js`
- Test: `frontend/tests/google-oauth-role.test.mjs`

**Interfaces:**
- Consumes:
  - `GET /api/auth/oauth2/pending?token=...` → `{ valid, suggestedRole }`
  - `POST /api/auth/oauth2/complete` → `LoginResponse` (`{ token, user, redirectUrl }`)
- Produces:
  - `isSelectableOAuthRole(role)` in `frontend/js/auth-oauth-helpers.js`
  - `normalizeSuggestedOAuthRole(role)` in `frontend/js/auth-oauth-helpers.js`
  - `resolveLoginErrorMessage('oauth_pending_expired')` in `frontend/js/auth-oauth-helpers.js`
  - `#googleRoleSelectionModal` in `frontend/pages/login/index.html` (heading `"Tôi là ?"`, choices `"Học viên"` / `"Gia sư"` with no subtitles/descriptions, submit button `#btnConfirmGoogleRole`, cancel button `#btnCancelGoogleRole`).

- [ ] **Step 1: Write failing tests in `frontend/tests/google-oauth-role.test.mjs`**
  Add tests for:
  - `isSelectableOAuthRole` returns `true` for `'ROLE_LEARNER'` and `'ROLE_TUTOR'`, `false` for `'ROLE_ADMIN'`, `''`, `null`, `undefined`.
  - `normalizeSuggestedOAuthRole` returns `'ROLE_TUTOR'` / `'ROLE_LEARNER'` for valid roles, and `null` for `'ROLE_ADMIN'`, `''`, `null`, `undefined`.
  - `resolveLoginErrorMessage('oauth_pending_expired')` returns a Vietnamese message mentioning hết hạn / Google.

- [ ] **Step 2: Run test to verify it fails**
  Run: `node --test frontend/tests/google-oauth-role.test.mjs`
  Expected: FAIL (`isSelectableOAuthRole` / `normalizeSuggestedOAuthRole` not exported).

- [ ] **Step 3: Update `frontend/js/auth-oauth-helpers.js`, `frontend/pages/login/index.html`, and `frontend/pages/login/login.js`**
  - Export `isSelectableOAuthRole` and `normalizeSuggestedOAuthRole`, add `oauth_pending_expired` error message.
  - Add `#googleRoleSelectionModal` to `frontend/pages/login/index.html`:
    - Clean Kizuna card (`bg-white rounded-2xl border border-[#ECE8DE] shadow-xl p-6 sm:p-8`).
    - Heading: `<h2 id="googleRoleModalTitle">Tôi là ?</h2>` (no extra subtitle, no name/email).
    - 2-column grid of minimal selectable labels: **Học viên** (`value="ROLE_LEARNER"`) and **Gia sư** (`value="ROLE_TUTOR"`), zero description text.
    - `#googleRoleModalAlert` (hidden error box), `#btnConfirmGoogleRole` (`disabled` until a role is chosen), `#btnCancelGoogleRole` (`Hủy`).
  - Wire `oauthPending` handling in `frontend/pages/login/login.js`:
    - On `DOMContentLoaded`, if `params.get('oauthPending')` exists: fetch `/api/auth/oauth2/pending?token=...`.
    - On invalid/expired response: clear `oauthPending` from URL via `window.history.replaceState`, show `showLoginAlert(..., 'danger')`, do not open modal.
    - On valid response: open modal, pre-check radio only when `normalizeSuggestedOAuthRole(data.suggestedRole)` is non-null, sync confirm button disabled state on radio `change`.
    - On submit: POST `/api/auth/oauth2/complete` with `{ pendingToken, role }`, save `setAuthSession(data.token, data.user)`, clean URL, redirect to target dashboard (`/tutor/dashboard` or `/pages/home/`).

- [ ] **Step 4: Run frontend tests and full backend test suite**
  - Run: `node --test frontend/tests/google-oauth-role.test.mjs`
  - Run: `.\mvnw.cmd -pl backend test`
  Expected: All tests PASS with zero failures.
