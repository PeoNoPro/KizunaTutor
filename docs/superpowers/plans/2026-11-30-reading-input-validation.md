# AI Reading Input Formatting & Validation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add input normalization and Japanese/gibberish/length validation to `/reading` matching `/ai-writing`.

**Architecture:** Create a pure ES module `frontend/js/japanese-input-validation.js` with `normalizeJapaneseInput` and `validateJapaneseInput`, wire it into `ai-reading.js`, add `maxlength="3000"` in `ai-reading/index.html`, and add unit tests in `frontend/tests/japanese-input-validation.test.mjs`.

**Tech Stack:** HTML5, Vanilla ES Modules.

**Spec:** `docs/superpowers/specs/2026-11-30-reading-input-validation-design.md`

---

### Task 1: Create `japanese-input-validation.js` & Unit Tests

**Files:**
- Create: `frontend/js/japanese-input-validation.js`
- Create: `frontend/tests/japanese-input-validation.test.mjs`

- [ ] **Step 1: Write `frontend/tests/japanese-input-validation.test.mjs`**
- [ ] **Step 2: Implement `normalizeJapaneseInput` and `validateJapaneseInput` in `frontend/js/japanese-input-validation.js`**

---

### Task 2: Wire Validation into `/reading`

**Files:**
- Modify: `frontend/pages/ai-reading/index.html:140`
- Modify: `frontend/pages/ai-reading/ai-reading.js:1-15, 364-385`

- [ ] **Step 1: Add `maxlength="3000"` to `#readingInputText` in `ai-reading/index.html`**
- [ ] **Step 2: Import and call `normalizeJapaneseInput` & `validateJapaneseInput` in `executeReadingAnalysis()` in `ai-reading.js`**
- [ ] **Step 3: Verify with `Select-String`**

Run: `Select-String -Path "frontend/pages/ai-reading/index.html","frontend/pages/ai-reading/ai-reading.js" -Pattern "maxlength|validateJapaneseInput|normalizeJapaneseInput"`
Expected: Matches in both files.
