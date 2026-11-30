# Auth UI Cleanup Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Remove capybara stickers from `/login` and `/register`, and update the Google login button on `/login` to match the full-width layout of `/register`.

**Architecture:** Both pages are static HTML files styled with Tailwind CSS CDN. Removing the `<script type="module" src="/js/auth-stickers.js"></script>` tag prevents capybara stickers from being injected into `<main>`, and updating the form action area in `frontend/pages/login/index.html` aligns its Google OAuth layout with `frontend/pages/register/index.html`.

**Tech Stack:** HTML5, Tailwind CSS (CDN), Vanilla JS modules.

**Spec:** `docs/superpowers/specs/2026-11-30-auth-ui-cleanup-design.md`

## Global Constraints

- Keep `href="/oauth2/authorization/google"` on `/login` (do not append `?role=ROLE_LEARNER`).
- Preserve all existing `id`/`name` attributes (`#loginForm`, `#btnLoginSubmit`, modals) so `frontend/pages/login/login.js` continues to work unchanged.
- Do not modify backend auth/OAuth2 flows or pages other than `/login` and `/register`.

## Review Focus

- `#btnLoginSubmit` remains `type="submit"` inside `#loginForm` so Enter-to-submit and `login.js` submit handler still fire.
- Google OAuth link on `/login` sits outside `#loginForm` (or does not trigger form submission) and points to `/oauth2/authorization/google`.
- No `<script ... auth-stickers.js>` remains in either `frontend/pages/login/index.html` or `frontend/pages/register/index.html`.

---

### Task 1: Remove Capybara Stickers from Register Page

**Files:**
- Modify: `frontend/pages/register/index.html:269-272`

- [ ] **Step 1: Remove the `auth-stickers.js` script tag from `frontend/pages/register/index.html`**

Delete line 270 (`<script type="module" src="/js/auth-stickers.js"></script>`), leaving `main.js` and `register.js` intact.

- [ ] **Step 2: Verify no `auth-stickers` reference remains in `frontend/pages/register/index.html`**

Run: `Select-String -Path "frontend/pages/register/index.html" -Pattern "auth-stickers"`
Expected: No output (0 matches).

---

### Task 2: Remove Capybara Stickers & Update Google Login Layout on Login Page

**Files:**
- Modify: `frontend/pages/login/index.html:110-131`
- Modify: `frontend/pages/login/index.html:387-390`

- [ ] **Step 1: Make `#btnLoginSubmit` full-width inside `#loginForm` in `frontend/pages/login/index.html`**

Replace the `<div class="flex items-center gap-2.5 mt-2">...</div>` wrapper (lines 110–130) inside `#loginForm` with the full-width `#btnLoginSubmit` button (`w-full py-3 px-4 rounded-xl bg-[#006194] hover:bg-[#004B73] text-white text-sm font-bold shadow-xs transition flex items-center justify-center gap-2 cursor-pointer mt-2`).

- [ ] **Step 2: Add divider and full-width Google login link below `</form>` in `frontend/pages/login/index.html`**

Match the exact structure and Tailwind classes of `frontend/pages/register/index.html:147-165`:
- Divider with text `Hoặc đăng nhập bằng`
- Anchor `<a id="btnGoogleLogin" href="/oauth2/authorization/google" ...>` with the Google SVG icon (`w-4 h-4`) and `<span>Đăng nhập trực tiếp với Google</span>`

- [ ] **Step 3: Remove the `auth-stickers.js` script tag from `frontend/pages/login/index.html`**

Delete line 388 (`<script type="module" src="/js/auth-stickers.js"></script>`), leaving `main.js` and `login.js` intact.

- [ ] **Step 4: Verify `frontend/pages/login/index.html` markup and script references**

Run:
```powershell
Select-String -Path "frontend/pages/login/index.html" -Pattern "auth-stickers|btnLoginSubmit|btnGoogleLogin|oauth2/authorization/google"
```
Expected:
- 0 matches for `auth-stickers`
- `#btnLoginSubmit` present inside `#loginForm`
- `#btnGoogleLogin` present with `href="/oauth2/authorization/google"`
