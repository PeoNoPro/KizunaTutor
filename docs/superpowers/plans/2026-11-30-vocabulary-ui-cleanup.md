# Vocabulary Page & Sidebar UI Cleanup Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Fix initial active pill highlight on `/vocabulary`, simplify topic pills to `JLPT N5`..`JLPT N1` (removing daily life, workplace, and `"7 chủ đề tuyển chọn"`), and rename the sidebar Kanji menu item to `"Tra cứu chữ Hán"`.

**Architecture:** Pure frontend changes across `learning-support.js`, `learning-support/index.html`, and `learner-layout.js`.

**Tech Stack:** HTML5, Tailwind CSS, Vanilla ES Modules.

**Spec:** `docs/superpowers/specs/2026-11-30-vocabulary-ui-cleanup-design.md`

## Global Constraints

- Only highlight a topic pill when `activeTopic` is non-empty and matches `topicKey`.
- Keep all existing search, standby, view-mode, and save-to-deck functionality intact.

---

### Task 1: Update Topic State, Filtering, and Labels in `learning-support.js`

**Files:**
- Modify: `frontend/pages/learning-support/learning-support.js:17-30, 86-102, 249-307`

- [ ] **Step 1: Default `activeTopic = ''` and restrict `currentTopics` to `JLPT_N5`..`JLPT_N1` labeled `JLPT N5`..`JLPT N1`**

Update default `currentTopics` to the 5 JLPT levels (`JLPT N5`..`JLPT N1`), normalize `/api/learner/topics` responses through the same whitelist/label map in `loadTopics()`, render pills without emoji icons, and skip `loadVocabularies()` in `initPage()` when `!activeTopic`. Remove `#topicCountSummary` text assignment.

---

### Task 2: Clean Up `learning-support/index.html` and Rename Sidebar Item in `learner-layout.js`

**Files:**
- Modify: `frontend/pages/learning-support/index.html:66-70, 118-123`
- Modify: `frontend/components/learner-layout/learner-layout.js:90-93`

- [ ] **Step 1: Remove `#topicCountSummary` and `LIFE_DAILY`/`WORKPLACE` quick-chips from `learning-support/index.html`**
- [ ] **Step 2: Rename `'Tra cứu Hán tự & Bút thuận'` to `'Tra cứu chữ Hán'` in `learner-layout.js`**
- [ ] **Step 3: Verify changes with `Select-String`**

Run: `Select-String -Path "frontend/pages/learning-support/index.html","frontend/pages/learning-support/learning-support.js","frontend/components/learner-layout/learner-layout.js" -Pattern "topicCountSummary|LIFE_DAILY|WORKPLACE|Bút thuận|Tra cứu chữ Hán"`
Expected: Only `'Tra cứu chữ Hán'` matches; 0 matches for the removed items.
