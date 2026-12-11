# Learner Sidebar Responsive Sync Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Fix the learner sidebar so it can be closed/collapsed on narrow viewports just like the tutor sidebar, and align its responsive breakpoint to `lg` (`1024px`).

**Architecture:** Remove the conflicting `#learnerSidebar { transform: translateZ(0); }` ID rule that overrides Tailwind's `-translate-x-full`, and update all `md:` (`768px`) drawer/header/backdrop breakpoints in `learner-layout.js` and `learner-frame.css` to `lg:` (`1024px`) to match `tutor-layout.js`.

**Tech Stack:** Vanilla ES Modules, Tailwind CSS, CSS media queries, Node.js built-in test runner (`node --test`).

**Spec:** `docs/superpowers/specs/2026-12-08-learner-sidebar-responsive-design.md`

## Global Constraints
- Both Tailwind-backed learner pages (`learner-layout.js`) and precompiled `.learner-frame` pages (`learner-frame.css`) must collapse the sidebar below `1024px` (`lg:`) and pin it at `>= 1024px`.
- `#learnerSidebar` must not have an ID-level `transform: translateZ(0)` rule overriding `.-translate-x-full`.

## Review Focus
- **Drawer toggle on `< 1024px`:** `openSidebar()` removes `-translate-x-full` and `hidden` on backdrop; `closeSidebar()` restores `-translate-x-full` and `hidden` on backdrop, and `lg:overflow-auto` replaces `md:overflow-auto`.
- **Precompiled `.learner-frame` pages:** `learner-frame.css` uses `@media(min-width:1024px)` and `@media(max-width:1023px)` so support/policy pages match dashboard behavior.
- **No leftover `md:` on sidebar/header/backdrop:** `#learnerSidebar`, `#btnCloseSidebarMobile`, `#learnerSidebarBackdrop`, `#btnOpenSidebarMobile`, and `#learnerSidebarContainer` all switch from `md` (`768px`) to `lg` (`1024px`).

---

### Task 1: Fix `#learnerSidebar` CSS override & align breakpoints to `lg` (`1024px`)

**Files:**
- Modify: `frontend/components/learner-layout/learner-layout.js:401-486,509-520,628-638`
- Modify: `frontend/styles/learner-frame.css:6-13`
- Test: `frontend/tests/learner-layout-responsive.test.mjs`

**Interfaces:**
- Consumes: `learner-layout.js` (`getLearnerSidebarHtml`, `getLearnerHeaderHtml`, `bindLearnerLayoutEvents`, `injectGlobalLayoutStyles`) and `learner-frame.css`.
- Produces: Responsive learner sidebar & header matching `tutor-layout.js` (`1024px` / `lg` breakpoint).

- [ ] **Step 1: Write the failing test**

Create `frontend/tests/learner-layout-responsive.test.mjs` testing:
1. `learner-layout.js` `injectGlobalLayoutStyles` source does not apply `transform: translateZ(0)` to `#learnerSidebar` and uses `max-width: 1023px` for `#learnerSidebarContainer`.
2. `learner-layout.js` sidebar/header/backdrop/body-overflow classes use `lg:static lg:translate-x-0`, `lg:hidden`, and `lg:overflow-auto` instead of `md:static md:translate-x-0`, `md:hidden`, and `md:overflow-auto`.
3. `learner-frame.css` uses `@media(min-width:1024px)` and `@media(max-width:1023px)` instead of `768px`/`767px`.

- [ ] **Step 2: Run test to verify it fails**

Run: `node --test frontend/tests/learner-layout-responsive.test.mjs` (from repo root)
Expected: FAIL (asserting `translateZ(0)` absent and `lg:` / `1024px` breakpoints present).

- [ ] **Step 3: Update `learner-layout.js` and `learner-frame.css`**

- In `frontend/components/learner-layout/learner-layout.js`:
  - `getLearnerSidebarHtml`: change `md:static md:translate-x-0` -> `lg:static lg:translate-x-0`; `#btnCloseSidebarMobile` `md:hidden` -> `lg:hidden`; `#learnerSidebarBackdrop` `md:hidden` -> `lg:hidden`.
  - `getLearnerHeaderHtml`: change `#btnOpenSidebarMobile` `md:hidden` -> `lg:hidden`.
  - `bindLearnerLayoutEvents`: change `md:overflow-auto` -> `lg:overflow-auto` in `openSidebar` and `closeSidebar`.
  - `injectGlobalLayoutStyles`: change `@media (max-width: 767px)` -> `@media (max-width: 1023px)` and remove `transform: translateZ(0);` from `#learnerSidebar`.
- In `frontend/styles/learner-frame.css`:
  - Change `@media(min-width:768px)` -> `@media(min-width:1024px)` and `@media(max-width:767px)` -> `@media(max-width:1023px)`.

- [ ] **Step 4: Run tests to verify they pass**

Run: `node --test frontend/tests/learner-layout-responsive.test.mjs frontend/tests/sidebar-router.test.mjs`
Expected: PASS (all tests green).

- [ ] **Step 5: Commit**

```bash
git add frontend/components/learner-layout/learner-layout.js frontend/styles/learner-frame.css frontend/tests/learner-layout-responsive.test.mjs
git commit -m "fix(frontend): sync learner sidebar collapse and 1024px breakpoint with tutor"
```
