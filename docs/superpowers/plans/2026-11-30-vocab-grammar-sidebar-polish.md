# Vocabulary Row Layout, Grammar Active State & Sidebar Polish Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Put JLPT pills and view-mode buttons on a single row in `/vocabulary`, fix pre-highlighted tab state in `/grammar`, and remove `/kanji-game` from the learner sidebar.

**Architecture:** Three independent frontend UI updates in `learning-support/index.html`, `grammar/index.html` + `grammar.js`, and `learner-layout.js`.

**Tech Stack:** HTML5, Tailwind CSS, Vanilla ES Modules.

**Spec:** `docs/superpowers/specs/2026-11-30-vocab-grammar-sidebar-polish-design.md`

---

### Task 1: Combine Topic Pills & View-Mode Switcher on One Row (`/vocabulary`)

**Files:**
- Modify: `frontend/pages/learning-support/index.html:66-95`

- [ ] **Step 1: Merge `#topicPillsContainer` and the view-mode switcher into one flex row**

Place `#topicPillsContainer` (`flex gap-2 overflow-x-auto scrollbar-none items-center min-w-0`) on the left and the view-mode toggle container on the right inside a single `flex items-center justify-between flex-wrap gap-2 pt-0.5` wrapper.

---

### Task 2: Fix Pre-Selected Active Background on `/grammar`

**Files:**
- Modify: `frontend/pages/grammar/index.html:75-80`
- Modify: `frontend/pages/grammar/grammar.js:102-104, 860-935`

- [ ] **Step 1: Remove hardcoded active classes from `JLPT N5` in `grammar/index.html`**
- [ ] **Step 2: Default `currentLevel = ''` and `currentDomain = ''` in `grammar.js`**

Update `grammar.js` so that when entering in standby mode (no `?level=`/`?domain=` query param), no level/domain tab is highlighted, and switching `#filterModeSwitcher` only exits standby mode if a sub-tab in that mode is already selected.

---

### Task 3: Remove `/kanji-game` from Learner Sidebar

**Files:**
- Modify: `frontend/components/learner-layout/learner-layout.js:150-160`

- [ ] **Step 1: Remove the `kanji-game` item from `group-practice.children`**
- [ ] **Step 2: Verify with `Select-String`**

Run: `Select-String -Path "frontend/components/learner-layout/learner-layout.js" -Pattern "key: 'kanji-game'"`
Expected: 0 matches.
