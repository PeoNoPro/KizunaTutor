# Vocabulary Topic Dropdown Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the 5 JLPT pill buttons on `/vocabulary` with a compact `<select id="topicSelect">` dropdown that starts unselected (`""`).

**Architecture:** Pure frontend update in `learning-support/index.html` and `learning-support.js`.

**Tech Stack:** HTML5, Tailwind CSS, Vanilla ES Modules.

**Spec:** `docs/superpowers/specs/2026-11-30-vocabulary-topic-dropdown-design.md`

---

### Task 1: Replace Topic Pills with `#topicSelect` Dropdown

**Files:**
- Modify: `frontend/pages/learning-support/index.html:45-75`
- Modify: `frontend/pages/learning-support/learning-support.js:104-175, 265-315`

- [ ] **Step 1: Update `learning-support/index.html`**

Set `#activeTopicBadge` initial text to `Chưa chọn` and replace `#topicPillsContainer` with `<select id="topicSelect">` containing `<option value="">-- Chọn cấp độ JLPT --</option>`.

- [ ] **Step 2: Update `learning-support.js`**

Replace `renderTopicPills()` with `renderTopicSelect()`, bind the `change` handler on `#topicSelect` (handling both empty selection -> standby mode and level selection -> `loadVocabularies()`), and sync `topicSelect.value` on init and quick-chip clicks.

- [ ] **Step 3: Verify with `Select-String`**

Run: `Select-String -Path "frontend/pages/learning-support/index.html","frontend/pages/learning-support/learning-support.js" -Pattern "topicSelect|topicPillsContainer|renderTopicPills"`
Expected: `topicSelect` present in both files; 0 matches for `topicPillsContainer` or `renderTopicPills`.
