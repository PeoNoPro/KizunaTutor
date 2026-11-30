# AI Writing Mode Switcher Removal Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Remove `#writingModeSwitcher` (`Viết & Chữa câu tự do` / `Luyện viết theo ngữ pháp`) from `/ai-writing` while keeping both direct free-writing and `/grammar`-transferred companion flows working.

**Architecture:** Remove the switcher markup in `frontend/pages/ai-writing/index.html` and clean up `#btnModeFree` / `#btnModeGrammar` DOM references in `frontend/pages/ai-writing/ai-writing.js`.

**Tech Stack:** HTML5, Tailwind CSS, Vanilla ES Modules.

**Spec:** `docs/superpowers/specs/2026-11-30-ai-writing-mode-switcher-removal-design.md`

---

### Task 1: Remove `#writingModeSwitcher` Markup & JS References

**Files:**
- Modify: `frontend/pages/ai-writing/index.html:55-68`
- Modify: `frontend/pages/ai-writing/ai-writing.js:163-166, 223-255`

- [ ] **Step 1: Delete `#writingModeSwitcher` from `frontend/pages/ai-writing/index.html`**
- [ ] **Step 2: Remove `#btnModeFree` / `#btnModeGrammar` listeners and class updates from `frontend/pages/ai-writing/ai-writing.js`**
- [ ] **Step 3: Verify with `Select-String`**

Run: `Select-String -Path "frontend/pages/ai-writing/index.html","frontend/pages/ai-writing/ai-writing.js" -Pattern "writingModeSwitcher|btnModeFree|btnModeGrammar"`
Expected: 0 matches.
