# Capybara Quota Speech Bubble Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the AI reading quota banner with a Capybara speech-bubble component placed on the same footer row to the left of `Làm sạch` and `Bắt đầu Luyện Đọc Hiểu AI`.

**Architecture:** Extend `syncAiQuotaUi` in `ai-quota-banner.js` with optional `bubbleEl` and `stickerEl` parameters (plus exported `getAiQuotaStickerSrc(tone)`) so `ai-writing` keeps its existing banner styling unchanged, while `ai-reading/index.html` and `ai-reading.js` render the Capybara sticker + `◀` speech bubble inline with the footer buttons.

**Tech Stack:** Vanilla ES Modules, Tailwind CSS, Node.js built-in test runner (`node --test`).

**Spec:** `docs/superpowers/specs/2026-12-09-capybara-quota-bubble-design.md`

## Global Constraints
- Must use existing sticker images in `/assets/stickers/`: `Lính Capybara Samurai Kawaii Giơ Ngón Cái.png` (`info`/`unlimited`) and `Capybara Samurai Bị Sốc.png` (`warning`).
- Must not break `ai-writing` (`syncAiQuotaUi({ bannerEl, textEl, submitBtn })` without `bubbleEl`/`stickerEl`).
- Order on footer row: `(Capybara) ◀[ Bạn còn ... ]` on the left, `[Làm sạch] [Bắt đầu Luyện Đọc Hiểu AI]` on the right, wrapping cleanly on narrow screens.

## Review Focus
- **Hidden until loaded:** `#aiQuotaBanner` starts `hidden`; if `/api/ai-quota/me` fails (`null`), both the Capybara sticker and speech bubble stay hidden.
- **Speech tail color match:** The `◀` pointer on `#aiQuotaBubble` uses `bg-inherit border-inherit` so its fill and border match `info` (sky), `unlimited` (emerald), and `warning` (rose).
- **Backward compatibility:** `ai-writing` calls `syncAiQuotaUi` without `bubbleEl`/`stickerEl` and still receives tone classes on `bannerEl`.

---

### Task 1: Add Capybara speech-bubble quota UI on `ai-reading`

**Files:**
- Modify: `frontend/js/ai-quota-banner.js:80-107`
- Modify: `frontend/pages/ai-reading/index.html:125-146`
- Modify: `frontend/pages/ai-reading/ai-reading.js:459-465`
- Test: `frontend/tests/ai-quota-banner.test.mjs`

**Interfaces:**
- Produces:
  - `getAiQuotaStickerSrc(tone)` in `frontend/js/ai-quota-banner.js`
  - `syncAiQuotaUi({ bannerEl, bubbleEl, stickerEl, textEl, submitBtn })` in `frontend/js/ai-quota-banner.js`

- [ ] **Step 1: Write the failing tests in `frontend/tests/ai-quota-banner.test.mjs`**

Add tests for:
1. `getAiQuotaStickerSrc` returns the thumbs-up capybara URL for `'info'` and `'unlimited'`, and the shocked capybara URL for `'warning'`.
2. `syncAiQuotaUi` applies `TONE_CLASSES` to `bubbleEl` (not `bannerEl`) and updates `stickerEl.src` when `bubbleEl` and `stickerEl` are passed, while preserving legacy `bannerEl` tone styling when omitted.
3. `ai-reading/index.html` places `#aiQuotaBanner` (with `#aiQuotaSticker` and `#aiQuotaBubble`) in the footer row before `#btnClearInput` and `#btnAnalyzeReading`.

- [ ] **Step 2: Run test to verify it fails**

Run: `node --test frontend/tests/ai-quota-banner.test.mjs` (or PowerShell equivalent if `node` unavailable)
Expected: FAIL (`getAiQuotaStickerSrc` is not exported).

- [ ] **Step 3: Implement `ai-quota-banner.js`, `ai-reading/index.html`, and `ai-reading.js`**

- In `frontend/js/ai-quota-banner.js`: export `getAiQuotaStickerSrc(tone)` using `encodeURI(...)` for the two sticker paths, and update `syncAiQuotaUi` to accept optional `bubbleEl` and `stickerEl`.
- In `frontend/pages/ai-reading/index.html`: move `#aiQuotaBanner` into the footer toolbar before the `#btnClearInput` + `#btnAnalyzeReading` action group, containing `<img id="aiQuotaSticker" ...>` and `<div id="aiQuotaBubble" ...>` with a left `◀` speech tail and `<span id="aiQuotaText">`.
- In `frontend/pages/ai-reading/ai-reading.js`: pass `bubbleEl: document.getElementById('aiQuotaBubble')` and `stickerEl: document.getElementById('aiQuotaSticker')` in `refreshReadingQuotaBanner()`.

- [ ] **Step 4: Run tests to verify they pass**

Run: `node --test frontend/tests/ai-quota-banner.test.mjs` (or PowerShell equivalent)
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add frontend/js/ai-quota-banner.js frontend/pages/ai-reading/index.html frontend/pages/ai-reading/ai-reading.js frontend/tests/ai-quota-banner.test.mjs
git commit -m "feat(ai-reading): display AI quota as Capybara speech bubble inline with footer actions"
```
